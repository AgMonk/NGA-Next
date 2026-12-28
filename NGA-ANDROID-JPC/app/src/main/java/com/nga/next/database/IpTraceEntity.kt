package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * IP 属地轨迹表（B5.4 持久化改造）：同一作者每次查到属地落一行，供用户中心 IP 面板回看历史。
 *
 * 与 `topic_history` 不同，本表是**追加轨迹**而不是按 uid 覆盖：同一 uid 多次查询各占一行，
 * 所以主键是 `uid + fetched_at` 复合键；`fetched_at` 为本地时钟**毫秒**时间戳。
 *
 * 表注册与版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体与 DAO。
 */
@Entity(
    tableName = "ip_trace",
    primaryKeys = ["uid", "fetched_at"],
    indices = [Index("fetched_at")],
)
data class IpTraceEntity(
    val uid: Long,
    val location: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

@Dao
interface IpTraceDao {

    /** 取该 uid `fetched_at >= sinceMillis` 的最新一条；无新鲜轨迹返回 null。 */
    @Query("SELECT * FROM ip_trace WHERE uid = :uid AND fetched_at >= :sinceMillis ORDER BY fetched_at DESC LIMIT 1")
    suspend fun findFresh(uid: Long, sinceMillis: Long): IpTraceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: IpTraceEntity)

    /** 按 `fetched_at` 倒序取某 uid 的历史记录。 */
    @Query("SELECT * FROM ip_trace WHERE uid = :uid ORDER BY fetched_at DESC LIMIT :limit")
    suspend fun recordsOf(uid: Long, limit: Int): List<IpTraceEntity>

    /** 全表倒序；面板没有指定 uid 时的兜底。 */
    @Query("SELECT * FROM ip_trace ORDER BY fetched_at DESC LIMIT :limit")
    suspend fun records(limit: Int): List<IpTraceEntity>

    @Query("SELECT COUNT(*) FROM ip_trace")
    suspend fun count(): Int

    /** 轨迹文案占用字节数（容量监控用）。 */
    @Query("SELECT COALESCE(SUM(LENGTH(location)), 0) FROM ip_trace")
    suspend fun bytes(): Long

    /** 容量裁剪：只保留最新 [maxRows] 条，其余按时间倒序之外的全部删除。 */
    @Query("DELETE FROM ip_trace WHERE rowid NOT IN (SELECT rowid FROM ip_trace ORDER BY fetched_at DESC LIMIT :maxRows)")
    suspend fun trimTo(maxRows: Int)

    /** 删除早于 [before]（毫秒）的轨迹；返回删除行数。 */
    @Query("DELETE FROM ip_trace WHERE fetched_at < :before")
    suspend fun purgeBefore(before: Long): Int

    @Query("DELETE FROM ip_trace")
    suspend fun clear()
}
