/**
 * UrlConvApi — B 站短链 → BV 号（`b23.tv/<code>` → `BVxxxx`）
 *
 * 契约来源：`bbscode.js:3855-3877`（`parseVideoB32`）、`ResourceApi.md` 的 `url_conv` 段。
 *
 * `POST nuke.php?__lib=url_conv&__act=bili_from_btv&__output=3`，body `id=<短链 code>`：
 * - 成功：`data[0]` = `BV…`（B 站官方播放器 `?bvid=` 直接用）；
 * - 失败：`data[0]` = `404`（找不到视频）或 `504`（服务端繁忙），官方分别提示
 *   「未找到视频」「服务器忙 请稍后再试」。
 *
 * 为什么需要它：帖子里贴的 `https://b23.tv/xxxx` 是 B 站分享短链，本身不含 BV 号，
 * 无法直接拼 `player.bilibili.com/player.html?bvid=`；官方在渲染 `[flash]/[iframe]` 时
 * 会先换一次。本站只在「确实要点开播放」时调用，避免列表页批量请求。
 */
import { parseEnvelope, rawRequest } from './http'

/** 从任意 B 站链接里取短链 code（`b23.tv/xxxx` 或 `bili2233.cn/xxxx`） */
export function biliShortCodeOf(url: string): string | undefined {
  return /(?:b23\.tv|bili2233\.cn)\/([0-9A-Za-z]+)/i.exec(url)?.[1]
}

/**
 * 短链 code → BV 号。
 *
 * @throws 视频不存在 / 服务端繁忙时抛出带官方文案的错误
 */
export async function resolveBiliBvid(code: string): Promise<string> {
  const payload = await rawRequest(
    'nuke.php',
    { __lib: 'url_conv', __act: 'bili_from_btv', __output: 3, __inchst: 'UTF8' },
    'POST',
    { id: code },
  )
  const data = parseEnvelope<Record<string, unknown> | unknown[]>(payload)
  const first = Array.isArray(data) ? data[0] : (data as Record<string, unknown> | null)?.['0']
  const value = String(first ?? '')
  if (value === '404') throw new Error('未找到视频')
  if (value === '504') throw new Error('服务器忙，请稍后再试')
  if (!/^BV[0-9A-Za-z]+$/.test(value)) throw new Error('未找到视频')
  return value
}
