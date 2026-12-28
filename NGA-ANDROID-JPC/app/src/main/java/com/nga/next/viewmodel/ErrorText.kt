package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException

/**
 * 面向用户的一句话错误文案。
 *
 * [NgaApiException] 的 `message` 是给日志看的中性串（`NGA 返回错误 http=200 msg=…`），
 * 直接丢到界面上很难读，所以优先取服务端 `error` 的 `detail`。
 */
internal fun Throwable.userMessage(fallback: String = "加载失败"): String = when (this) {
    is NgaApiException.ApiError -> detail?.stripServerCode() ?: fallback
    is NgaApiException.NoResult -> message?.stripServerCode() ?: fallback
    is NgaApiException.ParseError -> readableParseError(fallback)
    else -> message?.stripServerCode() ?: "网络异常，请重试"
}

/**
 * 解析失败的两副面孔：
 *
 * - 业务层给了短句（如「解析失败（该用户设置了隐私）」）→ 原样用，它本身就能读懂；
 * - 只有诊断信封（`envelope(len=890, head=<html>…`）或长到没法当提示语 → 换成一句人话，
 *   否则用户会看到整段响应头尾（2026-12-15 真机签名编辑页就是这样）。
 */
private fun NgaApiException.ParseError.readableParseError(fallback: String): String {
    val raw = message?.stripServerCode().orEmpty()
    val looksLikeEnvelope = raw.length > 80 || raw.contains("envelope(") || raw.contains("<html")
    return if (raw.isEmpty() || looksLikeEnvelope) {
        "$fallback：服务端返回了异常页面，请稍后重试"
    } else {
        raw
    }
}

/**
 * 剥掉服务端业务错误码前缀：`2048:你必须绑定手机激活账号以进行此操作` → `你必须绑定手机…`。
 *
 * 业务码只对日志有意义（`00-conventions.md` §9.28），直接展示会让用户看到「2048:」这种噪音。
 * 全空或只剩码时回退原标题。
 *
 * 码长按 **1–4 位**处理：常见的是 4 位（`2048`）与 3 位（`410`），但 `view_privilege` 这类
 * 版面接口实测会回 **2 位码**（`56:版面ID541不存在`），按 3 位起算就漏了（2026-12-15 权限弹窗
 * 直接把「56:」摆到界面上）。
 */
private fun String.stripServerCode(): String {
    val stripped = replace(Regex("""^\s*\d{1,4}[:：]"""), "").trim()
    return stripped.ifBlank { this }
}