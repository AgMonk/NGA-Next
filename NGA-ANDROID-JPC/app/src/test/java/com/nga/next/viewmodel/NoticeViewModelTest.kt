/*
 * NoticeViewModel 单测（9.1–9.4，§9.21/§9.24 口径）：
 * 水位过滤（time <= 水位不展示）、清空推进水位（空信箱不推进、不归零）、
 * 清空远程失败仍推进本地水位并透传文案、未登录门控、9.4 开关 pid=0 主题级。
 */

package com.nga.next.viewmodel

import com.nga.next.data.NoticeRepository
import com.nga.next.mmkv.NoticeWatermarkStore
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

    private class FakeNoticeRepository : NoticeRepository {
        var next: NoticeBox = NoticeBox()
        var clearError: Exception? = null
        val getAllCalls = mutableListOf<Int>()
        val clearCalls = mutableListOf<Int>()
        val setNoticeCalls = mutableListOf<Triple<Long, Long, Boolean>>()

        override suspend fun getAll(): NoticeBox {
            getAllCalls += 1
            return next
        }

        override suspend fun clearRemote(): String {
            clearCalls += 1
            clearError?.let { throw it }
            return "操作成功"
        }

        override suspend fun setPostNotice(tid: Long, pid: Long, noHint: Boolean): String {
            setNoticeCalls += Triple(tid, pid, noHint)
            return "操作成功"
        }
    }

    private fun item(type: Int, time: Long, tid: Long = 48090001L, pid: Long = 0L) = NoticeItem(
        type = type,
        fid = 650,
        uid = 39841854,
        actorName = "某人",
        actorRef = "UID:39841854",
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
        val wm = FakeWatermark(mapOf(39841854L to 1000L))
        val vm = NoticeViewModel(repo, wm, { 39841854L })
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
    fun `clear local advances watermark to max time and filters list`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1000), item(type = 1, time = 2000)))
        val wm = FakeWatermark()
        val vm = NoticeViewModel(repo, wm, { 39841854L })
        advanceUntilIdle()

        vm.clearAll(remote = false)
        advanceUntilIdle()

        // 水位 = 清空瞬间最大时间戳（2000），且只清本地不发 del（§9.24.1）
        assertEquals(listOf(39841854L to 2000L), wm.advances)
        assertTrue(repo.clearCalls.isEmpty())
        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(s.box.reply.isEmpty())
        assertEquals(2000L, s.watermark)
    }

    @Test
    fun `clear remote failure still advances local watermark and surfaces message`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1500)))
        repo.clearError = NgaApiException.ApiError(httpCode = null, code = -1, detail = "服务开小差了")
        val wm = FakeWatermark()
        val vm = NoticeViewModel(repo, wm, { 39841854L })
        advanceUntilIdle()

        vm.clearAll(remote = true)
        advanceUntilIdle()

        assertEquals(1, repo.clearCalls.size)
        // 远程失败不阻断本地清空意图（§9.24.2：报错透传，水位照推进）
        assertEquals(listOf(39841854L to 1500L), wm.advances)
        assertTrue(vm.message.value!!.contains("远程清空失败"))
        val s = vm.uiState.value as NoticeUiState.Loaded
        assertTrue(s.box.reply.isEmpty())
    }

    @Test
    fun `empty box does not reset watermark`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox()
        val wm = FakeWatermark(mapOf(39841854L to 900L))
        val vm = NoticeViewModel(repo, wm, { 39841854L })
        advanceUntilIdle()

        vm.clearAll(remote = false)
        advanceUntilIdle()

        // §9.24.1：无消息可清时水位保持原值（归零会让旧消息重新冒出）
        assertTrue(wm.advances.isEmpty())
        assertEquals(900L, wm.store[39841854L])
        assertEquals("当前没有可清空的提醒", vm.message.value)
    }

    @Test
    fun `requires login when uid missing`() = runTest {
        val vm = NoticeViewModel(FakeNoticeRepository(), FakeWatermark(), { null })
        advanceUntilIdle()
        val s = vm.uiState.value as NoticeUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `toggle post notice posts tid-level pid 0`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(reply = listOf(item(type = 1, time = 1000, tid = 48090001)))
        val vm = NoticeViewModel(repo, FakeWatermark(), { 39841854L })
        advanceUntilIdle()

        vm.togglePostNotice(item(type = 1, time = 1000, tid = 48090001), noHint = true)
        advanceUntilIdle()

        // 回复类条目的 field 7 是对方的 pid，不能拿来关提醒——一律 pid=0 主题级
        assertEquals(listOf(Triple(48090001L, 0L, true)), repo.setNoticeCalls)
        assertEquals("已关闭该主题的回复提醒", vm.message.value)

        vm.togglePostNotice(item(type = 17, time = 1000, tid = 48090001), noHint = false)
        advanceUntilIdle()
        assertEquals(Triple(48090001L, 0L, false), repo.setNoticeCalls.last())
        assertEquals(2, repo.setNoticeCalls.size)
    }

    @Test
    fun `toggle post notice without tid shows hint and does not call api`() = runTest {
        val repo = FakeNoticeRepository()
        repo.next = NoticeBox(system = listOf(item(type = 9, time = 1000, tid = 0)))
        val vm = NoticeViewModel(repo, FakeWatermark(), { 39841854L })
        advanceUntilIdle()

        vm.togglePostNotice(item(type = 9, time = 1000, tid = 0), noHint = true)
        advanceUntilIdle()

        assertTrue(repo.setNoticeCalls.isEmpty())
        assertEquals("该提醒没有关联的主题，无法设置", vm.message.value)
    }
}
