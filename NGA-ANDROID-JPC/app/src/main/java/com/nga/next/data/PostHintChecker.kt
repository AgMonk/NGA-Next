package com.nga.next.data

import com.nga.webapi.api.PostApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 发帖提示检查器（12.7）：发布前拉取 `get_post_hint` 规则表并匹配标题 / 正文。
 *
 * 口径：
 * - 拉取 / 解析失败**静默返回 null**，不阻塞发帖（提示是可选增强，对齐 web-vite / 旧 App 无此链路时的放行行为）；
 * - 按 fid 缓存已解析的规则表：未过期直接用缓存，过期（服务端时间戳 ≤ 当前秒）重拉；
 * - 核心逻辑拆 [checkWith]，测试可注入 fake fetcher，不走真实网络。
 */
object PostHintChecker {

    private data class CacheEntry(val expiresAt: Long, val hint: PostHint?)

    private val cache = mutableMapOf<Long, CacheEntry>()

    /** 对外入口：走真实 [PostApi]。 */
    suspend fun check(
        api: PostApi,
        fid: Long,
        subject: String,
        content: String,
        nowMs: Long = System.currentTimeMillis(),
    ): PostHintMatch? = checkWith(fid, { api.getPostHint(fid) }, subject, content, nowMs)

    /**
     * 可注入 fetcher 的内部入口；[fetch] 返回 `get_post_hint` 原始缓存文本。
     * 缓存只在解析成功（含规则表为空但未过期）时落库；请求失败不缓存，下次重新拉。
     */
    internal suspend fun checkWith(
        fid: Long,
        fetch: suspend () -> String,
        subject: String,
        content: String,
        nowMs: Long,
    ): PostHintMatch? = withContext(Dispatchers.IO) {
        val cached = cache[fid]
        if (cached != null && cached.expiresAt > nowMs / 1000) {
            return@withContext matchPostHint(cached.hint, subject, content)
        }
        val raw = runCatching { fetch() }.getOrNull() ?: return@withContext null
        val hint = parsePostHint(raw, nowMs)
        cache[fid] = CacheEntry(hint?.expiresAt ?: 0L, hint)
        matchPostHint(hint, subject, content)
    }

    /** 清缓存（测试 / 退出登录用）。 */
    fun clearCache() {
        cache.clear()
    }
}
