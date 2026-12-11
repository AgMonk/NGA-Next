/**
 * B 站链接识别（`[iframe]` / `[flash]` / `[media]` 共用）
 *
 * 官方只对 `checkIframeTable` 白名单（wow.178.com / challonge.com / music.163.com）
 * 的 `[iframe]` 做内嵌（`bbscode.js:751-776`、`commonSpec.js:1000`），B 站不在表内；
 * 但 B 站是正文里最常见的嵌入目标，本站按用户要求（2026-12-11）扩展支持：
 *
 * | 形态 | 例 |
 * |---|---|
 * | 视频页 | `https://www.bilibili.com/video/BV1xx411c7mD` / `.../video/av123` |
 * | 移动端视频页 | `https://m.bilibili.com/video/BV1xx` |
 * | 官方播放器 | `//player.bilibili.com/player.html?bvid=BV1xx&page=2`（`[iframe]` 常见写法） |
 * | 分享短链 | `https://b23.tv/xxxx` / `https://bili2233.cn/xxxx`（需异步换 BV 号） |
 *
 * 只认 B 站域名，避免把普通链接误判成视频。
 */

export interface BiliRef {
  /** BV 号 */
  bvid?: string
  /** av 号（老视频） */
  aid?: string
  /** 分 P（`?p=2` / `&page=2`） */
  page?: number
  /** 短链 code（`b23.tv/xxxx`），需调 `url_conv bili_from_btv` 换 BV */
  short?: string
}

/** 是否 B 站域名（含播放器域与短链域） */
function isBiliHost(url: string): boolean {
  return /(?:^|\/\/|\.)(?:bilibili\.com|b23\.tv|bili2233\.cn)\//i.test(url)
}

/**
 * B 站链接 → 引用信息；非 B 站链接返回 `undefined`。
 *
 * 不解析重定向、不发请求；短链只取 code，由调用方按需换 BV（`api/urlConv`）。
 */
export function biliRefOf(url: string | undefined | null): BiliRef | undefined {
  if (!url) return undefined
  const u = url.trim()
  if (!u || !isBiliHost(u)) return undefined

  const ref: BiliRef = {}

  // 官方播放器地址里的参数优先（`player.bilibili.com/player.html?bvid=…&aid=…&page=…`）
  const pbv = /[?&]bvid=(BV[0-9A-Za-z]+)/i.exec(u)?.[1]
  const paid = /[?&]aid=(\d+)/i.exec(u)?.[1]
  if (pbv) ref.bvid = pbv
  if (paid) ref.aid = paid

  // 视频页路径
  const pvb = /\/video\/(BV[0-9A-Za-z]+)/i.exec(u)?.[1]
  const pav = /\/video\/av(\d+)/i.exec(u)?.[1]
  if (!ref.bvid && pvb) ref.bvid = pvb
  if (!ref.aid && pav) ref.aid = pav

  // 分 P：视频页用 `?p=`，播放器页用 `?page=`（两者都可能是 `p=`）
  const page = /[?&](?:p|page)=(\d+)/i.exec(u)?.[1]
  if (page) {
    const n = Number(page)
    if (Number.isFinite(n) && n > 0) ref.page = n
  }

  // 短链
  const short = /(?:b23\.tv|bili2233\.cn)\/([0-9A-Za-z]+)/i.exec(u)?.[1]
  if (short) ref.short = short

  if (!ref.bvid && !ref.aid && !ref.short) return undefined
  return ref
}

/** 是否 B 站链接（用于渲染分支判断） */
export function isBiliUrl(url: string | undefined | null): boolean {
  return !!biliRefOf(url)
}