/**
 * 长图上传裁剪（Web 端，2027-01）
 *
 * 背景：NGA 对上传的图片压缩严重，尤其是长图（整图缩放后文字糊成一片）。
 * 方案：选图 / 粘贴图片时，若静态位图高度超过 {@link LONG_IMAGE_MAX_HEIGHT}，
 * 弹窗让用户选择切点后按原宽度切成多张（默认按每张 ≤ 2000 均分，切点可自由调整，
 * 不硬限制单段高度，超过 2000 仅提示可能被压缩），再逐张走既有附件上传链路。
 *
 * 本文件只放两端（Web / Android）口径一致的纯逻辑 + Web 端画布切片实现：
 * - 切点默认值、合法性校验、切点拖动夹取、切片命名 —— 与 Android `LongImageSlicePlan.kt` 同口径；
 * - 画布切片保留原宽度、不缩放，统一输出 JPEG（透明处铺白底，NGA 服务端本就会把 PNG 转 JPG）。
 */

/** 高度超过该像素的静态图片才提示裁剪（等于 2000 不提示）；默认切点与「偏大」提示也以它为参考，但不硬限制单段高度 */
export const LONG_IMAGE_MAX_HEIGHT = 2000
/** 单段最小高度（仅防止切出 0 高段 / 切线重叠的结构下限，不限制上限） */
export const LONG_IMAGE_MIN_SLICE = 1
/** 允许裁剪的最大像素数（宽×高）；超过后浏览器整图解码内存风险过高，只允许原图上传或取消 */
export const LONG_IMAGE_MAX_PIXELS = 50_000_000
/** 切片输出 JPEG 质量 */
export const LONG_IMAGE_JPEG_QUALITY = 0.92
/** 段数超过该值时提示用户（仅提醒，不阻止） */
export const LONG_IMAGE_MANY_SLICES = 10

export interface ImageSize {
  width: number
  height: number
}

/** 长图裁剪弹窗的用户决定（Web / Android 弹窗三动作同口径） */
export type LongImageCropDecision =
  | { kind: 'slices'; cuts: number[]; autoInsert: boolean }
  | { kind: 'original' }
  | { kind: 'cancel' }

/** 切好的一段（像素坐标，[start, end)） */
export interface SliceRange {
  /** 第几段，从 0 开始 */
  index: number
  start: number
  end: number
  height: number
}

export interface CutValidation {
  ok: boolean
  slices: SliceRange[]
  error: string
}

/** 能参与长图裁剪的静态位图类型（GIF 保留动画、SVG 非位图，均不裁剪） */
const CROPPABLE_MIME = new Set([
  'image/jpeg',
  'image/png',
  'image/webp',
  'image/bmp',
  'image/avif',
])

/** 扩展名兜底（部分来源的文件 `type` 为空） */
const CROPPABLE_EXT = /\.(jpe?g|png|webp|bmp|avif)$/i

/** 是否是可按长图裁剪的图片文件 */
export function isCroppableImage(file: File): boolean {
  const type = (file.type || '').toLowerCase()
  if (type) return CROPPABLE_MIME.has(type)
  return CROPPABLE_EXT.test(file.name)
}

/** 图片像素规模是否在可裁剪范围内（内存保护） */
export function canCropSize(size: ImageSize): boolean {
  return (
    Number.isFinite(size.width) &&
    Number.isFinite(size.height) &&
    size.width > 0 &&
    size.height > 0 &&
    size.width * size.height <= LONG_IMAGE_MAX_PIXELS
  )
}

/**
 * 默认切点：段数 n = ceil(height / maxHeight)，按高度均分（每段高度为 ⌊H/n⌋ 或 ⌈H/n⌉，必 ≤ maxHeight）。
 * 例：4500 → n=3 → 切点 [1500, 3000]；正好 2000 或更矮 → `[]`。
 */
