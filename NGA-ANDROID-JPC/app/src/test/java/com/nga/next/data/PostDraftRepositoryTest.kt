package com.nga.next.data

import com.nga.next.database.PostDraftDao
import com.nga.next.database.PostDraftEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 草稿仓库测试：内存假 DAO 覆盖 uuid 拼法、存读回、空稿不落库、覆盖刷新时间戳、
 * 50 条容量裁剪、30 天保鲜期、count/bytes 统计、跨 uid 隔离、单条删除与半空白落库。
 * 不引 Robolectric、不建 inMemory Room（真实 SQL 由 Room 编译期与集成环境兜底）。
 */
class PostDraftRepositoryTest {

    /** 可推进的本地时钟，注入仓库替代 `System.currentTimeMillis()`。 */
    private class Clock(var value: Long) {
        operator fun invoke(): Long = value
    }

    private class FakeDraftDao : PostDraftDao {
        val rows = LinkedHashMap<String, PostDraftEntity>()

        override suspend fun find(uuid: String): PostDraftEntity? = rows[uuid]

        override fun observe(uuid: String): Flow<PostDraftEntity?> = flowOf(rows[uuid])

        override suspend fun upsert(entity: PostDraftEntity) {
            rows[entity.uuid] = entity
        }

        override suspend fun delete(uuid: String) {
            rows.remove(uuid)
        }

        override suspend fun count(): Int = rows.size

        override suspend fun bytes(): Long =
            rows.values.sumOf { (it.title.length + it.content.length).toLong() }

        override suspend fun trim(keep: Int) {
            val keepRows = rows.values.sortedByDescending { it.updatedAt }.take(keep)
            rows.clear()
            keepRows.forEach { rows[it.uuid] = it }
        }

        override suspend fun clear() {
            rows.clear()
        }
    }

    private fun newRepo(now: Long): Triple<FakeDraftDao, DefaultPostDraftRepository, Clock> {
        val dao = FakeDraftDao()
        val clock = Clock(now)
        val repo = DefaultPostDraftRepository(dao) { clock.value }
        return Triple(dao, repo, clock)
    }

    // ---------------------------------------------------------------- uuid 拼法

    @Test
    fun `draftUuid 新主题形态 new_`() {
        assertEquals("7_new:32", draftUuid(uid = 7L, argument = "new:32"))
    }

    @Test
    fun `draftUuid 回复形态 reply_`() {
        assertEquals("7_reply:12345:678", draftUuid(uid = 7L, argument = "reply:12345:678"))
    }

    @Test
    fun `draftUuid 编辑形态 edit_`() {
        assertEquals("7_edit:12345:678", draftUuid(uid = 7L, argument = "edit:12345:678"))
    }

    // ---------------------------------------------------------------- 读写

