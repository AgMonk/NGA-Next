package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/**
 * A09 / B1.6 回复历史本地表（检索索引口径对齐旧 App `ReplyHistory`）。
 *
 * 全部时间统一 epoch 毫秒 Long（项目无 TypeConverter）。
 */

/**
 * 一条被记录下来的回复（历史记录）。
 *
 * 唯一 ID 为 `(topic_id, reply_id, item_timestamp)` 复合主键：
 * - [itemTimestamp] = max(最后编辑时间, 发布时间)；
 * - 写入只新增不修改（`OnConflictStrategy.IGNORE`）：同一楼重复抓取仍忽略，
 *   回复被编辑后 itemTimestamp 变化会新增一行，旧行保留。
 *
 * @property replyId 楼层 pid
 * @property topicId 所属主题 tid
 * @property itemTimestamp 条目时间戳 = max(最后编辑时间戳, 发布时间戳)
 * @property topicTitle 主题标题快照
 * @property content 楼层 BBCode 全文（含主楼）
 * @property floorNumber 主题内绝对楼层号 `lou`；主楼 0
 * @property authorUid 作者 uid；匿名 / 游客回 0
 * @property username 作者展示名
 * @property title 楼层标题
 * @property anonymous 是否匿名回复
 * @property hasImage 正文是否含图片 / 附件标记
 * @property postDateTime 回复发布时间（epoch 毫秒）
 * @property lastEdit 最后编辑时间（epoch 毫秒）
 * @property createdAt 本地登记时间（创建记录的时间）
 */
@Entity(
    tableName = "reply_history",
    primaryKeys = ["topic_id", "reply_id", "item_timestamp"],
    indices = [
        Index(name = "index_reply_history_reply_id", value = ["reply_id"]),
        Index(name = "index_reply_history_topic_id", value = ["topic_id"]),
        Index(name = "index_reply_history_author_uid", value = ["author_uid"]),
        Index(name = "index_reply_history_item_timestamp", value = ["item_timestamp"]),
        Index(name = "index_reply_history_post_date_time", value = ["post_date_time"]),
        // 对照旧 App 的检索用组合索引（把 postDateTime 换成条目时间戳）。
        Index(name = "search_0", value = ["topic_id", "item_timestamp", "has_image", "anonymous", "author_uid"]),
        Index(name = "search_1", value = ["item_timestamp", "has_image", "anonymous", "author_uid"]),
        Index(name = "search_2", value = ["has_image", "anonymous", "author_uid"]),
    ],
)
data class ReplyHistoryEntity(
    @ColumnInfo(name = "reply_id") val replyId: Long,
    @ColumnInfo(name = "topic_id") val topicId: Long,
    @ColumnInfo(name = "item_timestamp") val itemTimestamp: Long,
    @ColumnInfo(name = "topic_title") val topicTitle: String?,
    val content: String,
    @ColumnInfo(name = "floor_number") val floorNumber: Int,
    @ColumnInfo(name = "author_uid") val authorUid: Long,
    val username: String,
    val title: String?,
    val anonymous: Boolean,
    @ColumnInfo(name = "has_image") val hasImage: Boolean,
    @ColumnInfo(name = "post_date_time") val postDateTime: Long,
    @ColumnInfo(name = "last_edit") val lastEdit: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** 任务类型（SCANNER 扫指定起止页 / MONITOR 持续监控末两页）。 */
enum class ReplyHistoryTaskType {
    SCANNER,
    MONITOR,
}

/** 任务状态：暂停 / 进行中 / 排队中 / 已完成 / 请求错误。 */
enum class ReplyHistoryTaskStatus {
    PAUSED,
    IN_PROCESS,
    WAITING,
    COMPLETED,
    ERROR,
}

/** 日志结果分类（落库存枚举名字符串）。 */
enum class ReplyHistoryLogResult {
    SUCCESS,
    RETRY,
    FAILED,
    INFO,
}

@Entity(tableName = "reply_history_task")
data class ReplyHistoryTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "topic_id") val topicId: Long,
    val title: String,
    val remark: String,
    val type: String,
    val status: String,
    @ColumnInfo(name = "total_page") val totalPage: Int = 0,
    @ColumnInfo(name = "current_page") val currentPage: Int = 0,
    @ColumnInfo(name = "start_page") val startPage: Int = 0,
    @ColumnInfo(name = "end_page") val endPage: Int = 0,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/**
 * 任务执行日志（支持按页码 / 结果 / 关键词过滤）。
 * 新列带 DEFAULT，便于 v9→v10 通过 ALTER TABLE 增加并保留旧日志。
 */
