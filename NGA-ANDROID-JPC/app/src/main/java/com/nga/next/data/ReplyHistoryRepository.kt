package com.nga.next.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.nga.next.database.ReplyHistoryDao
import com.nga.next.database.ReplyHistoryEntity
import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.database.ReplyHistoryTaskEntity
import com.nga.next.database.ReplyHistoryTaskLogEntity
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.database.ReplyHistoryObservationEntity
import com.nga.next.database.ReplyHistoryObservationKind
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.anonymousNameOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 记录过滤条件；不限条件时取默认值。 */
data class ReplyHistoryFilter(
    val topicId: Long = 0L,
    val authorUid: Long = 0L,
    val username: String = "",
    val keyword: String = "",
    /** 时间筛选下界（条目时间戳，含）。 */
    val from: Long = 0L,
    /** 时间筛选上界（条目时间戳，含）。 */
    val to: Long = 0L,
    /** -1 不限；0 非图；1 含图。 */
    val hasImage: Int = -1,
    /** -1 不限；0 非匿名；1 匿名。 */
    val anonymous: Int = -1,
)

/** 一条回复历史（与 Room 实体解耦，VM / 屏幕直接消费）。 */
data class ReplyHistoryEntry(
    val replyId: Long,
    val topicId: Long,
    val itemTimestamp: Long,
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

/** 被观察的主题或用户（统一领域模型）。 */
data class ReplyHistoryObservationEntry(
    val kind: ReplyHistoryObservationKind,
    val targetId: Long,
    val targetName: String,
    val count: Int,
)

/** 任务执行日志（领域模型）。 */
data class ReplyHistoryLogEntry(
    val id: Long,
    val taskId: Long,
    val code: Int,
    val message: String,
    val timestamp: Long,
    val page: Int = 0,
    val attempt: Int = 0,
    val result: String = ReplyHistoryLogResult.INFO.name,
)

/**
 * 回复历史仓库（A09 / B1.6）。抽接口是为了 VM 状态机可测（与 [TopicHistoryRepository]
 * 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface ReplyHistoryRepository {

    // ------------------------------------------------------------ 记录

    /** 任务来源写入：全部记录 `INSERT OR IGNORE`，不受观察配置限制。 */
    suspend fun recordAll(records: List<ReplyHistoryEntity>)

    /** 浏览来源写入：仅当主题在观察列表，或楼层作者在观察用户列表时入库。 */
    suspend fun recordBrowsed(
        topicId: Long,
        topicTitle: String?,
        posts: List<TopicPost>?,
        users: Map<Long, NgaUser>?,
        now: Long = System.currentTimeMillis(),
    )

    /** 按过滤条件查询记录，按条目时间戳倒序。 */
    suspend fun query(filter: ReplyHistoryFilter, limit: Int = DEFAULT_LIMIT): List<ReplyHistoryEntry>

    /** 观察过滤后的记录列表（实时期望随新记录刷新）。 */
    fun observeRecords(filter: ReplyHistoryFilter, limit: Int = DEFAULT_LIMIT): Flow<List<ReplyHistoryEntry>>

    /** 单条删除（复合键定位）。 */
    suspend fun removeRecord(topicId: Long, replyId: Long, itemTimestamp: Long)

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

    /** 观察全部任务，按更新时间倒序（状态实时变更随 Room Flow 推送）。 */
    fun observeTasks(): Flow<List<ReplyHistoryTaskEntry>>

    /** 全量任务快照。 */
    suspend fun listTasks(): List<ReplyHistoryTaskEntry>

    /** 暂停任务（进行中 / 排队中 → 暂停）。 */
    suspend fun pauseTask(id: Long)

    /** 继续任务（暂停 / 错误 → 排队中）。 */
    suspend fun resumeTask(id: Long)

    /** 删除任务及其日志。 */
    suspend fun deleteTask(id: Long)

    /** 编辑任务配置，同时重置状态为排队中并清空进度。 */
    suspend fun editTask(
        id: Long,
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    )

    /** 每次查询成功后反写主题标题（仅任务标题为空时）与当前最大页数。 */
    suspend fun updateTaskFetchedMeta(id: Long, title: String, totalPages: Int)

    /** 推进扫描进度（页码 / 总页数 / 状态）。 */
    suspend fun updateTaskProgress(id: Long, currentPage: Int, totalPage: Int, status: ReplyHistoryTaskStatus)

    // ------------------------------------------------------------ 主题 / 用户观察

    fun observeObservations(): Flow<List<ReplyHistoryObservationEntry>>

    suspend fun addObservation(kind: ReplyHistoryObservationKind, targetId: Long, targetName: String)

    suspend fun removeObservation(kind: ReplyHistoryObservationKind, targetId: Long)

    // ------------------------------------------------------------ 日志

    suspend fun addLog(
        taskId: Long,
        code: Int,
        message: String,
        page: Int = 0,
        attempt: Int = 0,
        result: ReplyHistoryLogResult = ReplyHistoryLogResult.INFO,
    )

    /** 日志观察流：可按结果类型、页码、关键词过滤（空串/0 表示不限）。 */
    fun observeLogs(
        taskId: Long,
        result: String = "",
        page: Int = 0,
        keyword: String = "",
    ): Flow<List<ReplyHistoryLogEntry>>

    companion object {
        /** 记录列表默认条数上限。 */
        const val DEFAULT_LIMIT: Int = 200
    }
}

