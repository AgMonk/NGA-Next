/*
 * NoticeViewModel 单测（9.1–9.3 + 本地未读，§9.21/§9.24 口径）：
 * 水位过滤（time <= 水位不展示）、清空推进水位（空信箱不推进、不归零）并清掉本地已读记录、
 * 清空远程失败仍推进本地水位并透传文案、未登录门控；
 * 本地未读（§9.21.1）：已读表加载 / 标单条已读 / 全部已读 / 幂等与上限裁剪。
 */

package com.nga.next.viewmodel

import com.nga.next.data.NoticeRepository
import com.nga.next.data.noticeKey
import com.nga.next.data.mergeNoticeBox
import com.nga.next.mmkv.NOTICE_MAX_READ_KEYS
import com.nga.next.mmkv.NoticeCacheStore
import com.nga.next.mmkv.NoticeReadStore
import com.nga.next.mmkv.NoticeWatermarkStore
import com.nga.next.mmkv.trimNoticeReadMap
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeViewModelTest {

    @get:Rule
    val rule = MainDispatcherRule()

    private class FakeWatermark(
        initial: Map<Long, Long> = emptyMap(),
    ) : NoticeWatermarkStore {
        val store = initial.toMutableMap()
        val advances = mutableListOf<Pair<Long, Long>>()
        override fun get(uid: Long): Long = store[uid] ?: 0L
        override fun advance(uid: Long, maxTime: Long) {
            advances += uid to maxTime
            val cur = store[uid] ?: 0L
            if (maxTime > cur) store[uid] = maxTime
        }
    }

    private class FakeNoticeCache(
        initial: Map<Long, NoticeBox> = emptyMap(),
    ) : NoticeCacheStore {
        val store = initial.toMutableMap()
        val cleared = mutableListOf<Long>()
        override fun load(uid: Long): NoticeBox = store[uid] ?: NoticeBox()
        override fun merge(uid: Long, fetched: NoticeBox): NoticeBox {
            val merged = mergeNoticeBox(store[uid] ?: NoticeBox(), fetched)
            store[uid] = merged
            return merged
        }
        override fun clear(uid: Long) {
            cleared += uid
            store.remove(uid)
        }
    }

    private class FakeNoticeReadStore(
        initial: Map<Long, Map<String, Long>> = emptyMap(),
    ) : NoticeReadStore {
        val saved = initial.mapValues { it.value.toMutableMap() }.toMutableMap()
        val cleared = mutableListOf<Long>()
        override fun load(uid: Long): Map<String, Long> = saved[uid]?.toMap() ?: emptyMap()
        override fun save(uid: Long, read: Map<String, Long>) {
            saved[uid] = trimNoticeReadMap(read).toMutableMap()
        }
        override fun clear(uid: Long) {
            cleared += uid
            saved.remove(uid)
        }
    }

    private class FakeNoticeRepository : NoticeRepository {
        var next: NoticeBox = NoticeBox()
        var clearError: Exception? = null
        val getAllCalls = mutableListOf<Int>()
        val clearCalls = mutableListOf<Int>()

        override suspend fun getAll(): NoticeBox {
            getAllCalls += 1
            return next
        }

        override suspend fun clearRemote(): String {
            clearCalls += 1
            clearError?.let { throw it }
            return "操作成功"
        }
    }

    private fun item(type: Int, time: Long, tid: Long = 48090001L, pid: Long = 0L) = NoticeItem(
        type = type,
        fid = 650,
        uid = 10000001,
        actorName = "某人",
        actorRef = "UID:10000001",
        subject = "标题",
        tid = tid,
        pid = pid,
        relatedPid = 0,
        time = time,
        floor = 0,
        reason = "",
        category = "",
    )

    @Test
    fun `loads inbox filtered by persisted watermark`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(
            reply = listOf(item(type = 1, time = 900), item(type = 2, time = 1100)),
            message = listOf(item(type = 13, time = 800)),
            system = listOf(item(type = 17, time = 1200)),
        )
        val wm = FakeWatermark(mapOf(10000001L to 1000L))
        val vm = NoticeViewModel(repo, wm, FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L })
        advanceUntilIdle()

        val s = vm.uiState.value as NoticeUiState.Loaded
        assertEquals(1000L, s.watermark)
        // time <= 水位（800/900）被滤除；1100/1200 展示（§9.24.1）
        assertEquals(1, s.box.reply.size)
        assertEquals(1100L, s.box.reply[0].time)
        assertTrue(s.box.message.isEmpty())
        assertEquals(1, s.box.system.size)
    }

    @Test
    fun `reload merges fetched data with existing cache`() = runTest {
        val repo = FakeNoticeRepository()
        val cache = FakeNoticeCache()
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1000)))
        val vm = NoticeViewModel(repo, FakeWatermark(), cache, FakeNoticeReadStore(), { 10000001L })
        advanceUntilIdle()

        // 第二次查询只返回新条目：已有旧条目应保留并与新条目合并。
        repo.next = NoticeBox(reply = listOf(item(type = 2, time = 2000)))
        vm.reload()
        advanceUntilIdle()

        val s = vm.uiState.value as NoticeUiState.Loaded
        assertEquals(listOf(2000L, 1000L), s.box.reply.map { it.time })
        assertEquals(2, cache.store[10000001L]?.reply?.size)
    }

    @Test
    fun `loads persisted read keys so previously read items are not unread`() = runTest {
        val repo = FakeNoticeRepository()
        val read = item(type = 1, time = 1000)
        val unread = item(type = 2, time = 2000)
        repo.next = NoticeBox(reply = listOf(read, unread))
        val store = FakeNoticeReadStore(mapOf(10000001L to mapOf(noticeKey(read) to 1000L)))
        val vm = NoticeViewModel(repo, FakeWatermark(), FakeNoticeCache(), store, { 10000001L })
        advanceUntilIdle()

        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(noticeKey(read) in s.readKeys)
        assertFalse(noticeKey(unread) in s.readKeys)
    }

    @Test
    fun `mark read persists key and updates ui state`() = runTest {
        val repo = FakeNoticeRepository()
        val target = item(type = 1, time = 1800)
        repo.next = NoticeBox(reply = listOf(target))
        val store = FakeNoticeReadStore()
        val vm = NoticeViewModel(repo, FakeWatermark(), FakeNoticeCache(), store, { 10000001L })
        advanceUntilIdle()

        vm.markRead(target)
        // 重复标记幂等
        vm.markRead(target)

        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(noticeKey(target) in s.readKeys)
        assertEquals(mapOf(noticeKey(target) to 1800L), store.saved[10000001L])
        // 持久化后重新进入（新 VM）仍是已读
        val vm2 = NoticeViewModel(repo, FakeWatermark(), FakeNoticeCache(), store, { 10000001L })
        advanceUntilIdle()
        assertTrue(noticeKey(target) in (vm2.uiState.value as NoticeUiState.Loaded).readKeys)
    }

    @Test
    fun `mark read cancels notification only when all notices become read`() = runTest {
        val repo = FakeNoticeRepository()
        val first = item(type = 1, time = 1000)
        val second = item(type = 2, time = 2000)
        repo.next = NoticeBox(reply = listOf(first, second))
        var cancels = 0
        val vm = NoticeViewModel(
            repo, FakeWatermark(), FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L },
            onAllRead = { cancels++ },
        )
        advanceUntilIdle()

        vm.markRead(first)
        assertEquals(0, cancels)
        // 重复点击已读不应重复触发取消
        vm.markRead(first)
        assertEquals(0, cancels)

        vm.markRead(second)
        assertEquals(1, cancels)
    }

    @Test
    fun `mark all read cancels notification`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(
            reply = listOf(item(type = 1, time = 1000)),
            system = listOf(item(type = 17, time = 2000)),
        )
        var cancels = 0
        val vm = NoticeViewModel(
            repo, FakeWatermark(), FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L },
            onAllRead = { cancels++ },
        )
        advanceUntilIdle()

        vm.markAllRead()
        assertEquals(1, cancels)

        // 已全部已读时再次点击不产生状态变化，也不重复取消
        vm.consumeMessage()
        vm.markAllRead()
        assertEquals(1, cancels)
    }

    @Test
    fun `loading an already all-read inbox cancels stale notification`() = runTest {
        val repo = FakeNoticeRepository()
        val read = item(type = 1, time = 1000)
        repo.next = NoticeBox(reply = listOf(read))
        val store = FakeNoticeReadStore(mapOf(10000001L to mapOf(noticeKey(read) to 1000L)))
        var cancels = 0
        NoticeViewModel(
            repo, FakeWatermark(), FakeNoticeCache(), store, { 10000001L },
            onAllRead = { cancels++ },
        )
        advanceUntilIdle()

        assertEquals(1, cancels)
    }

    @Test
    fun `mark all read marks every visible notice`() = runTest {
        val repo = FakeNoticeRepository()
        val a = item(type = 1, time = 1000)
        val b = item(type = 13, time = 2000)
        val c = item(type = 17, time = 3000)
        repo.next = NoticeBox(reply = listOf(a), message = listOf(b), system = listOf(c))
        val store = FakeNoticeReadStore()
        val vm = NoticeViewModel(repo, FakeWatermark(), FakeNoticeCache(), store, { 10000001L })
        advanceUntilIdle()

        vm.markAllRead()
        advanceUntilIdle()

        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue((s.box.reply + s.box.message + s.box.system).all { noticeKey(it) in s.readKeys })
        assertEquals(3, store.saved[10000001L]?.size)
        assertEquals("已全部标为已读", vm.message.value)

        vm.consumeMessage()
        vm.markAllRead()
        assertEquals("当前没有未读提醒", vm.message.value)
    }

    @Test
    fun `clear local advances watermark and clears read records`() = runTest {
        val repo = FakeNoticeRepository()
        val target = item(type = 1, time = 2000)
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1000), target))
        val wm = FakeWatermark()
        val cache = FakeNoticeCache()
        val store = FakeNoticeReadStore()
        var cancels = 0
        val vm = NoticeViewModel(
            repo, wm, cache, store, { 10000001L },
            onAllRead = { cancels++ },
        )
        advanceUntilIdle()
        vm.markRead(target)

        vm.clearAll(remote = false)
        advanceUntilIdle()

        // 水位 = 清空瞬间最大时间戳（2000），且只清本地不发 del（§9.24.1）
        assertEquals(listOf(10000001L to 2000L), wm.advances)
        assertTrue(repo.clearCalls.isEmpty())
        // 本地缓存与已读记录随清空一并清掉
        assertEquals(listOf(10000001L), cache.cleared)
        assertTrue(cache.store.isEmpty())
        assertEquals(listOf(10000001L), store.cleared)
        assertTrue(store.saved.isEmpty())
        assertEquals(1, cancels)
        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(s.box.reply.isEmpty())
        assertEquals(2000L, s.watermark)
        assertTrue(s.readKeys.isEmpty())
    }

    
    @Test
    fun `clear remote failure still advances local watermark and surfaces message`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1500)))
        repo.clearError = NgaApiException.ApiError(httpCode = null, code = -1, detail = "服务开小差了")
        val wm = FakeWatermark()
        val vm = NoticeViewModel(repo, wm, FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L })
        advanceUntilIdle()

        vm.clearAll(remote = true)
        advanceUntilIdle()

        assertEquals(1, repo.clearCalls.size)
        // 远程失败不阻断本地清空意图（§9.24.2：报错透传，水位照推进）
        assertEquals(listOf(10000001L to 1500L), wm.advances)
        assertTrue(vm.message.value!!.contains("远程清空失败"))
        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(s.box.reply.isEmpty())
    }

    @Test
    fun `empty box does not reset watermark`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox()
        val wm = FakeWatermark(mapOf(10000001L to 900L))
        val vm = NoticeViewModel(repo, wm, FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L })
        advanceUntilIdle()

        vm.clearAll(remote = false)
        advanceUntilIdle()

        // §9.24.1：无消息可清时水位保持原值（归零会让旧消息重新冒出）
        assertTrue(wm.advances.isEmpty())
        assertEquals(900L, wm.store[10000001L])
        assertEquals("当前没有可清空的提醒", vm.message.value)
    }

    @Test
    fun `onOpen skips duplicate initial load and refreshes on later open`() = runTest {
        val repo = FakeNoticeRepository()
        val vm = NoticeViewModel(repo, FakeWatermark(), FakeNoticeCache(), FakeNoticeReadStore(), { 10000001L })

        // 首次进入时 init 已在 Loading，onOpen 不重复发起请求
        vm.onOpen()
        advanceUntilIdle()
        assertEquals(1, repo.getAllCalls.size)

        // 再次打开提醒页（VM 复用已 Loaded 状态）应重新查询一次
        vm.onOpen()
        advanceUntilIdle()
        assertEquals(2, repo.getAllCalls.size)
    }

    @Test
    fun `requires login when uid missing`() = runTest {
        val vm = NoticeViewModel(FakeNoticeRepository(), FakeWatermark(), FakeNoticeCache(), FakeNoticeReadStore(), { null })
        advanceUntilIdle()
        val s = vm.uiState.value as NoticeUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `trim read map keeps newest keys when exceeding cap`() {
        val read = (1..(NOTICE_MAX_READ_KEYS + 20)).associate { "k$it" to it.toLong() }
        val kept = trimNoticeReadMap(read)
        assertEquals(NOTICE_MAX_READ_KEYS, kept.size)
        // 保留权重最大（最新）的 500 条：k21..k520
        assertTrue("k520" in kept)
        assertTrue("k21" in kept)
        assertFalse("k20" in kept)
        assertFalse("k1" in kept)
    }
}

