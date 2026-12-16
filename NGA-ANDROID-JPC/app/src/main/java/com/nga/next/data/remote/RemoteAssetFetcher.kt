package com.nga.next.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 远端静态资源拉取结果。失败分支不抛到 UI，由仓库统一降级。
 */
sealed interface FetchOutcome {

    /** 2xx：正文 + 协商缓存头（ETag / Last-Modified 原始串，可缺省）。 */
    data class Ok(
        val body: String,
        val etag: String?,
        val lastModified: String?,
    ) : FetchOutcome

    /** 304：远端未变，调用方继续用本地缓存。 */
    object NotModified : FetchOutcome

    /** 网络 / 超时 / 非 2xx：原因仅记录，不外抛。 */
    data class Failed(val cause: Throwable?) : FetchOutcome
}

/**
 * 拉取器抽象：生产用既有 OkHttp 客户端（静态资源 GET，不带登录态）；
 * 纯 JVM 单测注入 fake，不碰 Android / 网络。
 */
fun interface RemoteAssetFetcher {
    suspend fun fetch(url: String, ifNoneMatch: String?): FetchOutcome
}

/**
 * OkHttp 实现：复用仓库已有的 `NgaClients` 客户端，不新增依赖。
 *
 * 只发 GET 静态资源；非 2xx / 异常一律收敛成 [FetchOutcome.Failed]，
 * 304 单独成 [FetchOutcome.NotModified]。
 */
class OkHttpRemoteAssetFetcher(
    private val client: OkHttpClient,
) : RemoteAssetFetcher {

    override suspend fun fetch(url: String, ifNoneMatch: String?): FetchOutcome =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder().url(url).get()
                if (!ifNoneMatch.isNullOrBlank()) {
                    builder.header("If-None-Match", ifNoneMatch)
                }
                client.newCall(builder.build()).execute().use { response ->
                    when {
                        response.code == 304 -> FetchOutcome.NotModified
                        response.isSuccessful -> FetchOutcome.Ok(
                            body = response.body?.string().orEmpty(),
                            etag = response.header("ETag") ?: response.header("etag"),
                            lastModified = response.header("Last-Modified")
                                ?: response.header("last-modified"),
                        )
                        else -> FetchOutcome.Failed(
                            IllegalStateException("HTTP ${response.code}"),
                        )
                    }
                }
            }.getOrElse { FetchOutcome.Failed(it) }
        }
}

/**
 * 内置 assets 读取抽象：生产接 `Context.assets`，单测注入 Map。
 * 读不到返回 null，由仓库走「无内置兜底」分支。
 */
fun interface BundledAssetReader {
    fun read(path: String): String?
}

/** 内存 Map 读取器（单测用）。 */
class MapBundledAssetReader(private val assets: Map<String, String>) : BundledAssetReader {
    override fun read(path: String): String? = assets[path]
}

/** 应用 assets 读取器：路径相对 `src/main/assets/`。 */
class ContextBundledAssetReader(
    private val context: Context,
) : BundledAssetReader {
    override fun read(path: String): String? = runCatching {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()
}
