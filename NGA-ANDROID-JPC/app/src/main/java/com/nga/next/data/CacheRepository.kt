package com.nga.next.data

import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import kotlinx.coroutines.flow.Flow

/**
 * 缓存仓库：统一 TTL / force 语义（开发计划 §5.8、D20）。
 * 页面不允许自己 delete key，只能通过 `force = true` 表达「忽略缓存重取」。
 */
class CacheRepository(private val dao: CacheEntryDao) {

    /** 命中的缓存行：[payload] 为序列化内容，[createdAt] 即库里 `created_at`（缓存命中时的「数据版本」）。 */
    data class Hit(val payload: String, val createdAt: Long)

    /** 命中的缓存；过期即视为未命中（D14：不做离线可读）。 */
    suspend fun get(key: String, scope: String, uid: Long = 0L): String? =
        getEntry(key, scope, uid)?.payload

    /** 命中的缓存行（带写入时间）；过期即视为未命中并顺手删。 */
    suspend fun getEntry(
        key: String,
        scope: String,
        uid: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ): Hit? {
        val row = dao.find(key, uid) ?: return null
        if (row.expiresAt <= now) {
            dao.invalidate(key, uid)
            return null
        }
        return Hit(row.payload, row.createdAt)
    }

    /**
     * 写入缓存。`ttlMillis` 由调用方按 D19 三类口径传：
     * 相对时长 / 自然日（次日 00:00）/ 手动（极大值）。
     */
    suspend fun put(
        key: String,
        scope: String,
        payload: String,
        ttlMillis: Long,
        uid: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ) {
        dao.put(
            CacheEntry(
                key = key,
                scope = scope,
                uid = uid,
                payload = payload,
                createdAt = now,
                expiresAt = now + ttlMillis,
            )
        )
    }

    suspend fun invalidate(key: String, uid: Long = 0L) = dao.invalidate(key, uid)

    /** 过期清理；由 WorkManager 每日跑一次，也可在启动时顺手调。 */
    suspend fun purgeExpired(now: Long = System.currentTimeMillis()): Int = dao.purgeExpired(now)

    /** 设置页「清空缓存」：只删缓存表，不动 ip_trace / reveal_result 等用户数据。 */
    suspend fun clearAll() = dao.clearAll()

    suspend fun usedBytes(): Long = dao.payloadBytes()

    suspend fun count(): Int = dao.count()

    fun observeCount(): Flow<Int> = dao.observeCount()

    /** 某 scope 的缓存条数（设置页缓存清单按分区统计）。 */
    suspend fun countByScope(scope: String): Int = dao.countByScope(scope)

    /** 某 scope 的缓存 payload 总字节数。 */
    suspend fun bytesByScope(scope: String): Long = dao.payloadBytesByScope(scope)

    /** 只清指定 scope；其它分区（如通用缓存）保留。 */
    suspend fun clearScope(scope: String) = dao.clearScope(scope)

    /** 清空指定 scope 以外的全部缓存（设置页逐项清「通用缓存」，保留用户信息分区）。 */
    suspend fun clearExceptScope(scope: String) = dao.clearExceptScope(scope)
}

/** D19：自然日口径（本地时区次日 00:00 过期），用于任务信息、签到状态。 */
fun nextLocalMidnight(now: Long = System.currentTimeMillis()): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = now
    cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis - now
}
