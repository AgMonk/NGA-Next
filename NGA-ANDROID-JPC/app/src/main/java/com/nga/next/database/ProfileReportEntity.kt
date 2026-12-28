package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 画像分析任务状态枚举（A21 / E5，口径照抄 web-vite `stores/profileAnalysis.ts`）。
 *
 * 落库为 String，避免 Room TypeConverter；列内取值只允许这五个。
 */
object ProfileReportStatus {
    const val IDLE = "idle"
    const val RUNNING = "running"
    const val PAUSED = "paused"
    const val DONE = "done"
    const val ERROR = "error"

    val all: List<String> = listOf(IDLE, RUNNING, PAUSED, DONE, ERROR)
}

/**
 * 画像分析阶段枚举：主题 → 回复 → 完成。
 * 落库为 String；`phase = done` 仅用于报告已跑完的终态展示。
 */
object ProfileReportPhase {
    const val TOPICS = "topics"
    const val REPLIES = "replies"
    const val DONE = "done"

    val all: List<String> = listOf(TOPICS, REPLIES, DONE)
}

/**
 * 画像分析报告本地表（A21 / E5 / D16，开发计划 §20.2）。
 *
 * 一份报告对应一条 `profile_report` 行：
 * - `records_json`：去重后的全部 [com.nga.next.data.ActivityRecord]，供中断后续跑与导出；
 * - `stats_json`：聚合结果快照（buckets / groups / 时间跨度），单份控制在 200KB 以内；
 * - 未跑完的任务按 `phase` + `cursor_page`（+ `topics_page` / `replies_page`）续跑当前页；
 * - 保留上限 20 份，超出按 `created_at` 淘汰最早的**非收藏**报告（收藏永不自动淘汰）。
 *
 * 表注册与版本迁移由 [NgaDatabase] 统一接线；本文件只交付实体、DAO 与建表 SQL 常量。
 */