class DefaultReplyHistoryRepository(private val dao: ReplyHistoryDao) : ReplyHistoryRepository {

    // ------------------------------------------------------------ 记录

    override suspend fun recordAll(records: List<ReplyHistoryEntity>) {
        if (records.isEmpty()) return
        dao.insertIgnoreAll(records)
    }

    override suspend fun recordBrowsed(
        topicId: Long,
        topicTitle: String?,
        posts: List<TopicPost>?,
        users: Map<Long, NgaUser>?,
        now: Long,
    ) {
        val records = replyHistoryRecordsOf(topicId, topicTitle, posts, users, now)
        if (records.isEmpty()) return
        val topicObserved = dao.findObservation(ReplyHistoryObservationKind.TOPIC.name, topicId) != null
        val matched = if (topicObserved) {
            records
        } else {
            val observedUsers = dao.observedUserIds().toSet()
            if (observedUsers.isEmpty()) emptyList() else records.filter {
                it.authorUid > 0L && it.authorUid in observedUsers
            }
        }
        if (matched.isNotEmpty()) dao.insertIgnoreAll(matched)
    }

    override suspend fun query(filter: ReplyHistoryFilter, limit: Int): List<ReplyHistoryEntry> =
        dao.queryFiltered(buildReplyHistoryQuery(filter, limit)).map { it.toEntry() }

    override fun observeRecords(filter: ReplyHistoryFilter, limit: Int): Flow<List<ReplyHistoryEntry>> =
        dao.observeFiltered(buildReplyHistoryQuery(filter, limit)).map { rows -> rows.map { it.toEntry() } }

