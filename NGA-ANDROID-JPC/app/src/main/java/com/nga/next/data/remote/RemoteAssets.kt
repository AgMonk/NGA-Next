package com.nga.next.data.remote

import android.content.Context
import com.nga.next.mmkv.RemoteAssetsPrefs
import com.nga.next.network.NgaClients
import java.io.File

/**
 * 远端静态资源门面（15.3 / 15.7）。
 *
 * 装配口径同 `AppIpLocations`：不往 `NgaApp` 容器加字段，首次使用前由宿主装一次；
 * 仓库实例 + 文件缓存在门面内持有，跨主题 / 跨页复用。
 *
 * 只发只读 GET：清单 / 图片 / css / js；不带登录态 Cookie，不调任何写接口。
 */
object RemoteAssets {

    @Volatile
    private var emoteRepo: ThirdPartyEmoteRepository? = null

    @Volatile
    private var webRepo: WebAssetRepository? = null

    @Volatile
    private var bundledReader: BundledAssetReader? = null

    /**
     * 装配客户端、文件缓存目录与两个仓库；重复调用不覆盖。
     *
     * @param context 应用 Context；缓存落在 `cacheDir/remote_assets/`
     */
    fun install(context: Context) {
        if (emoteRepo != null) return
        val clients = NgaClients(cookieHeader = { null })
        val store = FileRemoteCacheStore(File(context.cacheDir, "remote_assets"))
        bundledReader = ContextBundledAssetReader(context)

        emoteRepo = ThirdPartyEmoteRepository(
            fetcher = OkHttpRemoteAssetFetcher(clients.thirdParty),
            cache = RemoteJsonCache(store, RemoteAssetConfig.EMOTE_INDEX_TTL_MILLIS),
        )
        webRepo = WebAssetRepository(
            fetcher = OkHttpRemoteAssetFetcher(clients.image),
            cache = RemoteJsonCache(store, RemoteAssetConfig.WEB_ASSET_TTL_MILLIS),
            bundled = bundledReader!!,
        )
    }

    /**
     * 第三方表情分类列表（15.7）。
     *
     * 总开关 / 表情开关关闭 → 空表；拉取 / 解析失败由仓库回退过期快照或空表，不抛异常。
     */
    suspend fun thirdPartyEmoteCategories(): List<ThirdPartyEmoteCategory> {
        if (!RemoteAssetsPrefs.remoteAssetsEnabled || !RemoteAssetsPrefs.thirdPartyEmoteEnabled) {
            return emptyList()
        }
        return emoteRepo?.load().orEmpty()
    }

    /**
     * 15.3 壳脚本解析结果（远端优先 → 缓存 → 内置 → MISSING）。
     *
     * 总开关关闭时不发远端请求，按内置资产直读；APK 未打包的官方 core/ui 失败回 MISSING。
     */
    suspend fun webAsset(key: String): WebAssetSnapshot {
        val reader = bundledReader
        if (!RemoteAssetsPrefs.remoteAssetsEnabled) {
            val spec = WebAssetSpecs.ALL.firstOrNull { it.key == key }
                ?: return WebAssetSnapshot("", WebAssetSource.MISSING, null)
            val bundled = spec.bundledAsset?.let { reader?.read(it) }
            return if (bundled != null) {
                WebAssetSnapshot(bundled, WebAssetSource.BUILTIN, spec.remoteUrl)
            } else {
                WebAssetSnapshot("", WebAssetSource.MISSING, spec.remoteUrl)
            }
        }
        return webRepo?.resolve(key) ?: WebAssetSnapshot("", WebAssetSource.MISSING, null)
    }

    /** 内置 assets 直读（WebView 池装壳页用，不走远端）；读不到返回 null。 */
    fun bundledAsset(path: String): String? = bundledReader?.read(path)
}