@Entity(
    tableName = "profile_report",
    indices = [Index(value = ["uid"])],
)
data class ProfileReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** 目标用户 uid。 */
    val uid: Long,
    /** 展示名（取不到时回退 uid）。 */
    val uname: String = "",
    /** 时间窗起点（unix 秒，含）。 */
    @ColumnInfo(name = "range_start") val rangeStart: Long,
    /** 时间窗终点（unix 秒，含）。 */
    @ColumnInfo(name = "range_end") val rangeEnd: Long,
    /** [ProfileReportStatus] 之一。 */
    val status: String = ProfileReportStatus.IDLE,
    /** [ProfileReportPhase] 之一。 */
    val phase: String = ProfileReportPhase.TOPICS,
    /** 当前阶段正在请求的页码（续跑游标）。 */
    @ColumnInfo(name = "cursor_page") val cursorPage: Int = 1,
    /** 主题阶段已跑到的页码（续跑时与 cursorPage 对齐）。 */
    @ColumnInfo(name = "topics_page") val topicsPage: Int = 1,
    /** 回复阶段已跑到的页码。 */
    @ColumnInfo(name = "replies_page") val repliesPage: Int = 1,
    /** 主题检索返回的总条数（`__ROWS`）；回复检索无总数，为 null。 */
    @ColumnInfo(name = "topics_total") val topicsTotal: Int? = null,
    /** 已收录主题数（冗余计数，供列表/进度直读）。 */
    @ColumnInfo(name = "topic_count") val topicCount: Int = 0,
    /** 已收录回复数。 */
    @ColumnInfo(name = "reply_count") val replyCount: Int = 0,
    /** 去重后的 ActivityRecord JSON。 */
    @ColumnInfo(name = "records_json") val recordsJson: String = "[]",
    /** 聚合结果快照 JSON（体积 < 200KB）。 */
    @ColumnInfo(name = "stats_json") val statsJson: String = "",
    /** 是否触达安全页数上限（结果可能不完整）。 */
    val truncated: Boolean = false,
    /** 收藏：收藏报告不参与自动淘汰。 */
    val favorite: Boolean = false,
    /** 可读错误文案；null = 无错误。 */
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    /** 报告创建时间（epoch 毫秒）。 */
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** 最近一次进度落库时间（epoch 毫秒）。 */
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface ProfileReportDao {

    /** 新增或按主键覆盖更新；返回行 id（新插入为自增 id，覆盖为原主键）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProfileReportEntity): Long

    @Query("SELECT * FROM profile_report WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): ProfileReportEntity?

    /** 全量报告，按最近更新时间倒序，供页面观察历史列表。 */
    @Query("SELECT * FROM profile_report ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ProfileReportEntity>>

    /** 全量报告，按最近更新时间倒序。 */
    @Query("SELECT * FROM profile_report ORDER BY updated_at DESC")
    suspend fun listAll(): List<ProfileReportEntity>

    /** 按 uid 过滤，按最近更新时间倒序。 */
    @Query("SELECT * FROM profile_report WHERE uid = :uid ORDER BY updated_at DESC")
    suspend fun listByUid(uid: Long): List<ProfileReportEntity>

    /** 取最近一份未跑完的任务（running / paused / error），供进页续跑。 */
    @Query(
        "SELECT * FROM profile_report " +
            "WHERE status IN ('running', 'paused', 'error') " +
            "ORDER BY created_at DESC LIMIT 1",
    )
    suspend fun latestIncomplete(): ProfileReportEntity?

    @Query("DELETE FROM profile_report WHERE id = :id")
    suspend fun delete(id: Long)

    /** 更新状态 / 阶段 / 错误文案（进度计数另走 [updateProgress]）。 */
    @Query(
        "UPDATE profile_report SET status = :status, phase = :phase, " +
            "error_message = :errorMessage, updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        phase: String,
        errorMessage: String?,
        updatedAt: Long,
    )

    /** 落库一页进度：游标 / 分页 / 计数 / records / truncated / 时间戳。 */
    @Query(
        "UPDATE profile_report SET " +
            "phase = :phase, cursor_page = :cursorPage, topics_page = :topicsPage, " +
            "replies_page = :repliesPage, topics_total = :topicsTotal, " +
            "topic_count = :topicCount, reply_count = :replyCount, " +
            "records_json = :recordsJson, truncated = :truncated, updated_at = :updatedAt " +
            "WHERE id = :id",
    )
    suspend fun updateProgress(
        id: Long,
        phase: String,
        cursorPage: Int,
        topicsPage: Int,
        repliesPage: Int,
        topicsTotal: Int?,
        topicCount: Int,
        replyCount: Int,
        recordsJson: String,
        truncated: Boolean,
        updatedAt: Long,
    )

    @Query("UPDATE profile_report SET favorite = :favorite, updated_at = :updatedAt WHERE id = :id")
    suspend fun toggleFavorite(id: Long, favorite: Boolean, updatedAt: Long)

    /**
     * 淘汰超量的**非收藏**报告：非收藏只保留最新 [keep] 份，其余按 `created_at` 从旧到新删除；
     * 收藏报告不受影响。返回被删除的行数。
     */
    @Query(
        "DELETE FROM profile_report WHERE favorite = 0 AND id NOT IN (" +
            "SELECT id FROM profile_report WHERE favorite = 0 ORDER BY created_at DESC LIMIT :keep" +
            ")",
    )
    suspend fun pruneNonFavorite(keep: Int): Int

    @Query("SELECT COUNT(*) FROM profile_report")
    suspend fun count(): Int

    /** 文案占用（字符数口径；与 `ip_trace.bytes()` 同口径，供 A24 分析数据管理统计）。 */
    @Query(
        "SELECT COALESCE(SUM(LENGTH(uname) + LENGTH(records_json) + LENGTH(stats_json) + " +
            "COALESCE(LENGTH(error_message), 0)), 0) FROM profile_report",
    )
    suspend fun bytes(): Long

    /** 清空全部画像报告（A24 设置页「清空分析数据」）。 */
    @Query("DELETE FROM profile_report")
    suspend fun clear()
}

/**
 * 与 Room 将生成 schema **严格一致**的建表 / 索引 SQL，供 Organizer 写版本迁移。
 *
 * 可空性对齐 Kotlin 类型：`topics_total` / `error_message` 可空（无 `NOT NULL`），其余列 `NOT NULL`；
 * 主键 `id` 为 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`。索引名走 Room 默认规则
 * `index_<table>_<column>`，与既有 `index_ip_trace_fetched_at` 等同构。
 *
 * ⚠️ 若后续给实体加列 / 加索引，必须同步改这里，否则手写迁移与 Room 重建 schema 不一致。
 */
val PROFILE_REPORT_CREATE_SQL: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS `profile_report` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `uid` INTEGER NOT NULL,
        `uname` TEXT NOT NULL,
        `range_start` INTEGER NOT NULL,
        `range_end` INTEGER NOT NULL,
        `status` TEXT NOT NULL,
        `phase` TEXT NOT NULL,
        `cursor_page` INTEGER NOT NULL,
        `topics_page` INTEGER NOT NULL,
        `replies_page` INTEGER NOT NULL,
        `topics_total` INTEGER,
        `topic_count` INTEGER NOT NULL,
        `reply_count` INTEGER NOT NULL,
        `records_json` TEXT NOT NULL,
        `stats_json` TEXT NOT NULL,
        `truncated` INTEGER NOT NULL,
        `favorite` INTEGER NOT NULL,
        `error_message` TEXT,
        `created_at` INTEGER NOT NULL,
        `updated_at` INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS `index_profile_report_uid` ON `profile_report` (`uid`)",
)