export function defaultCutLines(height: number, maxHeight = LONG_IMAGE_MAX_HEIGHT): number[] {
  if (!Number.isFinite(height) || height <= maxHeight) return []
  const n = Math.ceil(height / maxHeight)
  const cuts: number[] = []
  for (let i = 1; i < n; i += 1) {
    cuts.push(Math.round((i * height) / n))
  }
  return cuts
}

/** 按切点（内部边界，升序整数）算出各段像素范围 */
export function slicesFromCuts(cuts: number[], height: number): SliceRange[] {
  const bounds = [0, ...cuts, height]
  const out: SliceRange[] = []
  for (let i = 0; i < bounds.length - 1; i += 1) {
    out.push({ index: i, start: bounds[i], end: bounds[i + 1], height: bounds[i + 1] - bounds[i] })
  }
  return out
}

/**
 * 校验切点：切点须为 (0, height) 内严格递增的整数，且每段高度 ≥ minSlice（默认 1px，仅防零高段）。
 * 不限制单段高度上限（`maxSlice` 默认无限）；超过 2000px 是否提示由界面自行处理，不在这里拦截。
 */
export function validateCutLines(
  cuts: number[],
  height: number,
  minSlice = LONG_IMAGE_MIN_SLICE,
  maxSlice = Infinity,
): CutValidation {
  if (!Number.isFinite(height) || height <= 0) {
    return { ok: false, slices: [], error: '图片尺寸无效' }
  }
  const sorted = [...cuts].sort((a, b) => a - b)
  for (let i = 0; i < sorted.length; i += 1) {
    const v = sorted[i]
    if (!Number.isInteger(v) || v <= 0 || v >= height) {
      return { ok: false, slices: [], error: '切点超出图片范围' }
    }
    if (i > 0 && v === sorted[i - 1]) {
      return { ok: false, slices: [], error: '切点重复' }
    }
  }
  const slices = slicesFromCuts(sorted, height)
  for (const s of slices) {
    if (s.height > maxSlice) {
      return { ok: false, slices, error: `第 ${s.index + 1} 段高 ${s.height}px，超过 ${maxSlice}px 上限` }
    }
    if (s.height < minSlice) {
      return { ok: false, slices, error: `第 ${s.index + 1} 段仅 ${s.height}px，低于 ${minSlice}px 下限` }
    }
  }
  return { ok: true, slices, error: '' }
}

/**
 * 在最高的一段中点插入一条切线；最长段不足 `2 * minSlice` 时无处可插，返回 `null`。
 * 返回值中的 `index` 是新切点在结果数组里的下标。
 */
export function insertCutInLargestSlice(
  cuts: number[],
  height: number,
  minSlice = LONG_IMAGE_MIN_SLICE,
): { cuts: number[]; index: number } | null {
  const slices = slicesFromCuts(cuts, height)
  let target: SliceRange | null = null
  for (const s of slices) {
    if (!target || s.height > target.height) target = s
  }
  if (!target || target.height < minSlice * 2) return null
  const value = Math.round((target.start + target.end) / 2)
  const next = [...cuts, value].sort((a, b) => a - b)
  return { cuts: next, index: next.indexOf(value) }
}

/**
 * 拖动第 index 条切线时的取值夹取：落在相邻切线（或图片上下边界）之间，且离两侧至少 minSlice。
 * 注意 `cuts` 需为升序数组。
 */
export function clampCutValue(
  cuts: number[],
  index: number,
  value: number,
  height: number,
  minSlice = LONG_IMAGE_MIN_SLICE,
): number {
  const prev = index > 0 ? cuts[index - 1] : 0
  const next = index < cuts.length - 1 ? cuts[index + 1] : height
  const rounded = Math.round(value)
  return Math.min(next - minSlice, Math.max(prev + minSlice, rounded))
}

