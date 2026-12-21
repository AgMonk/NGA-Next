/**
 * 官方 HTML 中的用户中心链接 → 本站用户中心路由
 *
 * **为什么需要改写**：NGA 官方 HTML 里的用户链接是站点页面地址
 * `/nuke.php?func=ucp&uid=<UID>`（实测 2026-12-09，权限页 `view_privilege` 返回）。
 * 若原样交给浏览器，点开就是整页跳到 bbs.nga.cn，SPA 上下文（登录态、路由栈）全丢；
 * 且「复制链接地址 / 在新标签页打开 / 右键→在新标签页打开」拿到的仍是站外地址。
 *
 * **改写策略**：把这类 `<a>` 的 href 换成站内路由 `/user/<UID>`，
 * 并加 `data-nga-uid` 标记，组件据此做 vue-router 站内跳转（无整页刷新）。
 * 新标签页/中键等浏览器原生行为落在站内地址上，符合预期。
 *
 * 契约来源：
 * - 权限页链接形态见 `NGA-WEB-API/documents/TopicListApi.md` §7 与
 *   `00-conventions.md` 9.20.6（实测 fid=7/463/321/-61285727 等 10 个版面，
 *   形态唯一：`/nuke.php?func=ucp&uid=<UID>`，单引号 href）
 * - 官方 JS 同款模板：`notification.js:79` 的 `_U`
 *
 * **未覆盖形态**：`func=ucp&username=<NAME>`（官方 JS `bbscode.js:842` 的 `[@名字]`）。
 * 权限页实测不下发该形态（版主/副版主一律给 uid），故不在此处处理；
 * 正文 `[@名字]` 提及由 `BbsCodeRender.vue` 直接在点击时走
 * `api/user.resolveUserByNameOrUid`（先用户名、纯数字查不到再按 uid）后进站内用户中心，
 * `ucp get` 按 username 反查 uid 的契约见 `UserApi.md` §3。
 */

/** 从 href 中解析用户中心 uid（`/nuke.php?func=ucp&uid=123`，含绝对/相对形态） */
export function ucpUidOf(href: string | null | undefined): string | null {
  if (!href) return null
  // HTML 属性里的 `&` 可能被转义成 `&amp;`
  const raw = href.replace(/&amp;/gi, '&')
  const qi = raw.indexOf('?')
  if (qi < 0) return null
  const params = new URLSearchParams(raw.slice(qi + 1).split('#')[0])
  // 只有旧式功能页链接（func=ucp）才是「用户中心页」；
  // `__lib=ucp&__act=get` 是 API 形态，不是页面链接。
  if (params.get('func') !== 'ucp') return null
  const uid = params.get('uid')
  return uid && /^\d+$/.test(uid) ? uid : null
}

/** `<a>` 开标签的属性串（引号内的 `>` 不作为标签结束） */
const ANCHOR_RE = /<a\b((?:[^>"']|"[^"]*"|'[^']*')*)>/gi
/** 属性串里的 href（单/双/无引号皆可） */
const HREF_RE = /href\s*=\s*(?:'([^']*)'|"([^"]*)"|([^\s>]+))/i

/**
 * 把官方 HTML 中的用户中心链接改写为站内路由链接。
 *
 * @param html 官方 HTML 片段
 * @param toUserPath uid → 站内用户中心地址（由调用方用 router.resolve 生成，
 *                    以便跟随路由 base 配置）
 * @returns 改写后的 HTML；非用户中心链接原样保留
 */
export function rewriteUserCenterLinks(
  html: string,
  toUserPath: (uid: string) => string,
): string {
  if (!html) return html
  return html.replace(ANCHOR_RE, (tag, attrs: string) => {
    const m = HREF_RE.exec(attrs)
    if (!m) return tag
    const href = m[1] ?? m[2] ?? m[3] ?? ''
    const uid = ucpUidOf(href)
    if (!uid) return tag
    const quote = m[1] !== undefined ? "'" : m[2] !== undefined ? '"' : ''
    // 换 href：站内路由；并去掉 target="_blank"（站内跳转应留在当前标签页）
    let next = attrs.replace(HREF_RE, `href=${quote}${toUserPath(uid)}${quote}`)
    next = next.replace(/\s+target\s*=\s*(?:'[^']*'|"[^"]*")/i, '')
    if (!/data-nga-uid/i.test(next)) next += ` data-nga-uid='${uid}'`
    return `<a${next}>`
  })
}
