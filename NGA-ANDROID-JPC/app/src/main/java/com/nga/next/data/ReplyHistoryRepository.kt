package com.nga.next.data

import com.nga.next.database.ReplyHistoryDao
import com.nga.next.database.ReplyHistoryEntity
import com.nga.next.database.ReplyHistoryTaskEntity
import com.nga.next.database.ReplyHistoryTaskLogEntity
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.database.ReplyHistoryTopicEntity
import com.nga.next.database.ReplyHistoryUserEntity
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 记录过滤条件；不限条件时取默认值（见 [ReplyHistoryDao.observeFiltered] 的 SQL 口径）。 */
data class ReplyHistoryFilter(
    val topicId: Long = 0L,
    val authorUid: Long = 0L,
    val keyword: String = "",
    val from: Long = 0L,
    val to: Long = 0L,
    /** -1 不限；0 非图；1 含图。 */
    val hasImage: Int = -1,
    /** -1 不限；0 非匿名；1 匿名。 */
    val anonymous: Int = -1,
)

/** 一条回复历史（与 Room 实体解耦，VM / 屏幕直接消费）。 */
data class ReplyHistoryEntry(
    val uuid: String,
    val replyId: Long,
    val topicId: Long,
    val topicTitle: String?,
    val content: String,
    val floorNumber: Int,
    val authorUid: Long,
    val username: String,
    val title: String?,
    val anonymous: Boolean,
    val hasImage: Boolean,
    val postDateTime: Long,
    val lastEdit: Long,
    val createdAt: Long,
)

/** 扫描 / 监控任务（领域模型）。 */
data class ReplyHistoryTaskEntry(
    val id: Long,
    val topicId: Long,
    val title: String,
    val remark: String,
    val type: ReplyHistoryTaskType,
    val status: ReplyHistoryTaskStatus,
    val totalPage: Int,
    val currentPage: Int,
    val startPage: Int,
    val endPage: Int,
    val updatedAt: Long,
)

/** 被观察的主题（领域模型）。 */
data class ReplyHistoryTopicEntry(
    val topicId: Long,
    val title: String,
    val count: Int,
)

/** 被观察的用户（领域模型）。 */
data class ReplyHistoryUserEntry(
    val userId: Long,
    val username: String,
    val count: Int,
)

/** 任务执行日志（领域模型）。 */
data class ReplyHistoryLogEntry(
    val id: Long,
    val taskId: Long,
    val code: Int,
    val message: String,
    val timestamp: Long,
)

/**
 * 回复历史仓库（A09 / B1.6）。抽接口是为了 VM 状态机可测（与 [TopicHistoryRepository]
 * 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface ReplyHistoryRepository {

    // ------------------------------------------------------------ 记录

    /** 批量覆盖写入记录（同 `uuid` 覆盖）。 */
    suspend fun recordAll(records: List<ReplyHistoryEntity>)

    /** 按过滤条件查询记录，按发布时间倒序。 */
    suspend fun query(filter: ReplyHistoryFilter, limit: Int = DEFAULT_LIMIT): List<ReplyHistoryEntry>

    /** 观察过滤后的记录列表。 */
    fun observeRecords(filter: ReplyHistoryFilter, limit: Int = DEFAULT_LIMIT): Flow<List<ReplyHistoryEntry>>

    /** 单条删除。 */
    suspend fun removeRecord(uuid: String)

    /** 清空全部记录。 */
    suspend fun clearRecords()

    // ------------------------------------------------------------ 任务

    /** 新增任务；返回任务 id。SCANNER 给起止页，MONITOR 起止页传 0。 */
    suspend fun addTask(
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    ): Long

    /** 观察全部任务，按更新时间倒序。 */
    fun observeTasks(): Flow<List<ReplyHistoryTaskEntry>>

    /** 全量任务快照。 */
    suspend fun listTasks(): List<ReplyHistoryTaskEntry>

    /** 暂停任务（进行中 / 排队中 → 暂停）。 */
    suspend fun pauseTask(id: Long)

    /** 继续任务（暂停 / 错误 → 排队中）。 */
    suspend fun resumeTask(id: Long)

    /** 删除任务及其日志。 */
    suspend fun deleteTask(id: Long)

    /** 推进扫描进度（页码 / 总页数 / 状态）。 */
    suspend fun updateTaskProgress(id: Long, currentPage: Int, totalPage: Int, status: ReplyHistoryTaskStatus)

    // ------------------------------------------------------------ 主题 / 用户观察

    fun observeTopics(): Flow<List<ReplyHistoryTopicEntry>>

    fun observeUsers(): Flow<List<ReplyHistoryUserEntry>>

    suspend fun addTopicObservation(topicId: Long, title: String)

    suspend fun removeTopicObservation(topicId: Long)

    suspend fun addUserObservation(userId: Long, username: String)

    suspend fun removeUserObservation(userId: Long)

    // ------------------------------------------------------------ 日志

    suspend fun addLog(taskId: Long, code: Int, message: String)

    fun observeLogs(taskId: Long): Flow<List<ReplyHistoryLogEntry>>

    companion object {
        /** 记录列表默认条数上限。 */
        const val DEFAULT_LIMIT: Int = 200
    }
}

