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
    else -> message?.stripServerCode() ?: "网络异常，请重试"
}

/**
 * 剥掉服务端业务错误码前缀：`2048:你必须绑定手机激活账号以进行此操作` → `你必须绑定手机…`。
 *
 * 业务码只对日志有意义（`00-conventions.md` §9.28），直接展示会让用户看到「2048:」这种噪音。
 * 全空或只剩码时回退原标题。
 */
private fun String.stripServerCode(): String {
    val stripped = replace(Regex("""^\s*\d{3,4}[:：]"""), "").trim()
    return stripped.ifBlank { this }
}