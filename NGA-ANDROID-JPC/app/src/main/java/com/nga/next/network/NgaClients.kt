package com.nga.next.network

import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response

/**
 * 四个场景的 OkHttp 客户端（开发计划 §5.9）：超时分档不同，其余共享。
 *
 * - 共享：`Dispatcher`（max 64、perHost 8，防止触发 `__lib=ucp` 限流）、`ConnectionPool(5, 5min)`、
 *   大写 SNI 的 `SSLSocketFactory`、IP 池 `Dns`、HTTP/1.1 协议、302 拦截、体积护栏；
 * - 分叉：
 *   | 场景 | connect | read | write | 说明 |
 *   | api | 5s | 90s | 90s | nuke/thread/read 等接口 |
 *   | upload | 5s | 120s | 120s | `/upload` 附件、头像 |
 *   | image | 5s | 60s | 60s | img/img4 静态资源（Coil） |
 *   | thirdParty | 5s | 30s | 30s | gitee 表情包等第三方 |
 */
class NgaClients(
    private val userAgent: String = "NGA_WP_JW",
    private val cookieHeader: () -> String? = { null },
    private val currentDomain: () -> String = { NgaDomain.current() },
) {
    private val dispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 8
    }

    private val connectionPool = ConnectionPool(5, 5, TimeUnit.MINUTES)

    /**
     * 公共基础配置：Dns / SNI / 协议 / 域名改写 / 体积护栏 / UA+Referer 注入。
     *
     * 图片客户端不能挂 [RedirectInterceptor]：图床会把 `.medium.jpg` 等缩略图 302 到原图
     * （实测 `img.nga.cn/...jpg.medium.jpg` → 302 → `...jpg`），必须交给 OkHttp 自动跟随；
     * 站点接口的 302 另有语义（登录失效/楼层定位/候选域切换），仍由拦截器转成异常。
     */
    private fun newBaseBuilder(
        followRedirects: Boolean,
        interceptRedirect: Boolean,
    ): OkHttpClient.Builder {
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .sslSocketFactory(SniSocketFactory(), defaultTrustManager())
            .dns(NgaDns())
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .retryOnConnectionFailure(true)
            .addInterceptor(DomainRewriteInterceptor(currentDomain))
            .addInterceptor(SizeGuardInterceptor())
        if (interceptRedirect) builder.addInterceptor(RedirectInterceptor())
        return builder.addInterceptor { chain ->
            val original = chain.request()
            val referer = if (original.url.host.equals("user-file.nga.cn", ignoreCase = true)) "https://bbs.nga.cn/" else "https://${original.url.host}/"
            val req = original.newBuilder()
                .header("User-Agent", userAgent)
                .header("Referer", referer)
            // 不设 Accept-Encoding：让 OkHttp 自己协商 gzip 并透明解压（能压缩就压缩）。
            // 服务端**概率性**截断长响应（与是否压缩无关，见 00-conventions §9.5），
            // 容错在 API 层 TopicReadApi.readTopic：JSON 解析失败 → 重试 → HTML 降级。
            if (original.url.encodedPath.endsWith(".php")) {
                cookieHeader()?.let { req.header("Cookie", it) }
            }
            chain.proceed(req.build())
        }
    }

    private val base: OkHttpClient = newBaseBuilder(
        followRedirects = false,
        interceptRedirect = true,
    ).build()

    val api: OkHttpClient = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    val upload: OkHttpClient = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    val image: OkHttpClient = newBaseBuilder(
        followRedirects = true,
        interceptRedirect = false,
    )
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    val thirdParty: OkHttpClient = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 匿名识破 / 画像分析专用：低优先级，单主机 1 并发，避免和正常浏览抢连接池。 */
    val lowPriority: OkHttpClient = base.newBuilder()
        .dispatcher(Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 1 })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    /**
     * 指定 Cookie 的 api 客户端（14.2「按账号」自动签到/任务用）。
     *
     * 新拦截器加在最后，而拦截器按加入顺序执行，所以它跑在 [base] 那个「注入当前账号 Cookie」
     * 的拦截器**之后**，能把这个请求的 Cookie 换成目标账号。连接池与 Dispatcher 仍共享。
     */
    fun apiWithCookie(header: String?): OkHttpClient = api.newBuilder()
        .addInterceptor { chain ->
            val builder = chain.request().newBuilder()
            if (header.isNullOrEmpty()) {
                builder.removeHeader("Cookie")
            } else {
                builder.header("Cookie", header)
            }
            chain.proceed(builder.build())
        }
        .build()

    private fun defaultTrustManager(): javax.net.ssl.X509TrustManager {
        val factory = javax.net.ssl.TrustManagerFactory.getInstance(
            javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()
        )
        factory.init(null as java.security.KeyStore?)
        return factory.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
    }
}

/**
 * A16 域名改写拦截器：站点主域请求（[NgaDomain.isSiteHost]）按当前选中候选动态改打，
 * 资源域（img / img4 / img8 / user-file 等）原样放行。
 *
 * 生效口径：拦截器每次请求时现读 [currentDomain]，**不重建** [com.nga.webapi.core.NgaClient]
 * 也不重建连接池；切换后新请求即走所选域名，已在途请求不受影响。
 * 不改请求签名 / 路径 / 查询参数，只替换 Host；Referer 由后续头注入拦截器按改写后的 Host 生成。
 */
internal class DomainRewriteInterceptor(
    private val currentDomain: () -> String = { NgaDomain.current() },
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (!NgaDomain.isSiteHost(host)) return chain.proceed(request)

        val target = NgaDomain.normalize(currentDomain())
        if (target.equals(host, ignoreCase = true)) return chain.proceed(request)

        val rewrittenUrl = request.url.newBuilder().host(target).build()
        return chain.proceed(request.newBuilder().url(rewrittenUrl).build())
    }
}
