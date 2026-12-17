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
 * A09 / B1.6 回复历史本地表（对齐旧 App `ReplyHistory` / `ReplyHistoryTask` /
 * `ReplyHistoryTaskLog` / `ReplyHistoryTopic` / `ReplyHistoryUser`）。
 *
 * 全部时间统一 epoch 毫秒 Long（项目无 TypeConverter，不使用 java.time / ZonedDateTime）。
 * 表注册、版本迁移由 `NgaDatabase` 统一接线，本文件只交付实体、DAO 与建表 SQL 常量。
 */

/**
 * 一条被记录下来的回复（历史记录）。
 *
 * 主键 [uuid] = `${replyId}_${lastEditEpochSecond}`：同一楼层被编辑后 `lastEdit` 变化，
 * 覆盖旧行而不是追加新行（口径对齐旧 App `ReplyHistory`）。
 *
 * @property replyId 楼层 pid
 * @property topicId 所属主题 tid
 * @property topicTitle 主题标题快照（可空，旧 App 口径允许缺省）
 * @property content 楼层 BBCode 原文
 * @property floorNumber 主题内绝对楼层号 `lou`；主楼 0
 * @property authorUid 作者 uid；匿名 / 游客回 0
 * @property username 作者展示名（取自 `__U`，缺失回空串）
 * @property title 楼层标题（`subject`，可空）
 * @property anonymous 是否匿名回复
 * @property hasImage 正文是否含图片 / 附件标记
 * @property postDateTime 回复发布时间（epoch 毫秒）
 * @property lastEdit 最后编辑时间（epoch 毫秒）
 * @property createdAt 本条记录写入本地的时间（epoch 毫秒）
 */
@Entity(
    tableName = "reply_history",
    indices = [
        Index(name = "index_reply_history_reply_id", value = ["reply_id"]),
        Index(name = "index_reply_history_topic_id", value = ["topic_id"]),
        Index(name = "index_reply_history_author_uid", value = ["author_uid"]),
    ],
)
data class ReplyHistoryEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "reply_id") val replyId: Long,
    @ColumnInfo(name = "topic_id") val topicId: Long,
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

/** 任务类型（SCANNER 扫指定起止页 / MONITOR 持续监控末两页），落库存枚举名字符串。 */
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

/**
 * 扫描 / 监控任务（对齐旧 App `ReplyHistoryTask`）。
 *
 * @property id 自增主键
 * @property topicId 目标主题 tid
 * @property title 主题标题快照
 * @property remark 备注
 * @property type 任务类型（落库 `ReplyHistoryTaskType.name`）
 * @property status 任务状态（落库 `ReplyHistoryTaskStatus.name`）
 * @property totalPage 主题总页数（请求完成后更新）
 * @property currentPage SCANNER 当前扫到的页码
 * @property startPage SCANNER 起始页（对应旧字段 `start`）
 * @property endPage SCANNER 结束页（对应旧字段 `end`）
 * @property updatedAt 状态更新时间（epoch 毫秒）
 */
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
 * 任务执行日志（对齐旧 App `ReplyHistoryTaskLog`）。
 *
 * 复合索引 `(taskId, timestamp)` 与 Room 默认命名一致：
 * `index_reply_history_task_log_taskId_timestamp`。
 *
 * @property id 自增主键
 * @property taskId 所属任务 id
 * @property code 请求结果码（200 成功 / 400 失败 / 401 网络类）
 * @property message 结果文案
 * @property timestamp 日志时间（epoch 毫秒）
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
)

/** 需要观察回复的主题（对齐旧 App `ReplyHistoryTopic`）。 */
@Entity(tableName = "reply_history_topic")
data class ReplyHistoryTopicEntity(
    @PrimaryKey @ColumnInfo(name = "topic_id") val topicId: Long,
    val title: String,
    val count: Int,
)

/** 需要观察回复的用户（对齐旧 App `ReplyHistoryUser`）。 */
@Entity(tableName = "reply_history_user")
data class ReplyHistoryUserEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: Long,
    val username: String,
    val count: Int,
)

/**
 * 回复历史 DAO：记录 / 任务 / 主题观察 / 用户观察 / 日志 的 CRUD 与计数。
 *
 * 复杂过滤用一条标准 `@Query`，可选条件以「参数为默认值即不限」的 SQL 形态拼接，
 * 避免 Room 编译期不支持的动态 WHERE；枚举在仓库层与字符串之间映射。
 */
@Dao
interface ReplyHistoryDao {

    // ------------------------------------------------------------ 记录

