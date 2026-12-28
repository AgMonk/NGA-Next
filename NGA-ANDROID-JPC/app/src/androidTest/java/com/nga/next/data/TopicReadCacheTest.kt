package com.nga.next.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nga.next.database.NgaDatabase
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicHeader
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `topic_read_cache` 的 L3 数据用例（开发计划 §9.1「L3 数据」组）：
 * TTL、视图隔离、账号隔离、按 tid 整组失效、flags 位、payload 上限。
 */
@RunWith(AndroidJUnit4::class)
class TopicReadCacheTest {

    private lateinit var db: NgaDatabase
    private lateinit var repo: TopicReadCacheRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            NgaDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = TopicReadCacheRepository(db.topicReadCacheDao())
    }

    @After
    fun tearDown() = db.close()

    private fun page(
        tid: Long = 1001,
        page: Int = 1,
        posts: Int = 3,
        content: String = "正文",
    ) = TopicPage(
        header = TopicHeader(tid = tid, subject = "标题", replies = 2, locked = 0),
        posts = (0 until posts).map {
            TopicPost(pid = 1000L + it, tid = tid, authorid = 1, lou = it, content = content)
        },
        users = mapOf(1L to NgaUser(uid = 1, username = "u")),
        totalRows = 3,
        page = page,
        rowsPage = 20,
        forumName = "测试版",
    )

    @Test
    fun `存入后原样读回`() = runBlocking {
        val p = page()
        repo.save(tid = 1001, page = p, viewMode = TopicReadViewMode.NORMAL, uid = 7)

        val hit = repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 7)
        assertNotNull(hit)
        assertEquals("标题", hit!!.header?.subject)
        assertEquals(3, hit.posts.size)
        assertEquals("测试版", hit.forumName)
        assertEquals(3, hit.totalRows)
    }

    @Test
    fun `过期即未命中并清掉该行`() = runBlocking {
        val now = 1_000_000L
        repo.save(tid = 1001, page = page(), viewMode = TopicReadViewMode.NORMAL, now = now)

        // 2 分钟 TTL：临界内命中，超出未命中
        assertNotNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, now = now + 119_000))
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, now = now + 121_000))
        // 过期行被顺手删掉，不是只跳过
        assertNull(db.topicReadCacheDao().find(1001, 1, "normal", "", 0))
    }

    @Test
    fun `不同视图互不可见`() = runBlocking {
        repo.save(1001, page(), TopicReadViewMode.NORMAL, uid = 7)
        assertNull(repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7))
        assertNull(repo.load(1001, 1, TopicReadViewMode.REVERSE, uid = 7))

        repo.save(1001, page(posts = 1), TopicReadViewMode.AUTHOR, uid = 7)
        assertEquals(3, repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 7)!!.posts.size)
        assertEquals(1, repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7)!!.posts.size)
    }

    @Test
    fun `账号隔离_未登录写0读不到他人缓存`() = runBlocking {
        repo.save(1001, page(), TopicReadViewMode.NORMAL, uid = 111)
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 0))
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 222))
        assertNotNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 111))
    }

    @Test
    fun `匿名视图按anonKey隔离`() = runBlocking {
        repo.save(1001, page(), TopicReadViewMode.ANON, anonKey = "aabb", uid = 7)
        assertNull(repo.load(1001, 1, TopicReadViewMode.ANON, anonKey = "ccdd", uid = 7))
        assertNotNull(repo.load(1001, 1, TopicReadViewMode.ANON, anonKey = "aabb", uid = 7))
    }

    @Test
    fun `flags位可原样读回`() = runBlocking {
        val flags = TopicReadFlags.LOCKED or TopicReadFlags.HIDDEN_FLOOR
        repo.save(1001, page(), TopicReadViewMode.NORMAL, uid = 7, flags = flags)
        assertEquals(flags, repo.flags(1001, 1, TopicReadViewMode.NORMAL, uid = 7))
        assertNull(repo.load(1001, 2, TopicReadViewMode.NORMAL, uid = 7))
        assertEquals(0, repo.flags(1001, 2, TopicReadViewMode.NORMAL, uid = 7))
    }

    @Test
    fun `flags能识别缺楼层与锁帖`() = runBlocking {
        // 本页应有 20 层（totalRows=100 / rowsPage=20）但只回 3 层 → hiddenFloor
        val missing = TopicReadFlags.of(page().copy(totalRows = 100), canReply = true)
        assertTrue(missing and TopicReadFlags.HIDDEN_FLOOR != 0)
        assertTrue(missing and TopicReadFlags.CAN_REPLY != 0)
        assertFalse(missing and TopicReadFlags.LOCKED != 0)

        val lockedPage = page().let { it.copy(header = it.header!!.copy(locked = 1)) }
        assertTrue(TopicReadFlags.of(lockedPage) and TopicReadFlags.LOCKED != 0)
    }

    @Test
    fun `只看TA视图按目标作者隔离`() = runBlocking {
        // 5.4「只看 TA」：同一主题、同一页，不同目标用户的楼层集合完全不同，不能共用一条缓存
        repo.save(1001, page(posts = 2), TopicReadViewMode.AUTHOR, uid = 7, authorId = 11)
        repo.save(1001, page(posts = 1), TopicReadViewMode.AUTHOR, uid = 7, authorId = 22)

        assertEquals(2, repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7, authorId = 11)!!.posts.size)
        assertEquals(1, repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7, authorId = 22)!!.posts.size)
        // 没写过的作者、以及不带作者维度的 AUTHOR 视图都读不到
        assertNull(repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7, authorId = 33))
        assertNull(repo.load(1001, 1, TopicReadViewMode.AUTHOR, uid = 7))
        // 物理键把作者编进 view_mode（不新增列，见 TopicReadCacheRepository 注释）
        assertNotNull(db.topicReadCacheDao().find(1001, 1, "author#11", "", 7))
    }

    @Test
    fun `按tid整组失效`() = runBlocking {
        repo.save(1001, page(page = 1), TopicReadViewMode.NORMAL, uid = 7)
        repo.save(1001, page(page = 2), TopicReadViewMode.NORMAL, uid = 7)
        repo.save(2002, page(tid = 2002), TopicReadViewMode.NORMAL, uid = 7)

        repo.invalidateTopic(1001)
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 7))
        assertNull(repo.load(1001, 2, TopicReadViewMode.NORMAL, uid = 7))
        assertNotNull(repo.load(2002, 1, TopicReadViewMode.NORMAL, uid = 7))
    }

    @Test
    fun `超大payload不写缓存`() = runBlocking {
        val huge = page(content = "字".repeat(TopicReadCacheRepository.MAX_PAYLOAD_BYTES / 2))
        repo.save(1001, huge, TopicReadViewMode.NORMAL, uid = 7)
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 7))
    }

    @Test
    fun `清空只影响正文缓存表`() = runBlocking {
        repo.save(1001, page(), TopicReadViewMode.NORMAL, uid = 7)
        repo.clearAll()
        assertNull(repo.load(1001, 1, TopicReadViewMode.NORMAL, uid = 7))
    }
}
