package com.nga.next.data.remote

/**
 * 15.3 WebView 壳资源（官方 `js_bbscode_core.js` / `js_commonui.js`）的
 * 「远端优先 + 本地缓存 + 内置兜底」解析层。
 *
 * 降级顺序（任何一环失败都不抛到 UI）：
 *  1. 未过期缓存命中 → [WebAssetSource.CACHE]；
 *  2. 远端 GET（带缓存 ETag 协商）→ [WebAssetSource.REMOTE]，写缓存；
 *  3. 304 / 远端失败 → 过期快照兜底 → [WebAssetSource.CACHE]；
 *  4. 无缓存 → 内置 assets → [WebAssetSource.BUILTIN]；
 *  5. 都没有 → [WebAssetSource.MISSING]（空内容，调用方不得白屏）。
 *
 * 注意：Android 当前**不打包**官方 core/ui 脚本，这两条失败时回落到 [WebAssetSource.MISSING]；
 * WebView 壳自带的内置 css/js 由池直接加载，与本仓库互不影响。
 */
class WebAssetRepository(
    private val fetcher: RemoteAssetFetcher,
    private val cache: RemoteJsonCache,
    private val bundled: BundledAssetReader,
    private val specs: List<WebAssetSpec> = WebAssetSpecs.ALL,
) {

    /** 解析指定逻辑资产；未知键直接返回 MISSING。 */
    suspend fun resolve(key: String): WebAssetSnapshot {
        val spec = specs.firstOrNull { it.key == key }
            ?: return WebAssetSnapshot("", WebAssetSource.MISSING, null)

        cache.hit(cacheKey(spec))?.let { entry ->
            return WebAssetSnapshot(entry.serialized, WebAssetSource.CACHE, spec.remoteUrl)
        }

        if (spec.remoteUrl != null) {
            val stale = cache.readExpired(cacheKey(spec))
            when (val outcome = fetcher.fetch(spec.remoteUrl, stale?.etag)) {
                is FetchOutcome.Ok -> {
                    cache.put(cacheKey(spec), outcome.body, outcome.etag, outcome.lastModified)
                    return WebAssetSnapshot(outcome.body, WebAssetSource.REMOTE, spec.remoteUrl)
                }
                FetchOutcome.NotModified -> {
                    stale?.let { return WebAssetSnapshot(it.serialized, WebAssetSource.CACHE, spec.remoteUrl) }
                }
                is FetchOutcome.Failed -> Unit
            }
        }

        // 远端失败 / 无远端地址：过期快照兜底
        cache.readExpired(cacheKey(spec))?.let { entry ->
            return WebAssetSnapshot(entry.serialized, WebAssetSource.CACHE, spec.remoteUrl)
        }

        // 再无缓存：内置 assets 兜底
        spec.bundledAsset?.let { path ->
            bundled.read(path)?.let { content ->
                return WebAssetSnapshot(content, WebAssetSource.BUILTIN, spec.remoteUrl)
            }
        }

        return WebAssetSnapshot("", WebAssetSource.MISSING, spec.remoteUrl)
    }

    private fun cacheKey(spec: WebAssetSpec) = "web_asset_${spec.key}"
}

/** 一条逻辑资产：远端地址（null = 不接远端）+ 内置 assets 路径（null = 未打包）。 */
data class WebAssetSpec(
    val key: String,
    val remoteUrl: String?,
    val bundledAsset: String?,
)

/** 已核实出处的壳资产登记表；未核实的自研壳页路径**不登记**，避免猜 URL 上线。 */
object WebAssetSpecs {

    /** 官方 BBCode 核心脚本（ResourceApi.md §2）；APK 未打包，失败回 MISSING。 */
    val BBSCODE_CORE = WebAssetSpec(
        key = "bbsCodeCore.js",
        remoteUrl = RemoteAssetConfig.BBSCODE_CORE_URL,
        bundledAsset = null,
    )

    /** 官方 UI 资源脚本（ResourceApi.md §3）；APK 未打包，失败回 MISSING。 */
    val COMMON_UI = WebAssetSpec(
        key = "commonUi.js",
        remoteUrl = RemoteAssetConfig.COMMON_UI_URL,
        bundledAsset = null,
    )

    val ALL: List<WebAssetSpec> = listOf(BBSCODE_CORE, COMMON_UI)
}

/** 资源来源：用于排障与目视核对，不参与渲染决策。 */
enum class WebAssetSource { REMOTE, CACHE, BUILTIN, MISSING }

/**
 * 解析结果快照。
 *
 * @property content 资源正文（MISSING 时为空串）
 * @property source 来源档位
 * @property remoteUrl 实际远端地址；未接远端为 null
 */
data class WebAssetSnapshot(
    val content: String,
    val source: WebAssetSource,
    val remoteUrl: String?,
)