    /** 同 `uuid` 覆盖写入（REPLACE）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReplyHistoryEntity)

    /** 批量覆盖写入（REPLACE）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ReplyHistoryEntity>)

    /** 最近记录，按发布时间倒序；条数上限由调用方给。 */
    @Query("SELECT * FROM reply_history ORDER BY post_date_time DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ReplyHistoryEntity>>

    /**
     * 组合过滤查询。不限条件时传默认值：
     * `topicId = 0` / `authorUid = 0` / `keyword = ""` / `from <= 0` / `to <= 0` /
     * `hasImage = -1` / `anonymous = -1`。
     * 布尔落库 INTEGER：`hasImage` / `anonymous` 为 0/1，`-1` 表示不限。
     */
    @Query(
        """
        SELECT * FROM reply_history
        WHERE (:topicId = 0 OR topic_id = :topicId)
          AND (:authorUid = 0 OR author_uid = :authorUid)
          AND (:keyword = '' OR content LIKE '%' || :keyword || '%' OR topic_title LIKE '%' || :keyword || '%' OR title LIKE '%' || :keyword || '%')
          AND (:from <= 0 OR post_date_time >= :from)
          AND (:to <= 0 OR post_date_time <= :to)
          AND (:hasImage < 0 OR has_image = :hasImage)
          AND (:anonymous < 0 OR anonymous = :anonymous)
        ORDER BY post_date_time DESC LIMIT :limit
        """,
    )
    fun observeFiltered(
        topicId: Long,
        authorUid: Long,
        keyword: String,
        from: Long,
        to: Long,
        hasImage: Int,
        anonymous: Int,
        limit: Int,
    ): Flow<List<ReplyHistoryEntity>>

    @Query("SELECT COUNT(*) FROM reply_history")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM reply_history WHERE topic_id = :topicId")
    suspend fun countByTopic(topicId: Long): Int

    @Query("SELECT COUNT(*) FROM reply_history WHERE author_uid = :authorUid")
    suspend fun countByAuthor(authorUid: Long): Int

    @Query("DELETE FROM reply_history WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM reply_history")
    suspend fun clearRecords()

    // ------------------------------------------------------------ 任务

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: ReplyHistoryTaskEntity): Long

    @Query("SELECT * FROM reply_history_task ORDER BY updated_at DESC")
    fun observeTasks(): Flow<List<ReplyHistoryTaskEntity>>

    @Query("SELECT * FROM reply_history_task WHERE id = :id LIMIT 1")
    suspend fun findTask(id: Long): ReplyHistoryTaskEntity?

    @Query("UPDATE reply_history_task SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, updatedAt: Long)

    @Query("DELETE FROM reply_history_task WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM reply_history_task")
    suspend fun clearTasks()

    // ------------------------------------------------------------ 主题观察

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTopic(topic: ReplyHistoryTopicEntity)

    @Query("SELECT * FROM reply_history_topic ORDER BY count DESC")
    fun observeTopics(): Flow<List<ReplyHistoryTopicEntity>>

    @Query("SELECT * FROM reply_history_topic WHERE topic_id = :topicId LIMIT 1")
    suspend fun findTopic(topicId: Long): ReplyHistoryTopicEntity?

    @Query("DELETE FROM reply_history_topic WHERE topic_id = :topicId")
    suspend fun deleteTopic(topicId: Long)

    @Query("DELETE FROM reply_history_topic")
    suspend fun clearTopics()

    // ------------------------------------------------------------ 用户观察

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: ReplyHistoryUserEntity)

    @Query("SELECT * FROM reply_history_user ORDER BY count DESC")
    fun observeUsers(): Flow<List<ReplyHistoryUserEntity>>

    @Query("SELECT * FROM reply_history_user WHERE user_id = :userId LIMIT 1")
    suspend fun findUser(userId: Long): ReplyHistoryUserEntity?

    @Query("DELETE FROM reply_history_user WHERE user_id = :userId")
    suspend fun deleteUser(userId: Long)

    @Query("DELETE FROM reply_history_user")
    suspend fun clearUsers()

    // ------------------------------------------------------------ 日志

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addLog(log: ReplyHistoryTaskLogEntity)

    @Query("SELECT * FROM reply_history_task_log WHERE taskId = :taskId ORDER BY timestamp DESC")
    fun observeLogs(taskId: Long): Flow<List<ReplyHistoryTaskLogEntity>>

    @Query("DELETE FROM reply_history_task_log WHERE taskId = :taskId")
    suspend fun clearLogs(taskId: Long)
}

/**
 * 与 Room 将生成的 schema 严格一致的建表 / 建索引 SQL（供 `MIGRATION_7_8` 直接执行）。
 *
 * 逐列核对口径：
 * - 自增主键列 `INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT`；
 * - 无默认值的 String / Boolean / Int 列 NOT NULL，可空类型列可 NULL；
 * - Boolean 落库 `INTEGER NOT NULL`；时间列 `INTEGER NOT NULL`；
 * - 索引名与 `@Entity(indices=...)` 声明一致。
 *
 * 迁移落地后以 `app/schemas` 导出的 v8 schema 为最终核对依据。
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
