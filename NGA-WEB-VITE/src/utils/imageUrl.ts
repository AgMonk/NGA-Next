/**
 * NGA 静态资源 URL → 本站代理前缀改写
 *
 * 部署形态（nginx nga-web.conf / vite.config.ts）：
 * - `/static/attach/` → img.nga.cn（头像 avatars、附件 attachments、mon_* 图床）
 * - `/static/res/`    → img4.nga.cn（表情、徽章、版面 icon 等静态资源）
 *
 * 数据来源的 URL 形态：
 * - `__U[uid].avatar`：`https://img.nga.cn/avatars/...`（可含 `|` 多头像分隔）
 * - `__R[i].attachs[n].url`：相对路径（`./mon_...` 或 `mon_...`），基于 img.nga.cn 根
 * - BBCode `[img]`/`[attach]`：`./mon_...` 相对路径
 * - 徽章/表情：img4.nga.178.com（构造后传入本函数）
 */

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
    // img4.nga.178.com / img4.nga.cn（静态资源）
    const mRes = /^https?:\/\/img4\.nga\.(?:178\.com|cn)\/(.*)$/i.exec(u)
    if (mRes) return `/static/res/${mRes[1]}`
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
