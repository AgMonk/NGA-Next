/*
 * ReplyHistoryRepository 仓库单测：内存假 DAO 覆盖记录只增不改 / 浏览观察过滤 / 组合检索 /
 * 任务 CRUD 与状态流转 / 主题用户观察增删 / 日志结构化字段与过滤。不引 Robolectric。
 */

package com.nga.next.data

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyHistoryRepositoryTest {

    private fun record(
        replyId: Long,
        topicId: Long,
        authorUid: Long,
        content: String = "正文",
        username: String = "用户$authorUid",
        hasImage: Boolean = false,
        anonymous: Boolean = false,
        postDateTime: Long = 1_700_000_000_000L,
        itemTimestamp: Long = postDateTime,
        createdAt: Long = postDateTime,
        topicTitle: String? = "主题",
        floorNumber: Int = 1,
    ) = ReplyHistoryEntity(
        replyId = replyId,
        topicId = topicId,
        itemTimestamp = itemTimestamp,
        topicTitle = topicTitle,
        content = content,
        floorNumber = floorNumber,
        authorUid = authorUid,
        username = username,
        title = null,
        anonymous = anonymous,
        hasImage = hasImage,
        postDateTime = postDateTime,
        lastEdit = itemTimestamp,
        createdAt = createdAt,
    )

    private fun key(e: ReplyHistoryEntity): String = "${e.topicId}_${e.replyId}_${e.itemTimestamp}"

    private class FakeReplyHistoryDao : ReplyHistoryDao {
        val records = LinkedHashMap<String, ReplyHistoryEntity>()
        val tasks = LinkedHashMap<Long, ReplyHistoryTaskEntity>()
        val observations = LinkedHashMap<String, ReplyHistoryObservationEntity>()
        val logs = LinkedHashMap<Long, ReplyHistoryTaskLogEntity>()
        private var taskSeq = 0L
        private var logSeq = 0L

        private fun key(e: ReplyHistoryEntity): String = "${e.topicId}_${e.replyId}_${e.itemTimestamp}"

        private fun readField(q: SupportSQLiteQuery, name: String): Any? {
            val field = q.javaClass.getDeclaredField(name)
            field.isAccessible = true
            return field.get(q)
        }

        private fun likeTerm(pattern: String): String =
            pattern.removePrefix("%").removeSuffix("%")
                .replace("\\", "")
                .replace("%", "")
                .replace("_", "")

        /** 解析仓库构造的参数化 WHERE，模拟 SQLite 过滤口径。 */
        private fun runQuery(query: SupportSQLiteQuery): List<ReplyHistoryEntity> {
            val sql = readField(query, "query") as String
            @Suppress("UNCHECKED_CAST")
            val args = (readField(query, "bindArgs") as? Array<Any?>)?.toList() ?: emptyList()
            val wherePart = sql.substringAfter(" WHERE ", "").substringBefore(" ORDER BY ")
            val clauses = if (wherePart.isBlank()) emptyList() else wherePart.split(" AND ")
            var argIndex = 0
            val predicates = ArrayList<(ReplyHistoryEntity) -> Boolean>()
            clauses.forEach { clause ->
                val arg = args.getOrNull(argIndex++)
                when {
                    clause.startsWith("topic_id = ?") -> {
                        val v = (arg as Number).toLong()
                        predicates.add { e: ReplyHistoryEntity -> e.topicId == v }
                    }
                    clause.startsWith("author_uid = ?") -> {
                        val v = (arg as Number).toLong()
                        predicates.add { e: ReplyHistoryEntity -> e.authorUid == v }
                    }
                    clause.startsWith("username LIKE ?") -> {
                        val term = likeTerm(arg as String)
                        predicates.add { e: ReplyHistoryEntity -> e.username.contains(term) }
                    }
                    clause.startsWith("content LIKE ?") -> {
                        val term = likeTerm(arg as String)
                        predicates.add { e: ReplyHistoryEntity -> e.content.contains(term) }
                    }
                    clause.startsWith("item_timestamp >= ?") -> {
                        val v = (arg as Number).toLong()
                        predicates.add { e: ReplyHistoryEntity -> e.itemTimestamp >= v }
                    }
                    clause.startsWith("item_timestamp <= ?") -> {
                        val v = (arg as Number).toLong()
                        predicates.add { e: ReplyHistoryEntity -> e.itemTimestamp <= v }
                    }
                    clause.startsWith("has_image = ?") -> {
                        val v = (arg as Number).toInt() == 1
                        predicates.add { e: ReplyHistoryEntity -> e.hasImage == v }
                    }
                    clause.startsWith("anonymous = ?") -> {
                        val v = (arg as Number).toInt() == 1
                        predicates.add { e: ReplyHistoryEntity -> e.anonymous == v }
                    }
                }
            }
            val limitValue = (args.last() as Number).toInt()
            return records.values
                .filter { e -> predicates.all { it(e) } }
                .sortedWith(compareByDescending<ReplyHistoryEntity> { it.itemTimestamp }.thenByDescending { it.createdAt })
                .take(limitValue)
        }

        override suspend fun insertIgnore(entity: ReplyHistoryEntity) {
            records.putIfAbsent(key(entity), entity)
        }

        override suspend fun insertIgnoreAll(entities: List<ReplyHistoryEntity>) {
            entities.forEach { records.putIfAbsent(key(it), it) }
        }

        override fun observeFiltered(rawQuery: SupportSQLiteQuery): Flow<List<ReplyHistoryEntity>> = flowOf(runQuery(rawQuery))

        override suspend fun queryFiltered(rawQuery: SupportSQLiteQuery): List<ReplyHistoryEntity> = runQuery(rawQuery)

        override suspend fun count(): Int = records.size

        override suspend fun countByTopic(topicId: Long): Int = records.values.count { it.topicId == topicId }

        override suspend fun countByAuthor(authorUid: Long): Int = records.values.count { it.authorUid == authorUid }

        override suspend fun delete(topicId: Long, replyId: Long, itemTimestamp: Long) {
            records.remove("${topicId}_${replyId}_${itemTimestamp}")
        }

        override suspend fun clearRecords() {
            records.clear()
        }

        override suspend fun upsertTask(task: ReplyHistoryTaskEntity): Long {
            val id = if (task.id == 0L) ++taskSeq else task.id
            tasks[id] = task.copy(id = id)
            return id
        }

        override fun observeTasks(): Flow<List<ReplyHistoryTaskEntity>> =
            flowOf(tasks.values.sortedByDescending { it.updatedAt })

        override suspend fun listTasks(): List<ReplyHistoryTaskEntity> = tasks.values.sortedByDescending { it.updatedAt }

        override suspend fun findTask(id: Long): ReplyHistoryTaskEntity? = tasks[id]

        override suspend fun setStatus(id: Long, status: String, updatedAt: Long) {
            tasks[id]?.let { tasks[id] = it.copy(status = status, updatedAt = updatedAt) }
        }

        override suspend fun deleteTask(id: Long) {
            tasks.remove(id)
        }

        override suspend fun clearTasks() {
            tasks.clear()
        }

        override suspend fun upsertObservation(observation: ReplyHistoryObservationEntity) {
            observations["${observation.kind}_${observation.targetId}"] = observation
        }

        override fun observeObservations(): Flow<List<ReplyHistoryObservationEntity>> =
            flowOf(
                observations.values.map { o ->
                    val count = if (o.kind == ReplyHistoryObservationKind.TOPIC.name) {
                        records.values.count { it.topicId == o.targetId }
                    } else {
                        records.values.count { it.authorUid == o.targetId }
                    }
                    o.copy(count = count)
                }.sortedWith(compareByDescending<ReplyHistoryObservationEntity> { it.count }.thenBy { it.targetName }),
            )

        override suspend fun findObservation(kind: String, targetId: Long): ReplyHistoryObservationEntity? =
            observations["${kind}_${targetId}"]

        override suspend fun observedUserIds(): List<Long> =
            observations.values.filter { it.kind == ReplyHistoryObservationKind.USER.name }.map { it.targetId }

        override suspend fun deleteObservation(kind: String, targetId: Long) {
            observations.remove("${kind}_${targetId}")
        }

        override suspend fun clearObservations() {
            observations.clear()
        }

        override suspend fun addLog(log: ReplyHistoryTaskLogEntity) {
            val id = if (log.id == 0L) ++logSeq else log.id
            logs[id] = log.copy(id = id)
        }

        override fun observeLogsFiltered(
            taskId: Long,
            result: String,
            page: Int,
            keyword: String,
        ): Flow<List<ReplyHistoryTaskLogEntity>> = flowOf(
            logs.values.filter {
                it.taskId == taskId &&
                    (result.isEmpty() || it.result == result) &&
                    (page <= 0 || it.page == page) &&
                    (keyword.isEmpty() || it.message.contains(keyword))
            }.sortedWith(compareByDescending<ReplyHistoryTaskLogEntity> { it.timestamp }.thenByDescending { it.id }),
        )

        override suspend fun clearLogs(taskId: Long) {
            logs.values.filter { it.taskId == taskId }.forEach { logs.remove(it.id) }
        }
    }

    // ------------------------------------------------------------ 记录读写

    @Test
    fun `recordAll 只新增不修改且不自动生成观察项`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)

        repo.recordAll(
            listOf(
                record(1L, topicId = 1L, authorUid = 100L, itemTimestamp = 1000L),
                record(1L, topicId = 1L, authorUid = 100L, itemTimestamp = 2000L, content = "编辑后"),
                record(2L, topicId = 1L, authorUid = 200L),
            ),
        )
        // 同一楼不同条目时间戳（编辑）追加新记录，旧记录保留
        assertEquals(3, dao.count())
        // 观察表不再由记录写入自动归集
        assertEquals(0, repo.observeObservations().first().size)

        // 重复写入同一复合主键（即使正文不同）被忽略，不修改旧值
        repo.recordAll(listOf(record(1L, topicId = 1L, authorUid = 100L, itemTimestamp = 1000L, content = "篡改")))
        assertEquals(3, dao.count())
        assertEquals("正文", dao.records["1_1_1000"]!!.content)
    }

    @Test
    fun `recordBrowsed 未观察不登记 观察主题记全部 观察用户仅记该用户`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        val posts = listOf(
            TopicPost(pid = 10L, authorid = 100L, lou = 0, content = "主楼正文"),
            TopicPost(pid = 11L, authorid = 200L, lou = 1, content = "用户200回复"),
            TopicPost(pid = 12L, authorid = 100L, lou = 2, content = "用户100回复"),
        )
        val users = mapOf(100L to NgaUser(uid = 100L, username = "甲"), 200L to NgaUser(uid = 200L, username = "乙"))

        repo.recordBrowsed(1L, "主题", posts, users, now = 500L)
        assertEquals(0, dao.count())

        repo.addObservation(ReplyHistoryObservationKind.USER, 100L, "甲")
        repo.recordBrowsed(1L, "主题", posts, users, now = 501L)
        assertEquals(2, dao.count())
        assertTrue(dao.records.values.all { it.authorUid == 100L })
        assertEquals(501L, dao.records.values.first().createdAt)

        dao.clearRecords()
        repo.addObservation(ReplyHistoryObservationKind.TOPIC, 1L, "主题")
        repo.recordBrowsed(1L, "主题", posts, users, now = 502L)
        assertEquals(3, dao.count())
        assertTrue(dao.records.values.any { it.floorNumber == 0 })
    }

    @Test
    fun `query 多关键词与用户名图片匿名时间组合过滤并按条目时间倒序`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(
            listOf(
                record(
                    replyId = 1L, topicId = 1L, authorUid = 100L,
                    username = "张三", content = "[img]图[/img] 文本", hasImage = true, anonymous = true,
                    postDateTime = 1000L, itemTimestamp = 5000L,
                ),
                record(
                    replyId = 2L, topicId = 1L, authorUid = 200L,
                    username = "李四", content = "纯文本", hasImage = false, anonymous = false,
                    postDateTime = 2000L, itemTimestamp = 6000L,
                ),
                record(
                    replyId = 3L, topicId = 2L, authorUid = 100L,
                    username = "张三丰", content = "图 文本 其他", hasImage = true, anonymous = false,
                    postDateTime = 3000L, itemTimestamp = 7000L, topicTitle = "主题二",
                ),
            ),
        )

        val all = repo.query(ReplyHistoryFilter())
        assertEquals(listOf(3L, 2L, 1L), all.map { it.replyId })

        val multiKeyword = repo.query(ReplyHistoryFilter(keyword = "图 文本"))
        assertEquals(2, multiKeyword.size)

        val imageAnon = repo.query(ReplyHistoryFilter(hasImage = 1, anonymous = 0))
        assertEquals(1, imageAnon.size)
        assertEquals(3L, imageAnon.first().replyId)

        val byUsername = repo.query(ReplyHistoryFilter(username = "张三"))
        assertEquals(2, byUsername.size)

        val timeRange = repo.query(ReplyHistoryFilter(from = 2000L, to = 6000L))
        assertEquals(listOf(2L, 1L), timeRange.map { it.replyId })

        val topicIdQuery = buildReplyHistoryQuerySpec(ReplyHistoryFilter(topicId = 1L, authorUid = 100L), limit = 10)
        assertTrue(topicIdQuery.sql.contains("ORDER BY item_timestamp DESC, created_at DESC"))
        assertEquals(3, topicIdQuery.args.size)

        val limited = repo.observeRecords(ReplyHistoryFilter(), limit = 2).first()
        assertEquals(2, limited.size)
    }

    @Test
    fun `query 关键词中的百分号与下划线按字面匹配`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(listOf(record(1L, 1L, 1L, content = "100% 完成"), record(2L, 1L, 1L, content = "1000 完成")))

        val query = buildReplyHistoryQuerySpec(ReplyHistoryFilter(keyword = "100%"))
        assertEquals("SELECT * FROM reply_history WHERE content LIKE ? ESCAPE '\\' ORDER BY item_timestamp DESC, created_at DESC LIMIT ?", query.sql)
        assertEquals("%100\\%%", query.args[0])
    }

    @Test
    fun `removeRecord 按复合键删除 clearRecords 清空`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(listOf(record(1L, 1L, 100L, itemTimestamp = 1000L), record(2L, 1L, 200L)))

        repo.removeRecord(topicId = 1L, replyId = 1L, itemTimestamp = 1000L)
        assertEquals(1, dao.count())

        repo.clearRecords()
        assertEquals(0, dao.count())
    }

    // ------------------------------------------------------------ 任务

    @Test
    fun `addTask 初始排队中 暂停继续流转 删除连带日志`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)

        val id = repo.addTask(
            topicId = 48000001L,
            title = "测试主题",
            remark = "备注",
            type = ReplyHistoryTaskType.SCANNER,
            startPage = 1,
            endPage = 3,
        )
        val added = repo.listTasks().single()
        assertEquals(id, added.id)
        assertEquals(ReplyHistoryTaskStatus.WAITING, added.status)
        assertEquals(ReplyHistoryTaskType.SCANNER, added.type)
        assertEquals(1, added.startPage)
        assertEquals(3, added.endPage)

        repo.pauseTask(id)
        assertEquals(ReplyHistoryTaskStatus.PAUSED, repo.listTasks().single().status)

        repo.resumeTask(id)
        assertEquals(ReplyHistoryTaskStatus.WAITING, repo.listTasks().single().status)

        repo.addLog(id, 200, "第 1 页，请求成功", page = 1, attempt = 1, result = ReplyHistoryLogResult.SUCCESS)
        repo.addLog(id, 400, "第 1 页重试失败", page = 1, attempt = 2, result = ReplyHistoryLogResult.RETRY)
        repo.addLog(id, 400, "第 2 页失败", page = 2, attempt = 6, result = ReplyHistoryLogResult.FAILED)

        assertEquals(3, repo.observeLogs(id).first().size)
        assertEquals(1, repo.observeLogs(id, result = ReplyHistoryLogResult.RETRY.name).first().size)
        assertEquals(2, repo.observeLogs(id, page = 1).first().size)
        assertEquals(1, repo.observeLogs(id, keyword = "第 2 页").first().size)

        repo.deleteTask(id)
        assertEquals(0, repo.listTasks().size)
        assertEquals(0, repo.observeLogs(id).first().size)
    }

    @Test
    fun `updateTaskProgress 推进页码总页数与状态`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        val id = repo.addTask(1L, "主题", "", ReplyHistoryTaskType.MONITOR, 0, 0)

        repo.updateTaskProgress(id, currentPage = 5, totalPage = 5, status = ReplyHistoryTaskStatus.IN_PROCESS)
        val task = repo.listTasks().single()
        assertEquals(5, task.currentPage)
        assertEquals(5, task.totalPage)
        assertEquals(ReplyHistoryTaskStatus.IN_PROCESS, task.status)
    }

    @Test
    fun `错误任务可继续回排队中`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        val id = repo.addTask(1L, "主题", "", ReplyHistoryTaskType.SCANNER, 1, 2)
        repo.updateTaskProgress(id, currentPage = 1, totalPage = 5, status = ReplyHistoryTaskStatus.ERROR)
        repo.resumeTask(id)
        assertEquals(ReplyHistoryTaskStatus.WAITING, repo.listTasks().single().status)
        assertFalse(repo.listTasks().single().status == ReplyHistoryTaskStatus.ERROR)
    }

    // ------------------------------------------------------------ 观察（主题 / 用户）

    @Test
    fun `观察主题与用户统一存储 计数来自联表实时计算 同 ID 不同类型互不影响`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)

        repo.addObservation(ReplyHistoryObservationKind.TOPIC, 100L, "主题甲")
        repo.addObservation(ReplyHistoryObservationKind.USER, 100L, "用户甲")
        repo.recordAll(listOf(record(1L, 100L, 100L)))

        val observations = repo.observeObservations().first()
        assertEquals(2, observations.size)
        assertEquals(1, observations.single { it.kind == ReplyHistoryObservationKind.TOPIC }.count)
        assertEquals(1, observations.single { it.kind == ReplyHistoryObservationKind.USER }.count)

        repo.removeObservation(ReplyHistoryObservationKind.TOPIC, 100L)
        val remaining = repo.observeObservations().first().single()
        assertEquals(ReplyHistoryObservationKind.USER, remaining.kind)
        assertEquals("用户甲", remaining.targetName)

        repo.removeObservation(ReplyHistoryObservationKind.USER, 100L)
        assertEquals(0, repo.observeObservations().first().size)
    }
}