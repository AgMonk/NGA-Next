package com.nga.webapi.core

/**
 * NGA 接口异常分类（契约见 `NGA-WEB-API/documents/00-conventions.md`）：
 * 503 = `__lib=ucp` 限流（约 8 连发、冷却约 90s）；410 = 搜索无结果；404 = 版面不存在；
 * 403 = 该版面/该操作需要登录态（部分版面还要签到，见 `00-conventions` §9.51）。
 */
sealed class NgaApiException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /**
     * 服务端回的 JSON 错误。
     *
     * @param httpCode HTTP 状态码；业务错误（HTTP 200 + `error:{...}`）时为 null
     * @param code `error` 里的业务码，如 `2048`；`{"error":["1:未登录"]}` 这种取前导数字 `1`
     * @param detail 去掉 HTML 标签后的文案
     */
    class ApiError(val httpCode: Int?, val code: Int?, val detail: String?) :
        NgaApiException(build(httpCode, code, detail))

    /** 未登录（HTTP 403 且文案是「未登录」，或业务码 1）——UI 应引导登录而不是报错。 */
    class NotLoggedIn(val detail: String?) : NgaApiException(detail ?: "未登录")

    /** HTTP 503：被限流，应当退避重试（15/30/60s）。 */
    class RateLimited(val retryAfterSeconds: Int = 90) : NgaApiException("NGA 限流（503），请冷却后重试")

    /**
     * HTTP 410：搜索无结果。官方文案走 `error.0`（`2048:没有符合条件的结果`），
     * [detail] 是剥离错误码与 HTML 后的文案；UI 按「无结果」展示而不是异常。
     */
    class NoResult(val detail: String? = null) : NgaApiException(detail ?: "没有符合条件的结果")

    /** HTTP 404：版面或主题不存在。 */
    class NotFound(val url: String) : NgaApiException("资源不存在：$url")

    /** 解析失败：GB18030 解码、裸键补引号、HTML 降级都失败时抛这个。 */
    class ParseError(val stage: String, cause: Throwable? = null) :
        NgaApiException("解析失败（$stage）", cause)

    /** 网络层失败（含超时、DNS、SNI 握手失败）。 */
    class Network(cause: Throwable) : NgaApiException("网络错误：${cause.message}", cause)

    private companion object {
        fun build(httpCode: Int?, code: Int?, detail: String?): String = buildString {
            append("NGA 返回错误")
            httpCode?.let { append(" http=").append(it) }
            code?.let { append(" code=").append(it) }
            detail?.let { append(" msg=").append(it) }
        }
    }
}
