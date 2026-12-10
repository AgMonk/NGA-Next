/**
 * 图片加载来源选择 + 失败回退
 *
 * 站点提供两种取图方式（设置 - 行为 - 图片加载）：
 * - `direct`：直连图床 `img.nga.cn` / `img4.nga.cn`（默认）
 * - `proxy`：走站内同源代理 `/static/attach/`、`/static/res/`
 *
 * 实测（2026-12-10，见 `NGA-WEB-API/documents/implementation-differences.md` T14）：
 * 站内图床**不校验 Referer**，两种方式都能取到同一张图；差别在于直连可能被网络拦截
 * （本机就是 `ERR_CONNECTION_RESET`）、代理多一跳但有同源/CORS 优势。
 *
 * 因此这里只把设置当作「首选」：渲染时用 `displaySrc()` 取地址，图片 `error` 时调用
 * `reportImageError()` 把该地址记进失败表，下一次渲染就会自动换另一种方式。
 * 失败表按**首选地址**记录并与模式绑定——切换模式时清空，避免沿用别的模式的结论。
 */
import { reactive, ref } from 'vue'
import { toDirectUrl, toProxyUrl } from './imageUrl'

export type ImageMode = 'direct' | 'proxy'

/** 当前图片加载方式（由 `App.vue` 从设置 store 同步过来，供非组件代码读取） */
export const imageMode = ref<ImageMode>('direct')

/** 首选方式失败的地址集合（reactive：作为渲染依赖，变更即重渲染） */
const failed = reactive(new Set<string>())

/** 设置变更时调用：切换方式并清空失败记录（否则会带着旧方式的结论继续回退） */
export function setImageMode(mode: ImageMode): void {
  const next: ImageMode = mode === 'proxy' ? 'proxy' : 'direct'
  if (imageMode.value === next) return
  imageMode.value = next
  failed.clear()
}

/** 当前方式下的地址（首选） */
export function primarySrc(url?: string | null): string | undefined {
  return imageMode.value === 'proxy' ? toProxyUrl(url) : toDirectUrl(url)
}

/**
 * 另一种方式的地址（回退用）。
 * 站外图床没有站内代理形态，此时与首选相同 → 调用方视为「无回退」。
 */
export function fallbackSrc(url?: string | null): string | undefined {
  return imageMode.value === 'proxy' ? toDirectUrl(url) : toProxyUrl(url)
}

/** 实际渲染地址：首选未失败就用首选，否则用另一种 */
export function displaySrc(url?: string | null): string | undefined {
  const primary = primarySrc(url)
  const alt = fallbackSrc(url)
  if (!primary) return alt
  if (alt && alt !== primary && failed.has(primary) && !failed.has(alt)) return alt
  return primary
}

/** 批量版本（el-image 预览列表用），过滤空值 */
export function displaySrcList(urls: Array<string | null | undefined>): string[] {
  return urls.map((u) => displaySrc(u)).filter((u): u is string => !!u)
}

/**
 * 记录一次加载失败。
 *
 * 返回 `true` 表示「已切到另一种方式」（同一次降级链上不需要再继续降级），
 * `false` 表示没有可回退的形态（站外图、或两种都试过了）。
 */
export function reportImageError(url?: string | null): boolean {
  const primary = primarySrc(url)
  const alt = fallbackSrc(url)
  if (!primary || !alt || alt === primary) return false
  if (failed.has(primary)) return false
  failed.add(primary)
  return true
}