/** 切片文件名：原文件名去扩展名 + `-序号.jpg`（序号从 1 开始） */
export function sliceFileName(originalName: string, index: number): string {
  const name = (originalName || '').trim()
  const dot = name.lastIndexOf('.')
  let base = dot > 0 ? name.slice(0, dot) : name
  base = base.trim() || 'image'
  return `${base}-${index + 1}.jpg`
}

/* ── 以下为浏览器能力（解码 / 画布）──────────────────────── */

function loadHtmlImage(url: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('图片解码失败'))
    img.src = url
  })
}

/**
 * 读取图片显示尺寸（已按 EXIF 方向校正，现代浏览器的 `naturalWidth/Height` 即方向校正后的值）。
 * 只取元信息、不整图解码；图片坏了或格式不支持时抛错，由调用方按原样上传。
 */
export async function loadImageSize(file: File): Promise<ImageSize> {
  const url = URL.createObjectURL(file)
  try {
    const img = await loadHtmlImage(url)
    if (img.naturalWidth > 0 && img.naturalHeight > 0) {
      return { width: img.naturalWidth, height: img.naturalHeight }
    }
  } catch {
    /* <img> 解不了时再试 createImageBitmap */
  } finally {
    URL.revokeObjectURL(url)
  }
  if (typeof createImageBitmap === 'function') {
    const bmp = await createImageBitmap(file, { imageOrientation: 'from-image' })
    try {
      return { width: bmp.width, height: bmp.height }
    } finally {
      bmp.close()
    }
  }
  throw new Error('图片尺寸未知')
}

interface DecodedSource {
  source: CanvasImageSource
  width: number
  height: number
  close: () => void
}

/** 解码整图为可绘制源（已按 EXIF 方向校正），调用方用完必须 `close()` */
async function decodeOrientedImage(file: File): Promise<DecodedSource> {
  if (typeof createImageBitmap === 'function') {
    try {
      const bmp = await createImageBitmap(file, { imageOrientation: 'from-image' })
      return { source: bmp, width: bmp.width, height: bmp.height, close: () => bmp.close() }
    } catch {
      /* 走 <img> 兜底 */
    }
  }
  const url = URL.createObjectURL(file)
  try {
    const img = await loadHtmlImage(url)
    return { source: img, width: img.naturalWidth, height: img.naturalHeight, close: () => URL.revokeObjectURL(url) }
  } catch (e) {
    URL.revokeObjectURL(url)
    throw e
  }
}

function canvasToJpeg(canvas: HTMLCanvasElement, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => (blob ? resolve(blob) : reject(new Error('图片裁剪失败：无法编码' ))),
      'image/jpeg',
      quality,
    )
  })
}

/**
 * 按切点把图片切成多张 JPEG（保留原宽度、不缩放；单段高度不设上限，按用户切点原样切）。
 * 透明区域先铺白底；输出文件名 `原名-1.jpg`、`原名-2.jpg`…。
 */
export async function sliceImageFile(file: File, cuts: number[]): Promise<File[]> {
  const decoded = await decodeOrientedImage(file)
  try {
    const v = validateCutLines(cuts, decoded.height)
    if (!v.ok) throw new Error(v.error || '切点无效')
    const out: File[] = []
    const canvas = document.createElement('canvas')
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('当前浏览器不支持画布裁剪')
    const stamp = Date.now()
    try {
      for (const s of v.slices) {
        canvas.width = decoded.width
        canvas.height = s.height
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(0, 0, canvas.width, canvas.height)
        ctx.drawImage(decoded.source, 0, s.start, decoded.width, s.height, 0, 0, decoded.width, s.height)
        const blob = await canvasToJpeg(canvas, LONG_IMAGE_JPEG_QUALITY)
        out.push(
          new File([blob], sliceFileName(file.name, s.index), {
            type: 'image/jpeg',
            lastModified: stamp,
          }),
        )
      }
    } finally {
      // 尽早释放画布内存（长图切片画布可能较宽）
      canvas.width = 0
      canvas.height = 0
    }
    return out
  } finally {
    decoded.close()
  }
}