class DefaultReplyHistoryRepository(private val dao: ReplyHistoryDao) : ReplyHistoryRepository {

    // ------------------------------------------------------------ 记录

    override suspend fun recordAll(records: List<ReplyHistoryEntity>) {
        if (records.isEmpty()) return
        dao.upsertAll(records)
        syncObservations(records)
    }

    override suspend fun query(filter: ReplyHistoryFilter, limit: Int): List<ReplyHistoryEntry> =
        dao.observeFiltered(
            topicId = filter.topicId,
            authorUid = filter.authorUid,
            keyword = filter.keyword,
            from = filter.from,
            to = filter.to,
            hasImage = filter.hasImage,
            anonymous = filter.anonymous,
            limit = limit,
        ).first().map { it.toEntry() }

    override fun observeRecords(filter: ReplyHistoryFilter, limit: Int): Flow<List<ReplyHistoryEntry>> =
        dao.observeFiltered(
            topicId = filter.topicId,
            authorUid = filter.authorUid,
            keyword = filter.keyword,
            from = filter.from,
            to = filter.to,
            hasImage = filter.hasImage,
            anonymous = filter.anonymous,
            limit = limit,
        ).map { rows -> rows.map { it.toEntry() } }

    override suspend fun removeRecord(uuid: String) = dao.delete(uuid)

    override suspend fun clearRecords() = dao.clearRecords()

    // ------------------------------------------------------------ 任务

    override suspend fun addTask(
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    ): Long {
        val now = System.currentTimeMillis()
        val task = ReplyHistoryTaskEntity(
            topicId = topicId,
            title = title,
            remark = remark,
            type = type.name,
            status = ReplyHistoryTaskStatus.WAITING.name,
            totalPage = 0,
            currentPage = 0,
            startPage = startPage,
            endPage = endPage,
            updatedAt = now,
        )
        return dao.upsertTask(task)
    }

    override fun observeTasks(): Flow<List<ReplyHistoryTaskEntry>> =
        dao.observeTasks().map { rows -> rows.map { it.toEntry() } }

    override suspend fun listTasks(): List<ReplyHistoryTaskEntry> =
        dao.observeTasks().first().map { it.toEntry() }

    override suspend fun pauseTask(id: Long) {
        val task = dao.findTask(id) ?: return
        val next = nextStatus(ReplyHistoryTaskStatus.valueOf(task.status), TaskAction.PAUSE)
        dao.setStatus(id, next.name, System.currentTimeMillis())
    }

    override suspend fun resumeTask(id: Long) {
        val task = dao.findTask(id) ?: return
        val next = nextStatus(ReplyHistoryTaskStatus.valueOf(task.status), TaskAction.RESUME)
        dao.setStatus(id, next.name, System.currentTimeMillis())
    }

    override suspend fun deleteTask(id: Long) {
        dao.clearLogs(id)
        dao.deleteTask(id)
    }

