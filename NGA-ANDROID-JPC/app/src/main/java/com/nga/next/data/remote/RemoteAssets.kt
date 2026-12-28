package com.nga.next.data.remote

import android.content.Context
import com.nga.next.network.NgaClients
import java.io.File

/**
 * 内置 assets 读取门面。
 *
 * 历史上这里还装配过官方 bbcode/commonui 壳脚本的「远端优先 + 缓存 + 内置兜底」解析；
 * 按需求 12：不再拉官方 bbcode 脚本，壳脚本只走内置 assets（未打包回 MISSING），
 * 不发任何远端请求。第三方表情仓库按需求 1 恢复装配：只读 GET、不带登录态 Cookie，
 * 缓存优先（TTL 12h），失败回退过期快照 / 空表，不抛异常。
 *
 * 装配口径同 `AppIpLocations`：不往 `NgaApp` 容器加字段，首次使用前由宿主装一次；
 * 仓库实例 + 文件缓存 + 内置 assets 读取器在门面内持有，跨主题 / 跨页复用。
 */
object RemoteAssets {

    @Volatile
    private var emoteRepo: ThirdPartyEmoteRepository? = null

    @Volatile
    private var combineRepo: CombineDataRepository? = null

    @Volatile
    private var bundledReader: BundledAssetReader? = null

    /**
     * 装配第三方表情仓库、合并数据仓库与内置 assets 读取器；重复调用不覆盖。
     *
     * @param context 应用 Context；缓存落在 `cacheDir/remote_assets/`
     */
    fun install(context: Context) {
        if (bundledReader == null) {
            bundledReader = ContextBundledAssetReader(context)
        }
        val clients = NgaClients(cookieHeader = { null })
        val store = FileRemoteCacheStore(File(context.cacheDir, "remote_assets"))
        if (emoteRepo == null) {
            emoteRepo = ThirdPartyEmoteRepository(
                fetcher = OkHttpRemoteAssetFetcher(clients.thirdParty),
                cache = RemoteJsonCache(store, RemoteAssetConfig.EMOTE_INDEX_TTL_MILLIS),
            )
        }
        if (combineRepo == null) {
            combineRepo = CombineDataRepository(
                fetcher = OkHttpRemoteAssetFetcher(clients.thirdParty),
                cache = RemoteJsonCache(store, RemoteAssetConfig.COMBINE_DATA_TTL_MILLIS),
            )
        }
    }

    /**
     * 第三方表情分类列表（15.7）。
     *
     * 缓存优先、TTL 12h；远端 / 解析失败由仓库回退过期快照或空表，不抛异常、不弹错误。
     * 未装配（install 未被宿主调用）时返回空表，页面只剩官方分组。
     */
    suspend fun thirdPartyEmoteCategories(): List<ThirdPartyEmoteCategory> =
        emoteRepo?.load().orEmpty()

    /**
     * 合并数据脚本解析结果（15.8，`ResourceApi.md` §6）。
     *
     * 缓存优先、TTL 6h；远端 / 解析失败由仓库回退过期快照或 null，不抛异常。
     * 未装配（install 未被宿主调用）时返回 null。
     *
     * @param force 跳过缓存直拉；失败仍回退过期快照 / null
     */
    suspend fun combineData(force: Boolean = false): CombineData? =
        combineRepo?.load(force)

    /**
     * 壳脚本解析结果：只走内置 assets；未打包的官方 core/ui 脚本回 [WebAssetSource.MISSING]，
     * 不发远端 GET、不读过期快照。APK 未打包的官方 core/ui 失败回 MISSING。
     */
    suspend fun webAsset(key: String): WebAssetSnapshot {
        val reader = bundledReader
        val spec = WebAssetSpecs.ALL.firstOrNull { it.key == key }
            ?: return WebAssetSnapshot("", WebAssetSource.MISSING, null)
        val bundled = spec.bundledAsset?.let { reader?.read(it) }
        return if (bundled != null) {
            WebAssetSnapshot(bundled, WebAssetSource.BUILTIN, spec.remoteUrl)
        } else {
            WebAssetSnapshot("", WebAssetSource.MISSING, spec.remoteUrl)
        }
    }

    /** 内置 assets 直读（WebView 池装壳页用，不走远端）；读不到返回 null。 */
    fun bundledAsset(path: String): String? = bundledReader?.read(path)
}
