/*
 * ReplyHistoryRepository 仓库单测：内存假 DAO 覆盖记录写入 / 过滤查询 / 计数归集 /
 * 任务 CRUD 与状态流转 / 主题用户观察增删 / 日志写入。不建 inMemory Room，不引 Robolectric。
 */

package com.nga.next.data

import com.nga.next.database.ReplyHistoryDao
import com.nga.next.database.ReplyHistoryEntity
import com.nga.next.database.ReplyHistoryTaskEntity
import com.nga.next.database.ReplyHistoryTaskLogEntity
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.database.ReplyHistoryTopicEntity
import com.nga.next.database.ReplyHistoryUserEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyHistoryRepositoryTest {

    private fun record(
        uuid: String,
        topicId: Long,
        authorUid: Long,
        content: String = "正文",
        hasImage: Boolean = false,
        anonymous: Boolean = false,
        postDateTime: Long = 1_700_000_000_000L,
        topicTitle: String? = "主题",
    ) = ReplyHistoryEntity(
        uuid = uuid,
        replyId = uuid.substringBefore('_').toLongOrNull() ?: 0L,
        topicId = topicId,
        topicTitle = topicTitle,
        content = content,
        floorNumber = 1,
        authorUid = authorUid,
        username = "用户$authorUid",
        title = null,
        anonymous = anonymous,
        hasImage = hasImage,
        postDateTime = postDateTime,
        lastEdit = postDateTime,
        createdAt = postDateTime,
    )

    private class FakeReplyHistoryDao : ReplyHistoryDao {
        val records = LinkedHashMap<String, ReplyHistoryEntity>()
        val tasks = LinkedHashMap<Long, ReplyHistoryTaskEntity>()
        val topics = LinkedHashMap<Long, ReplyHistoryTopicEntity>()
        val users = LinkedHashMap<Long, ReplyHistoryUserEntity>()
        val logs = LinkedHashMap<Long, ReplyHistoryTaskLogEntity>()
        private var taskSeq = 0L
        private var logSeq = 0L

        override fun observeRecent(limit: Int): Flow<List<ReplyHistoryEntity>> =
            flowOf(records.values.sortedByDescending { it.postDateTime }.take(limit))

        override fun observeFiltered(
            topicId: Long,
            authorUid: Long,
            keyword: String,
            from: Long,
            to: Long,
            hasImage: Int,
            anonymous: Int,
            limit: Int,
        ): Flow<List<ReplyHistoryEntity>> = flowOf(
            records.values.filter {
                (topicId == 0L || it.topicId == topicId) &&
                    (authorUid == 0L || it.authorUid == authorUid) &&
                    (keyword.isEmpty() ||
                        it.content.contains(keyword) ||
                        (it.topicTitle?.contains(keyword) == true) ||
                        (it.title?.contains(keyword) == true)) &&
                    (from <= 0L || it.postDateTime >= from) &&
                    (to <= 0L || it.postDateTime <= to) &&
                    (hasImage < 0 || if (hasImage == 1) it.hasImage else !it.hasImage) &&
                    (anonymous < 0 || if (anonymous == 1) it.anonymous else !it.anonymous)
            }.sortedByDescending { it.postDateTime }.take(limit),
        )

        override suspend fun upsert(entity: ReplyHistoryEntity) {
            records[entity.uuid] = entity
        }

        override suspend fun upsertAll(entities: List<ReplyHistoryEntity>) {
            entities.forEach { records[it.uuid] = it }
        }

        override suspend fun count(): Int = records.size

        override suspend fun countByTopic(topicId: Long): Int = records.values.count { it.topicId == topicId }

        override suspend fun countByAuthor(authorUid: Long): Int = records.values.count { it.authorUid == authorUid }

        override suspend fun delete(uuid: String) {
            records.remove(uuid)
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

        override suspend fun upsertTopic(topic: ReplyHistoryTopicEntity) {
            topics[topic.topicId] = topic
        }

        override fun observeTopics(): Flow<List<ReplyHistoryTopicEntity>> = flowOf(topics.values.toList())

        override suspend fun findTopic(topicId: Long): ReplyHistoryTopicEntity? = topics[topicId]

        override suspend fun deleteTopic(topicId: Long) {
            topics.remove(topicId)
        }

        override suspend fun clearTopics() {
            topics.clear()
        }

        override suspend fun upsertUser(user: ReplyHistoryUserEntity) {
            users[user.userId] = user
        }

        override fun observeUsers(): Flow<List<ReplyHistoryUserEntity>> = flowOf(users.values.toList())

        override suspend fun findUser(userId: Long): ReplyHistoryUserEntity? = users[userId]

        override suspend fun deleteUser(userId: Long) {
            users.remove(userId)
        }

        override suspend fun clearUsers() {
            users.clear()
        }

        override suspend fun addLog(log: ReplyHistoryTaskLogEntity) {
            val id = if (log.id == 0L) ++logSeq else log.id
            logs[id] = log.copy(id = id)
        }

        override fun observeLogs(taskId: Long): Flow<List<ReplyHistoryTaskLogEntity>> =
            flowOf(logs.values.filter { it.taskId == taskId }.sortedByDescending { it.timestamp })

        override suspend fun clearLogs(taskId: Long) {
            logs.values.filter { it.taskId == taskId }.forEach { logs.remove(it.id) }
        }
    }

    // ------------------------------------------------------------ 记录读写

    @Test
    fun `recordAll 写入记录并按主题用户归集计数`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)

        repo.recordAll(
            listOf(
                record("1_1", topicId = 1L, authorUid = 100L),
                record("2_1", topicId = 1L, authorUid = 200L),
                record("3_1", topicId = 2L, authorUid = 100L),
            ),
        )

        assertEquals(3, dao.count())
        assertEquals(2, dao.countByTopic(1L))
        assertEquals(1, dao.countByTopic(2L))
        assertEquals(2, dao.countByAuthor(100L))
        assertEquals(1, dao.countByAuthor(200L))

        val topics = repo.observeTopics().first()
        assertEquals(2, topics.size)
        val topicOne = topics.first { it.topicId == 1L }
        assertEquals(2, topicOne.count)

        val users = repo.observeUsers().first()
        val user100 = users.first { it.userId == 100L }
        assertEquals(2, user100.count)
    }

    @Test
    fun `query 按主题与作者过滤`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(
            listOf(
                record("1_1", topicId = 1L, authorUid = 100L),
                record("2_1", topicId = 1L, authorUid = 200L),
                record("3_1", topicId = 2L, authorUid = 100L),
            ),
        )

        assertEquals(2, repo.query(ReplyHistoryFilter(topicId = 1L)).size)
        assertEquals(1, repo.query(ReplyHistoryFilter(authorUid = 200L)).size)
        assertEquals(1, repo.query(ReplyHistoryFilter(topicId = 1L, authorUid = 100L)).size)
    }

    @Test
    fun `query 关键字含图与匿名条件组合过滤`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(
            listOf(
                record("1_1", topicId = 1L, authorUid = 100L, content = "[img]图[/img]", hasImage = true, anonymous = true),
                record("2_1", topicId = 1L, authorUid = 200L, content = "纯文本", hasImage = false, anonymous = false),
            ),
        )

        val image = repo.query(ReplyHistoryFilter(hasImage = 1))
        assertEquals(1, image.size)
        assertEquals("1_1", image.first().uuid)

        val anon = repo.query(ReplyHistoryFilter(anonymous = 1))
        assertEquals(1, anon.size)

        val keyword = repo.query(ReplyHistoryFilter(keyword = "图"))
        assertEquals(1, keyword.size)

        val none = repo.query(ReplyHistoryFilter(hasImage = 1, anonymous = 0))
        assertEquals(0, none.size)
    }

    @Test
    fun `removeRecord 单条删除 clearRecords 清空`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)
        repo.recordAll(listOf(record("1_1", 1L, 100L), record("2_1", 1L, 200L)))

        repo.removeRecord("1_1")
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

        repo.addLog(id, 200, "第 1 页，请求成功")
        assertEquals(1, repo.observeLogs(id).first().size)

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

    // ------------------------------------------------------------ 主题 / 用户观察

    @Test
    fun `观察主题用户添加与移除`() = runTest {
        val dao = FakeReplyHistoryDao()
        val repo = DefaultReplyHistoryRepository(dao)

        repo.addTopicObservation(48000001L, "主题甲")
        repo.addUserObservation(100L, "用户甲")

        assertEquals(1, repo.observeTopics().first().size)
        assertEquals(1, repo.observeUsers().first().size)

        repo.removeTopicObservation(48000001L)
        repo.removeUserObservation(100L)

        assertEquals(0, repo.observeTopics().first().size)
        assertEquals(0, repo.observeUsers().first().size)
    }
}
