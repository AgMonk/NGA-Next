package com.nga.next.data.remote

/**
 * 合并数据脚本仓库（15.8，`ResourceApi.md` §6）。
 *
 * 链路（对齐 `ThirdPartyEmoteRepository` 的缓存优先 / 失败静默口径）：
 *  1. 未过期缓存命中 → 直接解析缓存脚本；
 *  2. 远端 GET 成功且解析通过 → 回写缓存，返回解析结果；
 *  3. 远端 / 解析失败 → 过期快照兜底；冷启动无缓存 → null，不抛异常。
 *
 * 脚本正文原样落在缓存条目 `serialized`；解析在读取侧重做，缓存键 [KEY]。
 */
class CombineDataRepository(
    private val fetcher: RemoteAssetFetcher,
    private val cache: RemoteJsonCache,
    private val url: String = RemoteAssetConfig.COMBINE_DATA_URL,
) {

    /**
     * 拉取合并数据（缓存优先，失败静默回退）。
     *
     * @param force 跳过缓存直拉；拉取失败仍回退过期快照 / null，不抛异常
     */
    suspend fun load(force: Boolean = false): CombineData? {
        if (!force) {
            cache.hit(KEY)?.let { entry ->
                return CombineData.parse(entry.serialized)
            }
        }
        fetchRemote()?.let { return it }
        // 远端 / 解析失败：过期快照兜底；冷启动无缓存 → null
        return cache.readExpired(KEY)?.let { CombineData.parse(it.serialized) }
    }

    /** 远端拉取 + 解析；失败返回 null（由调用方兜底）。 */
    private suspend fun fetchRemote(): CombineData? {
        val outcome = fetcher.fetch(url, ifNoneMatch = null)
        val body = (outcome as? FetchOutcome.Ok)?.body ?: return null
        val data = CombineData.parse(body) ?: return null
        cache.put(KEY, body)
        return data
    }

    companion object {
        /** 缓存键：合并脚本正文（`ResourceApi.md` §6）。 */
        const val KEY = "combine_data"
    }
}