    override suspend fun removeRecord(topicId: Long, replyId: Long, itemTimestamp: Long) =
        dao.delete(topicId, replyId, itemTimestamp)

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
            startPage = if (type == ReplyHistoryTaskType.SCANNER) startPage.coerceAtLeast(1) else 0,
            endPage = if (type == ReplyHistoryTaskType.SCANNER) endPage.coerceAtLeast(startPage.coerceAtLeast(1)) else 0,
            updatedAt = now,
        )
        return dao.upsertTask(task)
    }

    override fun observeTasks(): Flow<List<ReplyHistoryTaskEntry>> =
        dao.observeTasks().map { rows -> rows.map { it.toEntry() } }

    override suspend fun listTasks(): List<ReplyHistoryTaskEntry> =
        dao.listTasks().map { it.toEntry() }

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

    override suspend fun editTask(
        id: Long,
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    ) {
        val task = dao.findTask(id) ?: return
        val now = System.currentTimeMillis()
        dao.upsertTask(
            task.copy(
                topicId = topicId,
                title = title.trim(),
                remark = remark.trim(),
                type = type.name,
                startPage = if (type == ReplyHistoryTaskType.SCANNER) startPage.coerceAtLeast(1) else 0,
                endPage = if (type == ReplyHistoryTaskType.SCANNER) endPage.coerceAtLeast(startPage.coerceAtLeast(1)) else 0,
                currentPage = 0,
                totalPage = 0,
                status = ReplyHistoryTaskStatus.WAITING.name,
                updatedAt = now,
            ),
        )
        dao.addLog(
            taskLogOf(
                taskId = id,
                code = 200,
                message = "任务已编辑，状态已重置为排队中",
                now = now,
                result = ReplyHistoryLogResult.INFO,
            ),
        )
    }

    override suspend fun updateTaskFetchedMeta(id: Long, title: String, totalPages: Int) {
        val task = dao.findTask(id) ?: return
        val newTitle = task.title.ifBlank { title.trim() }
        val newTotal = maxOf(task.totalPage, totalPages.coerceAtLeast(0))
        if (newTitle == task.title && newTotal == task.totalPage) return
        dao.upsertTask(
            task.copy(
                title = newTitle,
                totalPage = newTotal,
                updatedAt = System.currentTimeMillis(),
            ),
        )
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
                totalPage = maxOf(task.totalPage, totalPage),
                status = status.name,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    // ------------------------------------------------------------ 主题 / 用户观察

    override fun observeObservations(): Flow<List<ReplyHistoryObservationEntry>> =
        dao.observeObservations().map { rows ->
            rows.map {
                ReplyHistoryObservationEntry(
                    kind = ReplyHistoryObservationKind.valueOf(it.kind),
                    targetId = it.targetId,
                    targetName = it.targetName,
                    count = it.count,
                )
            }
        }

    override suspend fun addObservation(kind: ReplyHistoryObservationKind, targetId: Long, targetName: String) {
        // count 列只作兼容占位；实际展示计数由 DAO 联表实时计算。
        dao.upsertObservation(
            ReplyHistoryObservationEntity(kind = kind.name, targetId = targetId, targetName = targetName, count = 0),
        )
    }

    override suspend fun removeObservation(kind: ReplyHistoryObservationKind, targetId: Long) =
        dao.deleteObservation(kind.name, targetId)

    // ------------------------------------------------------------ 日志

    override suspend fun addLog(
        taskId: Long,
        code: Int,
        message: String,
        page: Int,
        attempt: Int,
        result: ReplyHistoryLogResult,
    ) {
        dao.addLog(taskLogOf(taskId, code, message, System.currentTimeMillis(), page, attempt, result))
    }

    override fun observeLogs(taskId: Long, result: String, page: Int, keyword: String): Flow<List<ReplyHistoryLogEntry>> =
        dao.observeLogsFiltered(taskId, result, page, keyword).map { rows ->
            rows.map {
                ReplyHistoryLogEntry(
                    id = it.id,
                    taskId = it.taskId,
                    code = it.code,
                    message = it.message,
                    timestamp = it.timestamp,
                    page = it.page,
                    attempt = it.attempt,
                    result = it.result,
                )
            }
        }

    private fun ReplyHistoryEntity.toEntry() = ReplyHistoryEntry(
        replyId = replyId,
        topicId = topicId,
        itemTimestamp = itemTimestamp,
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

/** 单次扫描最多处理的对象数（保留兼容常量）。 */
const val MAX_SCAN_OBJECTS: Int = 5

/** 主题监控只扫最后 N 页。 */
const val TAIL_PAGES: Int = 2

/** 周期扫描任务最小间隔（分钟，兼容旧测试）。 */
const val MIN_INTERVAL_MINUTES: Int = 30

/** 任务动作：暂停 / 继续。 */
enum class TaskAction {
    PAUSE,
    RESUME,
}

/**
 * 从一页主题回复生成历史记录。
 *
 * - 主楼（`lou == 0`）同样记录；
 * - 唯一键 `(topicId, replyId, itemTimestamp)`，其中 `itemTimestamp = max(lastEdit, postMillis)`；
 * - `content` 保留 BBCode 全文；
 * - `createdAt` 取 [now]（本地登记时间）；
 * - `hasImage`：正文含 `[img]` / `[attach]`，或带附件；
 * - `anonymous`：作者 uid <= 0。
 */
fun replyHistoryRecordsOf(
    topicId: Long,
    topicTitle: String?,
    posts: List<TopicPost>?,
    users: Map<Long, NgaUser>? = null,
    now: Long,
): List<ReplyHistoryEntity> = posts.orEmpty().mapNotNull { post ->
    val authorUid = post.authorid
    val anonymous = authorUid <= 0L
    val rawUsername = users?.get(authorUid)?.username?.trim().orEmpty()
    val username = if (authorUid < 0L) {
        // 匿名楼层在 __U 负 uid 桶里的用户名是 #anony_<hex>，按官方口径转成中文匿名名。
        anonymousNameOf(rawUsername)?.takeIf { it.isNotBlank() && it != rawUsername }
            ?: rawUsername.ifBlank { "匿名" }
    } else {
        rawUsername
    }
    val postMillis = epochMillis(post.postdate)
    val lastEdit = epochMillis(post.postdateTimestamp.takeIf { it > 0L } ?: post.postdate)
    val itemTimestamp = maxOf(lastEdit, postMillis)
    val hasImage = post.content.contains("[img]") ||
        post.content.contains("[attach]") ||
        post.attachs.isNotEmpty()
    ReplyHistoryEntity(
        replyId = post.pid,
        topicId = topicId,
        itemTimestamp = itemTimestamp,
        topicTitle = topicTitle,
        content = post.content,
        floorNumber = post.lou,
        authorUid = authorUid,
        username = username,
        title = post.subject.ifBlank { null },
        anonymous = anonymous,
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

/**
 * 主题详情页「更多 → 扫描此主题」的任务参数草稿：
 * - 类型固定 [ReplyHistoryTaskType.SCANNER]；
 * - 起始页固定 1，**结束页 = 当前主题最大页数**（`totalPages`，至少 1 页）；
 * - 标题缺省时用 `主题 <tid>` 兜底，避免任务列表出现空白标题；
 * - 备注留空。
 */
data class ScannerTaskDraft(
    val topicId: Long,
    val title: String,
    val remark: String,
    val type: ReplyHistoryTaskType,
    val startPage: Int,
    val endPage: Int,
)

/** 构造「扫描此主题」的任务参数（纯函数，单测覆盖）。 */
fun scannerTaskDraftOf(topicId: Long, title: String?, totalPages: Int): ScannerTaskDraft =
    ScannerTaskDraft(
        topicId = topicId,
        title = title?.trim().orEmpty().ifEmpty { "主题 $topicId" },
        remark = "",
        type = ReplyHistoryTaskType.SCANNER,
        startPage = 1,
        endPage = totalPages.coerceAtLeast(1),
    )

/**
 * 同一主题是否已有**在跑/排队中**的扫描任务（进行中或排队中）。
 * 有则「扫描此主题」不重复添加（避免两条任务扫同一主题、同页请求发两次）；
 * 暂停 / 完成 / 错误状态不算占用，允许再建一条。
 */
fun activeScannerTaskOf(tasks: List<ReplyHistoryTaskEntry>, topicId: Long): ReplyHistoryTaskEntry? =
    tasks.firstOrNull {
        it.topicId == topicId &&
            it.type == ReplyHistoryTaskType.SCANNER &&
            (it.status == ReplyHistoryTaskStatus.IN_PROCESS || it.status == ReplyHistoryTaskStatus.WAITING)
    }

/**
 * 任务编辑弹窗的页数输入清洗：只接受纯数字输入，包含任意非数字字符时拒绝本次变更（返回 null）；
 * 输入数字大于 [maxPage] 时不拦截输入，而是自动改为 [maxPage]；
 * [maxPage] 为 null 表示任务尚无已记录最大页；空串允许（提交时按 1 兜底）。
 */
fun sanitizeTaskPageInput(input: String, maxPage: Int?): String? {
    if (input.isEmpty()) return ""
    if (input.any { it !in '0'..'9' }) return null
    if (maxPage == null) return input.takeIf { it.toIntOrNull() != null }
    val parsed = input.toIntOrNull()
    return if (parsed == null || parsed > maxPage) maxPage.toString() else input
}

/** 周期间隔是否满足最小间隔（兼容旧测试）。 */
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

/** 构造一条任务日志实体。 */
fun taskLogOf(
    taskId: Long,
    code: Int,
    message: String,
    now: Long,
    page: Int = 0,
    attempt: Int = 0,
    result: ReplyHistoryLogResult = ReplyHistoryLogResult.INFO,
): ReplyHistoryTaskLogEntity =
    ReplyHistoryTaskLogEntity(
        taskId = taskId,
        code = code,
        message = message,
        timestamp = now,
        page = page,
        attempt = attempt,
        result = result.name,
    )

/** 检索 SQL 与其绑定参数（纯数据结构，便于 JVM 单测直接断言）。 */
data class ReplyHistoryQuerySpec(
    val sql: String,
    val args: List<Any>,
)

/**
 * 构造回复历史检索 SQL 语义（参数化）：
 * - 多关键词按空白拆词，每个词都要求命中 `content`（AND）；
 * - 用户名 / 主题 / 作者 / 图片 / 匿名 / 条目时间区间均为可选条件；
 * - 按条目时间戳倒序、登记时间倒序。
 */
fun buildReplyHistoryQuerySpec(filter: ReplyHistoryFilter, limit: Int = ReplyHistoryRepository.DEFAULT_LIMIT): ReplyHistoryQuerySpec {
    val where = ArrayList<String>()
    val args = ArrayList<Any>()
    if (filter.topicId > 0L) {
        where += "topic_id = ?"
        args += filter.topicId
    }
    if (filter.authorUid > 0L) {
        where += "author_uid = ?"
        args += filter.authorUid
    }
    val username = filter.username.trim()
    if (username.isNotEmpty()) {
        where += "username LIKE ? ESCAPE '\\'"
        args += "%${escapeLike(username)}%"
    }
    filter.keyword.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { term ->
        where += "content LIKE ? ESCAPE '\\'"
        args += "%${escapeLike(term)}%"
    }
    if (filter.from > 0L) {
        where += "item_timestamp >= ?"
        args += filter.from
    }
    if (filter.to > 0L) {
        where += "item_timestamp <= ?"
        args += filter.to
    }
    if (filter.hasImage >= 0) {
        where += "has_image = ?"
        args += if (filter.hasImage == 1) 1 else 0
    }
    if (filter.anonymous >= 0) {
        where += "anonymous = ?"
        args += if (filter.anonymous == 1) 1 else 0
    }
    val sql = buildString {
        append("SELECT * FROM reply_history")
        if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
        append(" ORDER BY item_timestamp DESC, created_at DESC LIMIT ?")
    }
    args += limit.coerceAtLeast(1)
    return ReplyHistoryQuerySpec(sql, args)
}

/** 构造供 Room `@RawQuery` 使用的参数化查询。 */
fun buildReplyHistoryQuery(filter: ReplyHistoryFilter, limit: Int = ReplyHistoryRepository.DEFAULT_LIMIT): SupportSQLiteQuery {
    val spec = buildReplyHistoryQuerySpec(filter, limit)
    return SimpleSQLiteQuery(spec.sql, spec.args.toTypedArray())
}

private fun escapeLike(value: String): String =
    value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")