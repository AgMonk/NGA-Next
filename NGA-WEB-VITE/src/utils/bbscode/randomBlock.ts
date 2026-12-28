/**
 * `[randomblock]` 语义与图片收集（与共享库 `NGA-BBSCODE-TO-JSON` 的
 * `BbsCodeAlbum.randomBlock*` / Android / HTML 渲染引擎对齐）。
 *
 * 规则：
 * - 连续的多个 `[randomblock]`（旧帖常按每块一张图连续书写）合并为一个轮播图；
 * - 只收真正的图片（`[img]`、图片类型的 `[media]`/`[flash]`、正文裸图片地址和
 *   `[attach]` 附件名），不把 `[url]` 指向的页面地址当图片；
 * - 任一随机块内含版头布局标签（`fixsize` / `style` / `parentfitwidth`）时整体不走轮播，
 *   保持原布局（如 tid=38789197），否则版头内部背景/按钮图会被拆散；
 * - 收集结果去重保序；无图片时由渲染层退回渲染原始子节点。
 */
import type { BbscodeNode, TagNode } from './types'
import { mediaKindOf } from '@/utils/media'

/** 带图片扩展名的相对路径 / 纯文件名（对齐共享库 `BbsCodeAlbum.IMAGE_ADDRESS_RE`） */
const IMAGE_ADDRESS_RE = /^[\w./-]+\.(?:jpg|jpeg|jfif|png|gif|webp|bmp|avif|svg|ico)$/i

function textOf(children: BbscodeNode[]): string {
  return children.map((c) => (c.type === 'text' ? c.content : '')).join('')
}

/**
 * `img` / `flash` / `media` 的地址（同时处理 `[img=W,H]` 显示尺寸与
 * `[flash=video]` / `[media=audio]` 类型提示，与 BbsCodeRender.mediaUrlOf 一致）。
 */
function mediaAddressOf(node: TagNode): string {
  const value = (node.params.value ?? '').trim()
  if (/^(\d+)[,x](\d+)$/i.test(value)) return textOf(node.children).trim()
  if (/^(video|audio)$/i.test(value)) return textOf(node.children).trim()
  return (value || textOf(node.children)).trim()
}

/** 宽松判定「这一串像图片地址」：协议 / 相对路径，或「路径 + 图片扩展名」 */
export function looksLikeImageAddress(value: string): boolean {
  if (!value) return false
  if (/^https?:\/\//i.test(value)) return true
  if (value.startsWith('./') || value.startsWith('/')) return true
  if (value.includes(' ')) return false
  return IMAGE_ADDRESS_RE.test(value)
}

/** 随机块内（递归）是否含版头布局标签：任一 `[randomblock]` 含布局块即整体保护 */
export function randomBlockHasLayout(tags: TagNode[]): boolean {
  function hasLayout(nodes: BbscodeNode[]): boolean {
    return nodes.some(
      (node) =>
        node.type === 'tag' &&
        (node.name === 'fixsize' ||
          node.name === 'style' ||
          node.name === 'parentfitwidth' ||
          hasLayout(node.children)),
    )
  }
  return tags.some((tag) => hasLayout(tag.children))
}

/** 连续 `[randomblock]` 内的图片地址（原始形态，去重保序）；含版头布局块时返回空 */
export function randomBlockImagesOf(tags: TagNode[]): string[] {
  if (randomBlockHasLayout(tags)) return []
  const out = new Set<string>()
  function push(raw: string | undefined) {
    const value = raw?.trim() ?? ''
    if (!value || !looksLikeImageAddress(value)) return
    out.add(value)
  }
  function walk(nodes: BbscodeNode[]) {
    for (const node of nodes) {
      if (node.type === 'text') {
        for (const token of node.content.split(/[\s\u3000]+/)) {
          if (IMAGE_ADDRESS_RE.test(token)) push(token)
        }
        continue
      }
      if (node.type !== 'tag') continue
      if (node.name === 'img') {
        const raw = mediaAddressOf(node)
        // 纯数字是附件 id 引用，不是可加载图片地址
        if (raw && !/^\d+$/.test(raw)) push(raw)
      } else if (node.name === 'media' || node.name === 'flash') {
        const raw = mediaAddressOf(node)
        if (mediaKindOf(raw) === 'image') push(raw)
      } else if (node.name === 'attach') {
        // `[attach]` 落盘名交给 randomBlockAttachNamesOf，按附件名解析
      } else {
        walk(node.children)
      }
    }
  }
  for (const tag of tags) walk(tag.children)
  return [...out]
}

/** 连续 `[randomblock]` 内 `[attach]` 引用的附件落盘名（去重保序）；含版头布局块时返回空 */
export function randomBlockAttachNamesOf(tags: TagNode[]): string[] {
  if (randomBlockHasLayout(tags)) return []
  const out = new Set<string>()
  function walk(nodes: BbscodeNode[]) {
    for (const node of nodes) {
      if (node.type !== 'tag') continue
      if (node.name === 'attach') {
        const raw = ((node.params.value ?? '') || textOf(node.children)).trim()
        if (raw) out.add(raw)
      } else {
        walk(node.children)
      }
    }
  }
  for (const tag of tags) walk(tag.children)
  return [...out]
}