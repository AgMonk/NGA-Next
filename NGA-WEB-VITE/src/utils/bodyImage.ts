/**
 * 正文图片操作（复制 BBCode / 保存原图）的纯函数与下载候选地址。
 *
 * 覆盖范围：BbsCodeRender 正文 `[img]` 与图片型 `[flash]` / `[media]`（renderMedia
 * 图片分支）；头像、表情、相册封面（AlbumBlock）、randomblock 轮播不在此列。
 *
 * 口径（用户最终版）：
 * - **复制 BBCode**：地址原样包进 `[img]…[/img]`，**保留** `.medium/.thumb*` 缩略后缀，
 *   不带 `[img=W,H]` 尺寸参数；相对路径（`./mon_…`）与站外绝对地址都保持原样。
 * - **保存原图**：下载前先按 `stripThumbSuffix` 去掉缩略后缀取原图；候选地址先走站内
 *   同源代理（无 CORS 问题），再走直连；都失败时由调用方提示可读错误。
 */
import { toDirectUrl, toProxyUrl } from './imageUrl'

/** 官方缩略图后缀（`post.js` `getDispThumb`）→ 原图地址（与渲染层去后缀规则同口径） */
export function stripThumbSuffix(url: string): string {
  return url.replace(/\.(?:medium|thumb|thumb_s|thumb_ss)\.jpg$/i, '')
}

/** 复制用 BBCode：地址原样保留，不含尺寸参数 */
export function imageBbcodeOf(rawUrl: string): string {
  return `[img]${rawUrl}[/img]`
}

/** 下载文件名：原图地址末段；缺扩展名兜底 `.jpg` */
export function imageDownloadName(rawUrl: string): string {
  const path = stripThumbSuffix(rawUrl).split('?')[0]!.split('#')[0]!
  const base = path.split('/').pop() || 'image'
  return /\.[a-z0-9]{2,5}$/i.test(base) ? base : `${base}.jpg`
}

/** 原图下载候选地址：站内同源代理优先（避免跨域取图被 CORS 拦），直连兜底；去重保序 */
export function originalImageCandidates(rawUrl: string): string[] {
  const original = stripThumbSuffix(rawUrl)
  const seen = new Set<string>()
  const out: string[] = []
  for (const candidate of [toProxyUrl(original), toDirectUrl(original)]) {
    if (candidate && !seen.has(candidate)) {
      seen.add(candidate)
      out.push(candidate)
    }
  }
  return out
}

/** 下载/复制失败时把异常压成可读文本 */
export function describeActionError(e: unknown): string {
  if (e instanceof Error) return e.message || e.name
  if (typeof e === 'string' && e) return e
  return String(e)
}