    override suspend fun updateTaskProgress(
        id: Long,
        currentPage: Int,
        totalPage: Int,
        status: ReplyHistoryTaskStatus,
    ) {
        val task = dao.findTask(id) ?: return
        dao.upsertTask(
            task.copy(
                currentPage = currentPage,
                totalPage = totalPage,
                status = status.name,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    // ------------------------------------------------------------ 主题 / 用户观察

    override fun observeTopics(): Flow<List<ReplyHistoryTopicEntry>> =
        dao.observeTopics().map { rows -> rows.map { ReplyHistoryTopicEntry(it.topicId, it.title, it.count) } }

    override fun observeUsers(): Flow<List<ReplyHistoryUserEntry>> =
        dao.observeUsers().map { rows -> rows.map { ReplyHistoryUserEntry(it.userId, it.username, it.count) } }

    override suspend fun addTopicObservation(topicId: Long, title: String) {
        val count = dao.countByTopic(topicId)
        dao.upsertTopic(ReplyHistoryTopicEntity(topicId = topicId, title = title, count = count))
    }

    override suspend fun removeTopicObservation(topicId: Long) = dao.deleteTopic(topicId)

    override suspend fun addUserObservation(userId: Long, username: String) {
        val count = dao.countByAuthor(userId)
        dao.upsertUser(ReplyHistoryUserEntity(userId = userId, username = username, count = count))
    }

    override suspend fun removeUserObservation(userId: Long) = dao.deleteUser(userId)

    // ------------------------------------------------------------ 日志

    override suspend fun addLog(taskId: Long, code: Int, message: String) {
        dao.addLog(taskLogOf(taskId, code, message, System.currentTimeMillis()))
    }

    override fun observeLogs(taskId: Long): Flow<List<ReplyHistoryLogEntry>> =
        dao.observeLogs(taskId).map { rows ->
            rows.map { ReplyHistoryLogEntry(it.id, it.taskId, it.code, it.message, it.timestamp) }
        }

    /** 按最新记录刷新主题 / 用户观察表的计数。 */
    private suspend fun syncObservations(records: List<ReplyHistoryEntity>) {
        records.map { it.topicId }.distinct().forEach { topicId ->
            val title = records.firstOrNull { it.topicId == topicId }?.topicTitle ?: ""
            dao.upsertTopic(ReplyHistoryTopicEntity(topicId = topicId, title = title, count = dao.countByTopic(topicId)))
        }
        records.map { it.authorUid }.filter { it > 0L }.distinct().forEach { authorUid ->
            val username = records.firstOrNull { it.authorUid == authorUid }?.username ?: ""
            dao.upsertUser(ReplyHistoryUserEntity(userId = authorUid, username = username, count = dao.countByAuthor(authorUid)))
        }
    }

    private fun ReplyHistoryEntity.toEntry() = ReplyHistoryEntry(
        uuid = uuid,
        replyId = replyId,
        topicId = topicId,
        topicTitle = topicTitle,
        content = content,
        floorNumber = floorNumber,
        authorUid = authorUid,
        username = username,
        title = title,
        anonymous = anonymous,
        hasImage = hasImage,
        postDateTime = postDateTime,
        lastEdit = lastEdit,
        createdAt = createdAt,
    )

    private fun ReplyHistoryTaskEntity.toEntry() = ReplyHistoryTaskEntry(
        id = id,
        topicId = topicId,
        title = title,
        remark = remark,
        type = ReplyHistoryTaskType.valueOf(type),
        status = ReplyHistoryTaskStatus.valueOf(status),
        totalPage = totalPage,
        currentPage = currentPage,
        startPage = startPage,
        endPage = endPage,
        updatedAt = updatedAt,
    )
}

// ---------------------------------------------------------------------------
// 纯函数（JVM 可测，不触 Android / Room / MMKV / WorkManager）
// ---------------------------------------------------------------------------

/** 单次扫描最多处理的对象数（任务 / 主题 / 用户合计去重后的前 N 个）。 */
const val MAX_SCAN_OBJECTS: Int = 5

/** 主题监控只扫最后 N 页。 */
const val TAIL_PAGES: Int = 2

/** 周期扫描任务最小间隔（分钟）。 */
const val MIN_INTERVAL_MINUTES: Int = 30

/** 任务动作：暂停 / 继续。 */
enum class TaskAction {
    PAUSE,
    RESUME,
}

/**
 * 从回复列表生成历史记录（对齐旧 App `ReplyHistory(ReplyInfo)` 口径）。
 *
 * - 主楼（`lou == 0`）不记为回复历史；
 * - `uuid = "${replyId}_${lastEditEpochSecond}"`；
 * - `hasImage`：正文含 `[img]` / `[attach]`，或带附件；
 * - `anonymous`：作者 uid <= 0（匿名 / 游客在正文回包里解析不出数字 uid）；
 * - `lastEdit`：取 `postdatetimestamp`（编辑时间），缺省回落 `postdate`；
 * - 作者展示名取自 [users]（`__U[authorid]`），缺失回空串。
 *
 * @param now 本条记录写入本地的时间（epoch 毫秒，测试可注入固定值）
 */
fun replyHistoryRecordsOf(
    topicId: Long,
    topicTitle: String?,
    posts: List<TopicPost>?,
    users: Map<Long, NgaUser>? = null,
    now: Long,
): List<ReplyHistoryEntity> = posts.orEmpty().mapNotNull { post ->
    if (post.lou == 0) return@mapNotNull null
    val authorUid = post.authorid
    val username = users?.get(authorUid)?.username.orEmpty()
    // NGA 正文回包里的 postdate / postdatetimestamp 是秒级时间戳；单测/旧数据可能是毫秒，统一归一到毫秒。
    val postMillis = epochMillis(post.postdate)
    val lastEdit = epochMillis(post.postdateTimestamp.takeIf { it > 0L } ?: post.postdate)
    val hasImage = post.content.contains("[img]") ||
        post.content.contains("[attach]") ||
        post.attachs.isNotEmpty()
    ReplyHistoryEntity(
        uuid = "${post.pid}_${lastEdit / 1000L}",
        replyId = post.pid,
        topicId = topicId,
        topicTitle = topicTitle,
        content = post.content,
        floorNumber = post.lou,
        authorUid = authorUid,
        username = username,
        title = post.subject.ifBlank { null },
        anonymous = authorUid <= 0L,
        hasImage = hasImage,
        postDateTime = postMillis,
        lastEdit = lastEdit,
        createdAt = now,
    )
}

/** 秒级时间戳（< 1e10）补成毫秒；毫秒保持不变。 */
internal fun epochMillis(value: Long): Long =
    if (value in 1L until 10_000_000_000L) value * 1000L else value

/** 截取前 [max] 个扫描对象；超出部分跳过并由调用方写日志。 */
fun <T> limitScanObjects(objects: List<T>, max: Int = MAX_SCAN_OBJECTS): List<T> =
    objects.take(max.coerceAtLeast(0))

/**
 * 末 N 页页码区间：总页数 [totalPages] 兜底至少 1 页。
 * - 1 页 → [1]；2 页 → [1, 2]；10 页 → [9, 10]。
 */
fun tailPages(totalPages: Int, tail: Int = TAIL_PAGES): List<Int> {
    val total = totalPages.coerceAtLeast(1)
    val from = (total - tail + 1).coerceAtLeast(1)
    return (from..total).toList()
}

/** 周期间隔是否满足最小间隔（[MIN_INTERVAL_MINUTES]）。纯函数，便于单测覆盖。 */
fun isValidIntervalMinutes(minutes: Int, minimum: Int = MIN_INTERVAL_MINUTES): Boolean =
    minutes >= minimum

/**
 * 任务状态流转纯函数：
 * - PAUSE：仅 进行中 / 排队中 → 暂停；其余状态保持不变；
 * - RESUME：仅 暂停 / 错误 → 排队中；其余状态保持不变。
 */
fun nextStatus(current: ReplyHistoryTaskStatus, action: TaskAction): ReplyHistoryTaskStatus = when (action) {
    TaskAction.PAUSE -> when (current) {
        ReplyHistoryTaskStatus.IN_PROCESS, ReplyHistoryTaskStatus.WAITING -> ReplyHistoryTaskStatus.PAUSED
        else -> current
    }
    TaskAction.RESUME -> when (current) {
        ReplyHistoryTaskStatus.PAUSED, ReplyHistoryTaskStatus.ERROR -> ReplyHistoryTaskStatus.WAITING
        else -> current
    }
}

/** 构造一条任务日志实体（纯函数，便于单测覆盖 code / message / 时间戳）。 */
fun taskLogOf(taskId: Long, code: Int, message: String, now: Long): ReplyHistoryTaskLogEntity =
    ReplyHistoryTaskLogEntity(
        taskId = taskId,
        code = code,
        message = message,
        timestamp = now,
    )