@Entity(
    tableName = "reply_history_task_log",
    indices = [Index(value = ["taskId", "timestamp"])],
)
data class ReplyHistoryTaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val code: Int = 200,
    val message: String = "",
    val timestamp: Long,
    @ColumnInfo(defaultValue = "0") val page: Int = 0,
    @ColumnInfo(defaultValue = "0") val attempt: Int = 0,
    @ColumnInfo(defaultValue = "'INFO'") val result: String = ReplyHistoryLogResult.INFO.name,
)

/** 观察对象类型：主题按 tid 命中，用户按 uid 命中。 */
enum class ReplyHistoryObservationKind {
    TOPIC,
    USER,
}

/** 需要观察回复的主题 / 用户（统一表，用户显式配置）。 */
@Entity(
    tableName = "reply_history_observation",
    primaryKeys = ["kind", "target_id"],
    indices = [Index(value = ["target_id"])],
)
data class ReplyHistoryObservationEntity(
    val kind: String,
    @ColumnInfo(name = "target_id") val targetId: Long,
    @ColumnInfo(name = "target_name") val targetName: String,
    val count: Int = 0,
)

@Dao
interface ReplyHistoryDao {

    // ------------------------------------------------------------ 记录

    /** 只新增不修改：唯一键冲突时忽略。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ReplyHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(entities: List<ReplyHistoryEntity>)

    /** 动态条件检索（多关键词 AND / 时间区间等），由仓库构造参数化 SQL。 */
    @RawQuery(observedEntities = [ReplyHistoryEntity::class])
    fun observeFiltered(rawQuery: SupportSQLiteQuery): Flow<List<ReplyHistoryEntity>>

    @RawQuery(observedEntities = [ReplyHistoryEntity::class])
    suspend fun queryFiltered(rawQuery: SupportSQLiteQuery): List<ReplyHistoryEntity>

    @Query("SELECT COUNT(*) FROM reply_history")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM reply_history WHERE topic_id = :topicId")
    suspend fun countByTopic(topicId: Long): Int

    @Query("SELECT COUNT(*) FROM reply_history WHERE author_uid = :authorUid")
    suspend fun countByAuthor(authorUid: Long): Int

    @Query("DELETE FROM reply_history WHERE topic_id = :topicId AND reply_id = :replyId AND item_timestamp = :itemTimestamp")
    suspend fun delete(topicId: Long, replyId: Long, itemTimestamp: Long)

    @Query("DELETE FROM reply_history")
    suspend fun clearRecords()

