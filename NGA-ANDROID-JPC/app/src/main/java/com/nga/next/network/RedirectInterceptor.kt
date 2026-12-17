package com.nga.next.network

import okhttp3.Interceptor
import okhttp3.Response
import okio.Buffer
import java.io.IOException

/**
 * 302/3xx 拦截（开发计划 §5.9，对应 nginx 的 `proxy_intercept_errors` + `error_page 30x`）。
 *
 * NGA 用 302 表达三件事，必须分开处理，不能交给 OkHttp 自动跟随：
 * 1. `to=1` 的楼层定位 → 跳到 `read.php?tid=…&page=N#pid…`，要把页码解析出来；
 * 2. 登录态失效 → 跳 `login.php` / `ucp.php`，抛 `SessionExpired` 引导重登；
 * 3. 其它跳转（域名切换、活动页）→ 抛 `Redirect` 交给上层决定。
 *
 * A16 域名切换：若 302 落到另一个候选主域（`NgaDomain.isSiteHost`），不自动跟随、也不自动
 * 改写本地选中域，仍按第 3 类抛 `Redirect`，仅在异常上标记 [NgaNetworkException.Redirect.candidateDomainRedirect]；
 * read.php 的页码 / pid 解析口径与旧行为完全一致，不受候选域影响。
 */
class RedirectInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isRedirect) return response

        val location = response.header("Location").orEmpty()
        response.close()

        val target = request.url.resolve(location)
        val path = target?.encodedPath.orEmpty()
        val toCandidateDomain = NgaDomain.isSiteHost(target?.host)

        throw when {
            path.contains("login.php") || path.contains("ucp.php") -> NgaNetworkException.SessionExpired(location)
            request.url.encodedPath.endsWith("read.php") -> {
                val page = target?.queryParameter("page")?.toIntOrNull()
                val pid = target?.fragment?.takeIf { it.startsWith("pid") }?.removePrefix("pid")
                NgaNetworkException.Redirect(location, page, pid?.toLongOrNull(), toCandidateDomain)
            }
            else -> NgaNetworkException.Redirect(location, null, null, toCandidateDomain)
        }
    }
}

/** 客户端侧的网络异常（与 API 模块的 [com.nga.webapi.core.NgaApiException] 分开：这里只描述传输层现象）。 */
sealed class NgaNetworkException(message: String) : IOException(message) {
    class Redirect(
        val location: String,
        val page: Int?,
        val pid: Long?,
        /** 302 目标是否为另一个候选主域（A16）；默认 false，保持旧调用方语义不变。 */
        val candidateDomainRedirect: Boolean = false,
    ) : NgaNetworkException("重定向到 $location（page=$page pid=$pid）")

    class SessionExpired(val location: String) : NgaNetworkException("登录态失效，需要重新登录")

    class UpstreamUnavailable(cause: Throwable? = null) : NgaNetworkException("NGA 暂不可用，稍后重试")

    class TooLarge(val bytes: Long, val limit: Long) : NgaNetworkException("响应过大：$bytes > $limit")
}

/** 响应体积护栏（对应 nginx `client_max_body_size 16m` 的反向保护：防止被灌爆内存）。 */
class SizeGuardInterceptor(private val maxBytes: Long = 8L * 1024 * 1024) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val length = response.body.contentLength()
        if (length > maxBytes) {
            response.close()
            throw NgaNetworkException.TooLarge(length, maxBytes)
        }
        return response
    }
}

/** 仅用于读 body 前的兜底工具（目前未接入，保留给 HTML 降级路径比对原文）。 */
internal fun Response.peekBodyString(limit: Long = 4096): String =
    peekBody(limit).source().let { src -> Buffer().also { src.readAll(it) }.readUtf8() }
