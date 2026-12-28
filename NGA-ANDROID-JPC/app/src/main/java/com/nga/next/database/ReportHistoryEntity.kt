package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 举报历史本地表（A10 / B1.7，对齐旧 App `ReportHistory`）：记录用户提交过的每一条举报。
 *
 * **服务端未提供举报历史查询接口**：官方 JS `log_post` 仅有 `report` / `get_report_predef` /
 * `recommend` 三个动作（见 `NGA-WEB-API/documents/TopicReadApi.md` §8 / §14），本端也没有
 * 对应的只读 API。因此本表**仅本机留存**：卸载 / 清库 / 换账号后历史即丢失，页面文案必须
 * 写明这一点，不能让用户以为服务端会保留工单记录。
 *
 * 与旧 App 的口径差别：旧 App 用 `ZonedDateTime`，本端项目无 TypeConverter，时间统一存 epoch
 * 毫秒 Long（[timestamp]）。重复举报**不去重**：与 `ReportDialog` KDoc 一致——重复举报会再开
 * 一单，每条都单独落一行。
 *
 * 表注册与版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体、DAO 与建表 SQL 常量。
 */
@Entity(
    tableName = "report_history",
    indices = [Index(value = ["timestamp"])],
)
data class ReportHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** 举报时间戳（`System.currentTimeMillis()`，epoch 毫秒）。 */
    val timestamp: Long,
    /** 被举报用户名（匿名 / 无昵称时由仓库层兜底「未知用户」）。 */
    val username: String,
    /** 被举报用户 uid；匿名 / 无 uid 时为 null。 */
    @ColumnInfo(name = "user_id") val userId: Long? = null,
    /** 被举报主题 ID。 */
    @ColumnInfo(name = "topic_id") val topicId: Long,
    /** 被举报楼层 ID；主楼（pid <= 0）为 null。 */
    @ColumnInfo(name = "reply_id") val replyId: Long? = null,
    /** 被举报主题标题快照。 */
    val title: String,
    /** 被举报楼层正文快照（BBCode 原文，仓库层只去首尾空白，渲染 / 截断交 UI）。 */
    val content: String,
    /** 举报理由（选中理由 + 补充说明拼成的整段文本）。 */
    val reason: String,
)

@Dao
interface ReportHistoryDao {

    /** 按举报时间倒序观察全量记录。 */
    @Query("SELECT * FROM report_history ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ReportHistoryEntity>>

    /** 全量记录，按举报时间倒序。 */
    @Query("SELECT * FROM report_history ORDER BY timestamp DESC")
    suspend fun list(): List<ReportHistoryEntity>

    @Insert
    suspend fun insert(entity: ReportHistoryEntity)

    @Query("DELETE FROM report_history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM report_history")
    suspend fun clear()

    /**
     * 关键字过滤（用户名 / 标题 / 正文 / 理由任一命中）；LIKE 串由仓库层拼好，
     * Room 静态 SQL 避免编译风险。返回仍按时间倒序。
     */
    @Query(
        "SELECT * FROM report_history " +
            "WHERE username LIKE :keyword OR title LIKE :keyword " +
            "OR content LIKE :keyword OR reason LIKE :keyword " +
            "ORDER BY timestamp DESC",
    )
    suspend fun search(keyword: String): List<ReportHistoryEntity>
}

/**
 * 与 Room 将生成 schema **严格一致**的建表 / 索引 SQL，供 Organizer 写 `MIGRATION_7_8`。
 *
 * 可空性对齐 Kotlin 类型：`user_id` / `reply_id` 可空（无 `NOT NULL`），其余列 `NOT NULL`；
 * 主键 `id` 为 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`。索引名走 Room 默认规则
 * `index_<table>_<column>`，与既有 `index_ip_trace_fetched_at` 等同构。
 *
 * ⚠️ 若后续给实体加列 / 加索引，必须同步改这里，否则手写迁移与 Room 重建 schema 不一致。
 */
val REPORT_HISTORY_CREATE_SQL: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS `report_history` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `timestamp` INTEGER NOT NULL,
        `username` TEXT NOT NULL,
        `user_id` INTEGER,
        `topic_id` INTEGER NOT NULL,
        `reply_id` INTEGER,
        `title` TEXT NOT NULL,
        `content` TEXT NOT NULL,
        `reason` TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS `index_report_history_timestamp` ON `report_history` (`timestamp`)",
)
