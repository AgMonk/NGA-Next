package com.nga.webapi.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 单账号的 Cookie 来源。只认三元组（`ngaPassportUid` / `ngaPassportUrlencodedUname` /
 * `ngaPassportCid`），见 `00-conventions` §9.26；`Set-Cookie` 一律不落库。
 */
fun interface NgaCookieSource {
    /** 返回形如 `ngaPassportUid=1; ngaPassportCid=xx；...` 的 Cookie 头；未登录返回 null。 */
    fun cookieHeader(): String?
}

/** 响应字节的解码策略，只有「原样存原样吐」的端点才用第二档（§9.50）。 */
enum class DecodeMode {
    /** 默认：整包 GB18030。 */
    GB18030,

    /** `thread.php` / `forum.php` 的 `__output` JSON：**真 UTF-8**；`read.php` 例外，见下档。 */
    UTF8,

    /**
     * 屏蔽配置、`read.php` 这类字段用：UTF-8 严格优先，失败回退 GB18030。
     *
     * `read.php?__output=8` 实测声明 `charset=GBK` 且 `__inchst=UTF8` 不生效
     * （`00-conventions.md` §9.53），用它才能同时兼容两种服务端输出。
     */

    /** 屏蔽配置这类字段用：UTF-8 严格优先，失败回退 GB18030。 */
    UTF8_STRICT_THEN_GB18030;

    fun decode(bytes: ByteArray): String = when (this) {
        GB18030 -> NgaCharset.decode(bytes)
        UTF8 -> NgaCharset.decodeUtf8(bytes)
        UTF8_STRICT_THEN_GB18030 -> NgaCharset.decodeStrictUtf8ThenGb18030(bytes)
    }
}

/**
 * API 模块的最小可用客户端（对应 开发计划 §14 任务 2/3）。
 *
 * 职责边界：
 * - 这里只做「请求 + 解码 + 错误归一」，业务解析在 `api/` 下的 `XxxApi.kt`；
 * - 网络底座（大写 SNI、IP 池 DNS、302 拦截、四档超时）在 App 的 `network/` 里装配，
 *   通过构造参数把配好的 [OkHttpClient] 传进来，API 模块不依赖 Android；
 * - 静态域名默认用 `https://bbs.nga.cn`。
 */
class NgaClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: HttpUrl = "https://bbs.nga.cn".toHttpUrl(),
    private val cookies: NgaCookieSource = NgaCookieSource { null },
    private val userAgent: String = UA,
) {

    /**
     * 发一个 GET，返回解码后的原始文本（未做 JSON 解析）。
     *
     * @param path 以 `/` 开头，如 `/nuke.php`
     * @param params 查询参数；`__output` 由调用方显式给，不在这里猜（§5.1 端点矩阵）
     */
    suspend fun getRaw(
        path: String,
        params: Map<String, String> = emptyMap(),
        decode: DecodeMode = DecodeMode.GB18030,
    ): String = withContext(Dispatchers.IO) {
        val request = baseRequest(path, params).get().build()
        execute(request, decode)
    }

    /**
     * 发一个 POST，`form` 走 `application/x-www-form-urlencoded`（OkHttp 按 UTF-8 百分号编码，
     * 这正是 NGA 写接口要求的形态，见 §9.50 第 3 条）。
     *
     * 注意：**空 `form` 也会带 `Content-Length: 0`**，否则 nginx 以 411 拒绝（§9.8）。
     */
    suspend fun postRaw(
        path: String,
        params: Map<String, String> = emptyMap(),
        form: Map<String, String> = emptyMap(),
        decode: DecodeMode = DecodeMode.GB18030,
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val request = baseRequest(path, params).post(body).build()
        execute(request, decode)
    }

    /**
     * 发一个 GET 到**完整 URL**（图床动态地址，如 `https://img8.nga.cn/attach.php?...`），
     * 不走 [baseUrl] 相对拼接。Header / Cookie 口径与 [baseRequest] 一致：`.php` 路径才带 Cookie。
     */
    suspend fun getUrlRaw(
        url: String,
        decode: DecodeMode = DecodeMode.GB18030,
    ): String = withContext(Dispatchers.IO) {
        val request = absoluteRequest(url).get().build()
        execute(request, decode)
    }

    /**
     * 发一个 `application/x-www-form-urlencoded` POST 到**完整 URL**（图床 `upload` / `uupload` 分支：
     * 实测只认 urlencoded，multipart 报 error_code=6）。
     */
    suspend fun postUrlFormRaw(
        url: String,
        form: Map<String, String> = emptyMap(),
        decode: DecodeMode = DecodeMode.GB18030,
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val request = absoluteRequest(url).post(body).build()
        execute(request, decode)
    }

    /**
     * 发一个 multipart/form-data POST 到**完整 URL**（附件上传的 `attach_url` 是 prepare
     * 响应给的绝对地址，如 `https://img8.nga.cn/attach.php`，不走 baseUrl 拼接）。
     *
     * 请求头与 [baseRequest] 同口径：UA、Referer、`.php` 路径才带 Cookie。
     */
    suspend fun postMultipartRaw(
        url: String,
        parts: List<okhttp3.MultipartBody.Part>,
        decode: DecodeMode = DecodeMode.GB18030,
    ): String = withContext(Dispatchers.IO) {
        val request = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Referer", "$baseUrl/")
            .apply {
                if (url.substringBefore('?').endsWith(".php")) {
                    cookies.cookieHeader()?.let { header("Cookie", it) }
                }
            }
            .post(okhttp3.MultipartBody.Builder()
                .setType(okhttp3.MultipartBody.FORM)
                .apply { parts.forEach { addPart(it) } }
                .build())
            .build()
        execute(request, decode)
    }

    private fun absoluteRequest(url: String) =
        Request.Builder()
            .url(url.toHttpUrl())
            .header("User-Agent", userAgent)
            .header("Referer", "$baseUrl/")
            .apply {
                if (url.substringBefore('?').endsWith(".php")) {
                    cookies.cookieHeader()?.let { header("Cookie", it) }
                }
            }

    private fun baseRequest(path: String, params: Map<String, String>) =
        Request.Builder()
            .url(urlOf(path, params))
            .header("User-Agent", userAgent)
            .header("Referer", "$baseUrl/")
            // 不要自己给 Accept-Encoding：让 OkHttp 用默认的 gzip 并**自动解压**（压缩能省流量就保持）。
            // 注意：服务端**概率性**截断长响应（read.php 完整 26788 B / 截断 17859 B，同一条请求、
            // 与是否压缩无关，见 00-conventions §9.5），压缩不是解药，容错在
            // `api/TopicReadApi.readTopic`：JSON 解析失败 → 重试 → HTML 降级。
            .apply {
                // 只有 .php 路径才带 Cookie（其它域路径带上会串号）
                if (path.endsWith(".php")) cookies.cookieHeader()?.let { header("Cookie", it) }
            }

    private fun urlOf(path: String, params: Map<String, String>) =
        baseUrl.newBuilder()
            .addPathSegments(path.trimStart('/'))
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()

    private fun execute(request: Request, decode: DecodeMode): String {
        val call: Call = client.newCall(request)
        try {
            call.execute().use { resp ->
                val bytes = resp.body.bytes()
                when (resp.code) {
                    503 -> throw NgaApiException.RateLimited()
                    // 410 = 搜索无结果：body 仍是 JSON，error.0 是官方文案
                    //（`2048:没有符合条件的结果`，TopicListApi.md §3.1），透出剥离错误码后的纯文案
                    410 -> throw (errorOf(410, bytes) as? NgaApiException.ApiError)
                        ?.let { NgaApiException.NoResult(it.detail?.replace(Regex("^\\d+:"), "")?.trim()) }
                        ?: NgaApiException.NoResult()
                    404 -> throw NgaApiException.NotFound(request.url.toString())
                }
                if (!resp.isSuccessful) throw errorOf(resp.code, bytes)
                return decode.decode(bytes)
            }
        } catch (e: NgaApiException) {
            throw e
        } catch (e: IOException) {
            throw NgaApiException.Network(e)
        }
    }

    /**
     * 非 2xx 的错误归一。NGA 的错误体仍是 JSON（`{"error":["1:未登录","<br/><a…>"]}`），
     * 所以这里把文案取出来给 UI；403 且文案是「未登录」时单独抛 [NgaApiException.NotLoggedIn]。
     */
    private fun errorOf(httpCode: Int, bytes: ByteArray): NgaApiException {
        val text = runCatching { NgaCharset.decodeStrictUtf8ThenGb18030(bytes) }.getOrNull()
        val env = text?.let { runCatching { Envelope.parse(it) }.getOrNull() }
        val code = env?.code?.takeIf { it > 0 }
        val detail = env?.message?.stripNgaHtml()
            ?: text?.stripNgaHtml()?.take(160)?.ifEmpty { null }
        if (httpCode == 403 && (code == 1 || detail?.contains("未登录") == true)) {
            return NgaApiException.NotLoggedIn(detail)
        }
        return NgaApiException.ApiError(httpCode, code, detail)
    }

    companion object {
        /** 必须伪装成 WP 客户端，否则 ucp 会把用户名匿名化成 `UID<uid>` 并缺字段。 */
        const val UA = "NGA_WP_JW"

        /** 默认客户端只用于单测/脚本；App 运行时务必传入 `network/` 里装配好的实例。 */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
