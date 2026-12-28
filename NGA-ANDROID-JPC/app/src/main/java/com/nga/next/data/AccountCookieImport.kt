package com.nga.next.data

import com.nga.webapi.model.NgaCookie
import com.nga.webapi.model.NgaCookieCodec

/** 手工粘贴 Cookie 导入的结果。 */
sealed interface CookieImportResult {
    /** 导入成功（缺 uname 时已用 Cookie 查到用户名补齐）。 */
    data object Ok : CookieImportResult

    /** 缺 `ngaPassportUid` / `ngaPassportCid`，不是可用的 Cookie。 */
    data object Invalid : CookieImportResult

    /** Cookie 格式完整，但用它查不到有效用户名（已失效 / 被服务端匿名化 / 网络失败）。 */
    data object LookupFailed : CookieImportResult
}

/**
 * 解析手工粘贴的 Cookie，并按需补齐用户名。
 *
 * - `ngaPassportUid` + `ngaPassportCid` 必填；`ngaPassportUrlencodedUname` 可省略：
 *   浏览器/抓包复制的 Cookie 经常只带这两项，之前会被直接判「Cookie 不完整」；
 * - 省略 uname 时调用 [lookupUname]（调用方用这两段 Cookie 查一次「自己的用户信息」拿到明文用户名），
 *   拿到后按服务端要求的 GB18030 百分号编码写回 [NgaCookie.unameEncoded]，后续请求与 WebView 登录的
 *   三元组完全一致；
 * - 查询失败或服务端返回匿名占位名（`UID<uid>` / `UID:<uid>`，说明 Cookie 没被认作登录态）视为导入失败。
 *
 * @return 结果与（成功时）可落库的完整三元组
 */
internal suspend fun resolveImportedCookie(
    raw: String,
    lookupUname: suspend (NgaCookie) -> String?,
): Pair<CookieImportResult, NgaCookie?> {
    val parsed = NgaCookieCodec.parse(raw, requireUname = false)
        ?: return CookieImportResult.Invalid to null
    if (parsed.unameEncoded.isNotEmpty()) return CookieImportResult.Ok to parsed

    val name = lookupUname(parsed)?.trim().orEmpty()
    if (name.isEmpty() || isAnonymousPlaceholder(name, parsed.uid)) {
        return CookieImportResult.LookupFailed to null
    }
    return CookieImportResult.Ok to parsed.copy(unameEncoded = NgaCookieCodec.encodeUname(name))
}

/** 服务端对未识别登录态的查询会返回 `UID<uid>` / `UID:<uid>` 占位名，不能当真实用户名入库。 */
internal fun isAnonymousPlaceholder(name: String, uid: Long): Boolean {
    val n = name.trim()
    return n == "UID$uid" || n == "UID:$uid" || n == "UID $uid"
}