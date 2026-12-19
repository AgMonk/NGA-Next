/**
 * NGA 站内链接识别（BBCode `[url]` 与正文裸链共用）
 *
 * **目标**：把指向 NGA 各站点的页面地址统一改写成**本站路由**，点击后由
 * vue-router 站内跳转——不整页跳到 bbs.nga.cn，SPA 的登录态/路由栈不丢；
 * 右键「复制链接 / 新标签页打开」拿到的也是站内地址。
 *
 * **覆盖的官方地址形态**（以官方 JS 的拼装结果为准）：
 * - `read.php?tid=<tid>[&page=<n>|&authorid=<uid>][&pid=<pid>][#pid<pid>Anchor]` → `/topic/<tid>`
 * - `read.php?pid=<pid>[&to=1]`（无 tid）→ `/topic` + `pid`（由详情页走 to=1 换算主题与页码）
 * - `thread.php?fid=<fid>` / `forum.php?fid=<fid>` → `/forum/<fid>`
 * - `thread.php?stid=<stid>` / `forum.php?stid=<stid>` → `/set/<stid>`
 * - `thread.php?tid=<tid>` → `/topic/<tid>`
 * - `nuke.php?func=ucp&uid=<uid>` → `/user/<uid>`
 *
 * 域名白名单见 NGA_HOSTS；也接受站内相对形态（`/read.php?...`、`./read.php?...`）。
 * 非白名单域名的 http(s) 链接一律返回 undefined（调用方按外链处理）。
 */
import type { RouteLocationRaw } from 'vue-router'

/** NGA 各站域名（不含协议） */
const NGA_HOSTS = new Set([
  'bbs.nga.cn',
  'nga.cn',
  'www.nga.cn',
  'ngabbs.com',
  'www.ngabbs.com',
  'nga.178.com',
  'bbs.nga.178.com',
  'g.nga.cn',
])

/**
 * 裸链正则：NGA 域名 + 可选路径。
 * 路径字符排除空白、引号、尖括号、中文标点/括号（正文里链接常被中文标点收尾）。
 */
const NGA_URL_RE =
  /(?:https?:\/\/)?(?:bbs\.nga\.cn|ngabbs\.com|bbs\.nga\.178\.com|nga\.178\.com|g\.nga\.cn|www\.nga\.cn|nga\.cn)(?:\/[^\s<>"'）】」』】，。；：！？、\u3000]*)?/gi

/** 数字参数（正数） */
function numberParam(params: URLSearchParams, key: string): number | undefined {
  const raw = params.get(key)
  if (raw === null || raw === '') return undefined
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/** `#pid123Anchor` / `#P123` → 123 */
function pidFromHash(hash: string): number | undefined {
  const m = /^#(?:pid|P)(\d+)/i.exec(hash)
  if (!m) return undefined
  const n = Number(m[1])
  return Number.isFinite(n) && n > 0 ? n : undefined
}

/** 把地址规整成「站内相对形态」；返回 undefined 表示外部链接 */
function toSitePath(raw: string): string | undefined {
  let text = raw.trim().replace(/&amp;/gi, '&')
  if (!text) return undefined

  if (/^https?:\/\//i.test(text)) {
    let u: URL
    try {
      u = new URL(text)
    } catch {
      return undefined
    }
    if (!NGA_HOSTS.has(u.hostname.toLowerCase())) return undefined
    return `${u.pathname}${u.search}${u.hash}`
  }

  if (text.startsWith('//')) {
    const m = /^\/\/([^/?#]+)(.*)$/.exec(text)
    if (!m || !NGA_HOSTS.has(m[1].toLowerCase())) return undefined
    return m[2] || '/'
  }

  // 无协议裸域名形态（如 bbs.nga.cn/read.php?tid=1）：仅白名单 NGA 域名按站内处理
  const bare = /^([a-z0-9.-]+)(?=[/?#]|$)/i.exec(text)
  if (bare && NGA_HOSTS.has(bare[1].toLowerCase())) {
    return text.slice(bare[0].length) || '/'
  }

  // 站内相对形态：./read.php、/read.php、read.php
  return text.startsWith('./') ? text.slice(1) : text
}

/** 页面地址 → 站内路由；非站内地址返回 undefined */
export function parseNgaLink(raw: string | null | undefined): RouteLocationRaw | undefined {
  if (!raw) return undefined
  const sitePath = toSitePath(raw)
  if (!sitePath) return undefined

  let u: URL
  try {
    u = new URL(sitePath.startsWith('/') ? sitePath : `/${sitePath}`, 'https://bbs.nga.cn')
  } catch {
    return undefined
  }

  const path = u.pathname.replace(/\/+$/, '') || '/'
  const params = u.searchParams
  const hash = u.hash

  switch (path) {
    case '/read.php': {
      const tid = numberParam(params, 'tid')
      const pid = numberParam(params, 'pid') ?? pidFromHash(hash)
      const authorid = numberParam(params, 'authorid')
      const pageRaw = params.get('page') ?? ''
      const page = pageRaw === 'e' ? 'e' : /^\d+$/.test(pageRaw) ? pageRaw : undefined

      if (!tid) {
        // 无 tid：只能靠 pid 走 to=1 定位（详情页 syncLoad 用 query.pid 换算主题与页码）
        return pid ? { name: 'topic-read', params: { tid: '0' }, query: { pid: String(pid) } } : undefined
      }

      // 带 pid 的地址一律走 **to=1 定位**：URL/正文里的 page 常是旧快照，
      // 楼层增删后会指错页；`query.pid` 由详情页换算真实页码（用户要求，2026-12-09）。
      if (pid) {
        const pidQuery: Record<string, string> = { pid: String(pid) }
        if (authorid) pidQuery.authorid = String(authorid)
        return { name: 'topic-read', params: { tid: String(tid) }, query: pidQuery }
      }

      const query: Record<string, string> = {}
      if (page) query.page = page
      if (authorid) query.authorid = String(authorid)
      return { name: 'topic-read', params: { tid: String(tid) }, query }
    }
    case '/thread.php':
    case '/forum.php': {
      const tid = numberParam(params, 'tid')
      if (tid) return { name: 'topic-read', params: { tid: String(tid) } }
      const stid = numberParam(params, 'stid')
      if (stid) return { name: 'topic-list-set', params: { stid: String(stid) } }
      const fid = params.get('fid')
      if (fid && /^-?\d+$/.test(fid)) return { name: 'topic-list', params: { fid } }
      return undefined
    }
    case '/nuke.php': {
      if (params.get('func') === 'ucp') {
        const uid = params.get('uid')
        if (uid && /^\d+$/.test(uid)) return { name: 'user-center', params: { uid } }
      }
      return undefined
    }
    default:
      return undefined
  }
}

export interface TextSegment {
  /** 原样文本 */
  text: string
  /** 命中站内链接时的路由目标 */
  link?: RouteLocationRaw
}

/** 把一段文本按「站内链接 / 普通文本」切分（正文裸链识别） */
export function splitNgaLinks(text: string): TextSegment[] {
  if (!text) return []
  const out: TextSegment[] = []
  NGA_URL_RE.lastIndex = 0
  let last = 0
  let m: RegExpExecArray | null
  while ((m = NGA_URL_RE.exec(text)) !== null) {
    const raw = m[0]
    const link = parseNgaLink(raw)
    if (!link) continue
    if (m.index > last) out.push({ text: text.slice(last, m.index) })
    out.push({ text: raw, link })
    last = m.index + raw.length
  }
  if (!last) return [{ text }]
  if (last < text.length) out.push({ text: text.slice(last) })
  return out
}