    @Test
    fun `save 后 load 读回标题 正文 与时间戳一致`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "new:32")

        repo.save(uuid, "标题", "正文")

        val loaded = repo.load(uuid)
        assertNotNull(loaded)
        assertEquals("标题", loaded?.title)
        assertEquals("正文", loaded?.content)
        assertEquals(1_000L, loaded?.updatedAt)
        assertEquals(1, dao.count())
    }

    @Test
    fun `标题正文都为空时 save 删除已有草稿不产生空行`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "reply:1:0")
        dao.upsert(PostDraftEntity(uuid, "旧标题", "旧正文", 1_000L))

        repo.save(uuid, "", "")

        assertTrue(dao.rows.isEmpty())
        assertNull(repo.load(uuid))
    }

    @Test
    fun `标题正文全空白视为空稿删除`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "edit:1:2")
        dao.upsert(PostDraftEntity(uuid, "旧标题", "旧正文", 1_000L))

        repo.save(uuid, "  \t", "\n ")

        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `覆盖保存刷新 updatedAt 并只留一行`() = runTest {
        val (dao, repo, clock) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "new:32")

        repo.save(uuid, "旧标题", "旧正文")
        clock.value = 2_000L
        repo.save(uuid, "新标题", "新正文")

        val loaded = repo.load(uuid)
        assertEquals(1, dao.count())
        assertEquals(2_000L, loaded?.updatedAt)
        assertEquals("新标题", loaded?.title)
        assertEquals("新正文", loaded?.content)
    }

    @Test
    fun `仅标题或仅正文非空白时正常落库`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)

        repo.save("t-only", "有标题", "   ")
        repo.save("c-only", "", "有正文")

        assertNotNull(repo.load("t-only"))
        assertNotNull(repo.load("c-only"))
        assertEquals(2, dao.count())
    }

    // ---------------------------------------------------------------- 容量与保鲜期

    @Test
    fun `超过 50 条时淘汰最旧只留最近 50 条`() = runTest {
        val dao = FakeDraftDao()
        var now = 10_000L
        val repo = DefaultPostDraftRepository(dao) { now }

        repeat(55) { i ->
            now = 10_000L + i * 1_000L
            repo.save("d$i", "标题$i", "正文$i")
        }

        assertEquals(DefaultPostDraftRepository.MAX_DRAFTS, dao.count())
        assertNull("最旧的 d0 被淘汰", dao.find("d0"))
        assertNull("d4 被淘汰", dao.find("d4"))
        assertNotNull("d5 保留", dao.find("d5"))
        assertNotNull("最新的 d54 保留", dao.find("d54"))
    }

    @Test
    fun `超过 30 天的草稿视为未命中并被顺手删除`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "reply:1:0")
        val staleAt = 1_000L - DefaultPostDraftRepository.DRAFT_TTL_MILLIS - 1L
        dao.upsert(PostDraftEntity(uuid, "旧标题", "旧正文", staleAt))

        val loaded = repo.load(uuid)

        assertNull(loaded)
        assertTrue("过期行已被删除", dao.rows.isEmpty())
    }

    @Test
    fun `30 天以内的草稿正常命中`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "edit:1:2")
        // 恰好 30 天整，归为新鲜
        dao.upsert(
            PostDraftEntity(uuid, "标题", "正文", 1_000L - DefaultPostDraftRepository.DRAFT_TTL_MILLIS),
        )

        val loaded = repo.load(uuid)

        assertNotNull(loaded)
        assertEquals("标题", loaded?.title)
        assertTrue(dao.rows.containsKey(uuid))
    }

    // ---------------------------------------------------------------- 统计与隔离

    @Test
    fun `count 与 bytes 统计正确`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)

        repo.save("a", "标题1", "正文甲") // 3 + 3 = 6
        repo.save("b", "T", "ab") // 1 + 2 = 3

        assertEquals(2, repo.count())
        assertEquals(9L, dao.bytes())
    }

    @Test
    fun `不同 uid 同 argument 的草稿互不干扰`() = runTest {
        val (_, repo, _) = newRepo(now = 1_000L)
        val u1 = draftUuid(1L, "reply:100:1")
        val u2 = draftUuid(2L, "reply:100:1")

        assertNotEquals(u1, u2)
        repo.save(u1, "甲的草稿", "内容甲")
        repo.save(u2, "乙的草稿", "内容乙")

        assertEquals("甲的草稿", repo.load(u1)?.title)
        assertEquals("内容甲", repo.load(u1)?.content)
        assertEquals("乙的草稿", repo.load(u2)?.title)
        assertEquals("内容乙", repo.load(u2)?.content)
    }

    @Test
    fun `delete 删除单条草稿`() = runTest {
        val (dao, repo, _) = newRepo(now = 1_000L)
        val uuid = draftUuid(7L, "reply:1:0")

        repo.save(uuid, "标题", "正文")
        repo.delete(uuid)

        assertNull(repo.load(uuid))
        assertEquals(0, repo.count())
        assertFalse(dao.rows.containsKey(uuid))
    }

    // ---------------------------------------------------------------- 回填判定

    @Test
    fun `draftApplies 草稿存在且标题正文都为空才回填`() {
        val draft = PostDraft(title = "旧标题", content = "旧正文", updatedAt = 1_000L)
        assertTrue(draftApplies("", "", draft))
        assertTrue(draftApplies("  ", "\n ", draft))
        // 用户已经在编辑：标题或正文任一非空都不覆盖
        assertFalse(draftApplies("已有标题", "", draft))
        assertFalse(draftApplies("", "已有正文", draft))
        assertFalse(draftApplies("已有标题", "已有正文", draft))
        // 没有草稿不回填
        assertFalse(draftApplies("", "", null))
    }
}
