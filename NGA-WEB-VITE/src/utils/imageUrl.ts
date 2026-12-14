/**
 * NGA 静态资源 URL → 本站代理前缀改写
 *
 * 部署形态（nginx nga-web.conf / vite.config.ts）：
 * - `/static/attach/` → img.nga.cn（头像 avatars、附件 attachments、mon_* 图床）
 * - `/static/res/`    → img4.nga.cn（表情、徽章、版面 icon 等静态资源）
 *
 * 数据来源的 URL 形态：
 * - `__U[uid].avatar`：`https://img.nga.cn/avatars/...`（可含 `|` 多头像分隔）；
 *   关注列表的 `avatar` 仍常见 `http://img.nga.178.com/avatars/...`（同一附件后端，见 toProxyUrl）
 * - `__R[i].attachs[n].url`：相对路径（`./mon_...` 或 `mon_...`），基于 img.nga.cn 根
 * - BBCode `[img]`/`[attach]`：`./mon_...` 相对路径
 * - 徽章/表情：img4.nga.178.com（构造后传入本函数）
 */

/** 站内附件/头像基域（直连形态） */
export const ATTACH_ORIGIN = 'https://img.nga.cn'
/** 站内静态资源基域（直连形态） */
export const RES_ORIGIN = 'https://img4.nga.cn'

/**
 * 原始地址 → **直连**地址（不经站内代理）。
 *
 * 与 `toProxyUrl` 互为镜像：
 * - `/static/attach/x` → `https://img.nga.cn/x`
 * - `/static/res/x`    → `https://img4.nga.cn/x`
 * - `https://img.nga.cn/x` / `img4.nga.cn` → 原样（仍是直连）
 * - `img*.nga.178.com` 老域名 → **换域名**成 `img.nga.cn` / `img4.nga.cn`，路径与查询串原样
 * - `./mon_x` 相对路径 → `https://img.nga.cn/attachments/mon_x`
 * - 站外绝对 URL → 原样（https 页面把 `http://` 升级，避免混合内容）
 */
export function toDirectUrl(url: string | undefined | null): string | undefined {
  if (!url) return undefined
  const u = url.trim()
  if (!u) return undefined
  if (u.startsWith('/static/attach/')) return `${ATTACH_ORIGIN}/${u.slice('/static/attach/'.length)}`
  if (u.startsWith('/static/res/')) return `${RES_ORIGIN}/${u.slice('/static/res/'.length)}`
  if (u.startsWith('/static/')) return undefined
  if (/^https?:\/\//i.test(u)) {
    const legacy = legacy178Target(u)
    if (legacy) return legacy
    return upgradeScheme(u)
  }
  const p = u.replace(/^\.\//, '').replace(/^\//, '')
  const full = /^attachments\//i.test(p) ? p : `attachments/${p}`
  return `${ATTACH_ORIGIN}/${full}`
}

/**
 * 178 图片域名 → 对应 `nga.cn` 域名的直连地址（不是 178 域名返回 undefined）。
 *
 * 2026-12-14 实测（`00-conventions.md` §9.57）：`img*.nga.178.com` 全系连不上，
 * 直连侧必须**换域名**（路径、查询串原样）：
 * - `img4.nga.178.com` → `img4.nga.cn`（`/ngabbs/` 静态资源：徽章、表情、换脸图）
 * - 其余 `imgN.nga.178.com`（`img` / `img9` …）→ `img.nga.cn`（附件、头像）
 */
function legacy178Target(u: string): string | undefined {
  const m = /^https?:\/\/(img\d*\.nga\.178\.com)\/(.*)$/i.exec(u)
  if (!m) return undefined
  const host = m[1].toLowerCase() === 'img4.nga.178.com' ? RES_ORIGIN : ATTACH_ORIGIN
  return `${host}/${m[2]}`
}

/** 相对附件路径 → 站内附件代理地址。
 *
 * 实测（2026-12-09）：BBCode `[img]./mon_201802/07/x.png` 的相对路径基于
 * `img.nga.cn/attachments/`（官方 `bbscode.js:4512` `__ATTACH_BASE_VIEW+'/attachments'`），
 * 站内代理 `/static/attach/` 直指 img.nga.cn 根，故需补 `attachments/` 前缀：
 * `/static/attach/attachments/mon_xxx` → 200（不加则 404）。
 */
export function attachProxyUrl(path: string): string {
  const p = path.replace(/^\.\//, '').replace(/^\//, '')
  const full = /^attachments\//i.test(p) ? p : `attachments/${p}`
  return `/static/attach/${full}`
}

/** https 页面把外部 `http://` 地址升级为 `https://`（混合内容会被浏览器直接拦截） */
function upgradeScheme(url: string): string {
  if (typeof location === 'undefined' || location.protocol !== 'https:') return url
  return url.replace(/^http:\/\//i, 'https://')
}

/** 绝对/相对 URL → 站内代理地址；已站内化的原样返回 */
export function toProxyUrl(url: string | undefined | null): string | undefined {
  if (!url) return undefined
  const u = url.trim()
  if (!u) return undefined
  if (u.startsWith('/static/')) return u
  if (/^https?:\/\//i.test(u)) {
    // img.nga.cn（头像/附件基域）
    const mAttach = /^https?:\/\/img\.nga\.cn\/(.*)$/i.exec(u)
    if (mAttach) return `/static/attach/${mAttach[1]}`
    // img.nga.178.com：老版头像/附件基域（关注列表 `avatar` 实测仍大量用它），
    // 与 img.nga.cn 同一后端，统一走 `/static/attach/`（实测 2026-12-10：代理 200）。
    const mAttach178 = /^https?:\/\/img\.nga\.178\.com\/(.*)$/i.exec(u)
    if (mAttach178) return `/static/attach/${mAttach178[1]}`
    // img4.nga.178.com / img4.nga.cn（静态资源）
    const mRes = /^https?:\/\/img4\.nga\.(?:178\.com|cn)\/(.*)$/i.exec(u)
    if (mRes) return `/static/res/${mRes[1]}`
    // 其余 imgN.nga.178.com（img9 等，178 图片域名 2026-12-14 起全系连不上，见 §9.57）：
    // 与 img.nga.cn 同后端，按附件走 `/static/attach/`
    const mOther178 = /^https?:\/\/img\d*\.nga\.178\.com\/(.*)$/i.exec(u)
    if (mOther178) return `/static/attach/${mOther178[1]}`
    // 站外资源：https 页面上把 http 图片升级，否则被当成混合内容拦截
    return upgradeScheme(u)
  }
  return attachProxyUrl(u)
}

/**
 * 头像字符串 → 头像 URL 数组（首个可用）。
 *
 * 形态（ts-nga-local `parseAvatars` 同源）：单 URL；`|` 分隔多张；
 * `|.a` 后缀为同目录变体（按最后一个 `/` 截前缀重组）。
 */
export function avatarUrlsOf(avatar: string | undefined | null): string[] {
  const raw = avatar?.trim()
  if (!raw) return []
  const https = raw.replace(/^http:/i, 'https:')
  if (https.includes('|.a')) {
    const parts = https.split('|.a')
    const prefix = parts[0].substring(0, parts[0].lastIndexOf('/'))
    return parts.map((p) => prefix + p.replace(prefix, ''))
  }
  if (https.includes('|')) return https.split('|')
  return [https]
}
