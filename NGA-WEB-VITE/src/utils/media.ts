/**
 * BBCode 媒体地址的**后缀分派**。
 *
 * NGA 正文里 `[img]` / `[flash]` / `[media]` 三个标签经常混用：
 * - 老帖子把附件视频写成 `[flash]./mon_xxx.mp4[/flash]`，也见过 `[img]./mon_xxx.gif[/img]`
 *   里塞 `mp4`（附件扩展名与标签无关）；
 * - `[flash=video]` / `[media=audio]` 的**参数是类型提示**（官方 `bbscode.js:3579`
 *   `\[(flash|media)(?:=(video|audio))?\]`），真正的地址在标签内部；
 * - `[img=W,H]` 的参数是显示尺寸（宽,高），地址在标签内部。
 *
 * 因此渲染层不按标签名决定「图 / 视频 / 音频」，一律看**地址后缀**：
 * `[flash]xxx.mp4[/flash]` 出视频、`[media]xxx.jpg[/media]` 出图、`[img]xxx.mp3[/img]` 出音频。
 * 后缀查不到时回退标签本意：`[img]` 仍按图片（老附件可能无扩展名），`[flash]`/`[media]` 降级为链接。
 */

export type MediaKind = 'image' | 'video' | 'audio' | 'other'

/** 视频扩展名（含常见附件里出现的容器；`gif.mp4` / `mp.mp4` 官方都按 mp4 处理，见 `bbscode.js:3594-3597`） */
const VIDEO_EXT = new Set(['mp4', 'm4v', 'webm', 'ogv', 'mov', 'avi', 'mkv', 'flv', 'wmv', 'mpg', 'mpeg', 'm3u8'])

/** 音频扩展名 */
const AUDIO_EXT = new Set(['mp3', 'm4a', 'aac', 'wav', 'flac', 'oga', 'ogg', 'opus', 'wma'])

/** 图片扩展名 */
const IMAGE_EXT = new Set(['jpg', 'jpeg', 'jfif', 'png', 'gif', 'webp', 'bmp', 'avif', 'svg', 'ico', 'tif', 'tiff'])

/**
 * 去掉查询串/哈希后取扩展名。
 *
 * 附件地址可能带 `?filename=原名.mp4`（官方 `attach.check` 对同一地址也先剥 `?filename=`），
 * 中文文件名会让 `URL` 解析抛错，故用纯字符串切分而不是 `new URL`。
 */
function extOf(url: string): string {
  const path = url.split('?')[0]!.split('#')[0]!.trim()
  const m = /\.([a-z0-9]{2,5})$/i.exec(path)
  return m ? m[1]!.toLowerCase() : ''
}

/** 媒体地址 → 渲染类型（只看后缀，不看来自 `[img]` 还是 `[flash]`） */
export function mediaKindOf(url: string | undefined | null): MediaKind {
  if (!url) return 'other'
  const ext = extOf(url)
  if (!ext) return 'other'
  if (VIDEO_EXT.has(ext)) return 'video'
  if (AUDIO_EXT.has(ext)) return 'audio'
  if (IMAGE_EXT.has(ext)) return 'image'
  return 'other'
}

/** 媒体地址 → 展示用文件名（`?filename=` 优先，其次路径末段） */
export function mediaNameOf(url: string): string {
  if (!url) return ''
  const q = /[?&]filename=([^&]+)/i.exec(url)
  if (q) {
    try {
      return decodeURIComponent(q[1]!)
    } catch {
      return q[1]!
    }
  }
  const path = url.split('?')[0]!.split('#')[0]!
  return path.split('/').pop() ?? ''
}