    // ------------------------------------------------------------ 任务

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: ReplyHistoryTaskEntity): Long

    @Query("SELECT * FROM reply_history_task ORDER BY updated_at DESC")
    fun observeTasks(): Flow<List<ReplyHistoryTaskEntity>>

    @Query("SELECT * FROM reply_history_task ORDER BY updated_at DESC")
    suspend fun listTasks(): List<ReplyHistoryTaskEntity>

    @Query("SELECT * FROM reply_history_task WHERE id = :id LIMIT 1")
    suspend fun findTask(id: Long): ReplyHistoryTaskEntity?

    @Query("UPDATE reply_history_task SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, updatedAt: Long)

    @Query("DELETE FROM reply_history_task WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM reply_history_task")
    suspend fun clearTasks()

    // ------------------------------------------------------------ 观察（主题 / 用户）

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertObservation(observation: ReplyHistoryObservationEntity)

    @Query(
        """
        SELECT o.kind AS kind, o.target_id AS target_id, o.target_name AS target_name, COUNT(r.reply_id) AS count
        FROM reply_history_observation o
        LEFT JOIN reply_history r ON
            (o.kind = 'TOPIC' AND r.topic_id = o.target_id)
            OR (o.kind = 'USER' AND r.author_uid = o.target_id)
        GROUP BY o.kind, o.target_id, o.target_name
        ORDER BY count DESC, o.target_name ASC
        """,
    )
    fun observeObservations(): Flow<List<ReplyHistoryObservationEntity>>

    @Query("SELECT * FROM reply_history_observation WHERE kind = :kind AND target_id = :targetId LIMIT 1")
    suspend fun findObservation(kind: String, targetId: Long): ReplyHistoryObservationEntity?

    @Query("SELECT target_id FROM reply_history_observation WHERE kind = 'USER'")
    suspend fun observedUserIds(): List<Long>

    @Query("DELETE FROM reply_history_observation WHERE kind = :kind AND target_id = :targetId")
    suspend fun deleteObservation(kind: String, targetId: Long)

    @Query("DELETE FROM reply_history_observation")
    suspend fun clearObservations()

    // ------------------------------------------------------------ 日志

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addLog(log: ReplyHistoryTaskLogEntity)

    @Query(
        """
        SELECT * FROM reply_history_task_log
        WHERE taskId = :taskId
          AND (:result = '' OR result = :result)
          AND (:page <= 0 OR page = :page)
          AND (:keyword = '' OR message LIKE '%' || :keyword || '%')
        ORDER BY timestamp DESC
        """,
    )
    fun observeLogsFiltered(taskId: Long, result: String, page: Int, keyword: String): Flow<List<ReplyHistoryTaskLogEntity>>

    @Query("DELETE FROM reply_history_task_log WHERE taskId = :taskId")
    suspend fun clearLogs(taskId: Long)
}

/**
 * v8 初始回复历史建表 SQL（供 `MIGRATION_7_8` 使用，不要再改）。
 * v10 重建表结构见 `NgaDatabase.MIGRATION_9_10`。
 */
val REPLY_HISTORY_CREATE_SQL: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS `reply_history` (
        `uuid` TEXT NOT NULL,
        `reply_id` INTEGER NOT NULL,
        `topic_id` INTEGER NOT NULL,
        `topic_title` TEXT,
        `content` TEXT NOT NULL,
        `floor_number` INTEGER NOT NULL,
        `author_uid` INTEGER NOT NULL,
        `username` TEXT NOT NULL,
        `title` TEXT,
        `anonymous` INTEGER NOT NULL,
        `has_image` INTEGER NOT NULL,
        `post_date_time` INTEGER NOT NULL,
        `last_edit` INTEGER NOT NULL,
        `created_at` INTEGER NOT NULL,
        PRIMARY KEY(`uuid`)
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS `index_reply_history_reply_id` ON `reply_history` (`reply_id`)",
    "CREATE INDEX IF NOT EXISTS `index_reply_history_topic_id` ON `reply_history` (`topic_id`)",
    "CREATE INDEX IF NOT EXISTS `index_reply_history_author_uid` ON `reply_history` (`author_uid`)",
    """
    CREATE TABLE IF NOT EXISTS `reply_history_task` (
        `id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
        `topic_id` INTEGER NOT NULL,
        `title` TEXT NOT NULL,
        `remark` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `status` TEXT NOT NULL,
        `total_page` INTEGER NOT NULL,
        `current_page` INTEGER NOT NULL,
        `start_page` INTEGER NOT NULL,
        `end_page` INTEGER NOT NULL,
        `updated_at` INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS `reply_history_task_log` (
        `id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
        `taskId` INTEGER NOT NULL,
        `code` INTEGER NOT NULL,
        `message` TEXT NOT NULL,
        `timestamp` INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS `index_reply_history_task_log_taskId_timestamp` ON `reply_history_task_log` (`taskId`, `timestamp`)",
    """
    CREATE TABLE IF NOT EXISTS `reply_history_topic` (
        `topic_id` INTEGER NOT NULL,
        `title` TEXT NOT NULL,
        `count` INTEGER NOT NULL,
        PRIMARY KEY(`topic_id`)
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS `reply_history_user` (
        `user_id` INTEGER NOT NULL,
        `username` TEXT NOT NULL,
        `count` INTEGER NOT NULL,
        PRIMARY KEY(`user_id`)
    )
    """.trimIndent(),
)