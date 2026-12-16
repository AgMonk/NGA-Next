package com.nga.next.data

import com.nga.next.database.IpTraceDao
import com.nga.next.database.IpTraceEntity
import com.nga.next.viewmodel.IpLocationRecord
import com.nga.webapi.core.NgaApiException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * IP 属地轨迹仓库（B5.4 持久化改造）：持久事实源是 `ip_trace` 表，替代旧的进程内 Map。
 *
 * 数据源仍是 `UserApi.ipLocation`（`nuke.php?func=ucp` 的 HTML 形态，不受 `ucp get` 的
 * 8 次/90s 限流），但一页 20 个作者仍按**一次一个**排队——并发只是省时间，真撞限流时
 * 并发会让整页重来。
 *
 * 三态口径与旧 `IpLocationStore` / `web-vite utils/ipLoc.ts` 一致：
 * - 查到值 → 落一行轨迹，`TTL_MILLIS` 内同一 uid 直接命中，不再发请求；
 * - 确认无属地（空串 / null / 普通异常）→ **不落库**，只在会话内记 `missing`，本次运行
 *   不再重复请求；重启后随历史轨迹自然重来；
 * - 限流（503）→ 既不落库也不记 `missing`，下次翻页 / 刷新仍可重试。
 */
class IpTraceRepository(
    private val dao: IpTraceDao,
    private val provider: suspend (Long) -> String?,
) : IpLocationLookup {

    override suspend fun lookup(uid: Long): String? {
        if (uid <= 0L) return null
        val now = System.currentTimeMillis()

        // 新鲜轨迹直接命中，不发请求
        dao.findFresh(uid, now - TTL_MILLIS)?.let { return it.location }
        if (missing.contains(uid)) return null

        return gate.withLock {
            // 排队期间可能已被别的楼层查到，出闸再判一次（DB 与 missing 各复查一遍）
            dao.findFresh(uid, now - TTL_MILLIS)?.let { return@withLock it.location }
            if (missing.contains(uid)) return@withLock null

            val resolved = try {
                provider(uid)?.takeIf { it.isNotBlank() }
            } catch (e: NgaApiException.RateLimited) {
                // 503：不落库、不记 missing，交给用户翻页 / 刷新自然重试
                return@withLock null
            } catch (e: Exception) {
                null
            }

            if (resolved != null) {
                dao.insert(IpTraceEntity(uid = uid, location = resolved, fetchedAt = now))
                dao.trimTo(MAX_ROWS)
            } else {
                // 无属地：会话内不再重复请求（不落库，DB 只保留查到过属地的轨迹）
                missing.add(uid)
            }
            resolved
        }
    }

    /**
     * 读某 uid 的历史轨迹，按 `fetched_at` 倒序。
     * 对外时间戳统一用**秒**，与 [IpLocationRecord] / IP 面板既有口径一致；DAO 内是毫秒。
     */
    suspend fun records(uid: Long, limit: Int = 50): List<IpLocationRecord> =
        dao.recordsOf(uid, limit).map {
            IpLocationRecord(location = it.location, fetchedAt = it.fetchedAt / 1000L)
        }

    /** 会话内「确认无属地」的 uid 集合；不持久化，避免与 DB 形成第二条事实源。 */
    private val missing: MutableSet<Long> = Collections.newSetFromMap(ConcurrentHashMap())

    /** 串行闸：一次只发一个请求，避免 20 楼同时打 `ucp`。 */
    private val gate = Mutex()

    companion object {
        /** 同一 uid 3 小时内不重复请求（A23 口径）。 */
        const val TTL_MILLIS: Long = 3 * 60 * 60 * 1000L

        /** 轨迹表容量上限：超出后裁剪最旧的行。 */
        const val MAX_ROWS: Int = 500
    }
}
