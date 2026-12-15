/*
 * 私信 VM 单测（9.5–9.7）：
 * 列表「下一页空=到底」保留原页、新建校验与成功回第 1 页；
 * 阅读系统会话判定与回复禁用、回复成功刷新、退出/删除回调、del_topic 权限错误透传。
 */

package com.nga.next.viewmodel

import com.nga.next.data.MessageRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.MessageBlockedUser
import com.nga.webapi.model.MessageEntry
import com.nga.webapi.model.MessageParticipant
import com.nga.webapi.model.MessageThread
import com.nga.webapi.model.MessageThreadDetail
import com.nga.webapi.model.MessageThreadPage
import com.nga.webapi.model.MessageUserCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MessageViewModelsTest {

    @get:Rule
    val rule = MainDispatcherRule()

    private class FakeMessageRepository : MessageRepository {
        var listPages: Map<Int, List<MessageThread>> = emptyMap()
        var nextRead: MessageThreadDetail = MessageThreadDetail(emptyList(), "", 0, emptyMap())
        var replyError: Exception? = null
        var deleteError: Exception? = null

        val listCalls = mutableListOf<Int>()
        val readCalls = mutableListOf<Pair<Long, Int>>()
        val newCalls = mutableListOf<Triple<String, String, String>>()
        val replyCalls = mutableListOf<Pair<Long, String>>()
        val leaveCalls = mutableListOf<Pair<Long, Long>>()
        val deleteCalls = mutableListOf<Long>()
        val blockAddCalls = mutableListOf<List<Long>>()
        val blockRemoveCalls = mutableListOf<List<Long>>()
        var blockNext: List<MessageBlockedUser> = emptyList()
        var blockRemoveError: Exception? = null
        var left = false

        override suspend fun list(page: Int): MessageThreadPage {
            listCalls += page
            return MessageThreadPage(
                threads = listPages[page] ?: emptyList(),
                currentPage = page,
                rowsPerPage = 10,
            )
        }

        override suspend fun read(mid: Long, page: Int): MessageThreadDetail {
            readCalls += mid to page
            return nextRead
        }

        override suspend fun new(subject: String, content: String, to: String): String {
            newCalls += Triple(subject, content, to)
            return "操作成功"
        }

        override suspend fun reply(mid: Long, content: String): String {
            replyCalls += mid to content
            replyError?.let { throw it }
            return "操作成功"
        }

        override suspend fun leaveThread(mid: Long, selfUid: Long): String {
            leaveCalls += mid to selfUid
            return "操作成功"
        }

        override suspend fun deleteThread(mid: Long): String {
            deleteCalls += mid
            deleteError?.let { throw it }
            return "操作成功"
        }

        override suspend fun blockList(): List<MessageBlockedUser> = blockNext

        override suspend fun blockAdd(uids: List<Long>): String {
            blockAddCalls += uids
            return "操作成功"
        }

        override suspend fun blockRemove(uids: List<Long>): String {
            blockRemoveCalls += uids
            blockRemoveError?.let { throw it }
            return "操作成功"
        }
    }

    private fun thread(mid: Long, lastModify: Long, from: Long = 63137267L) = MessageThread(
        mid = mid,
        subject = "会话$mid",
        bit = 1,
        posts = 2,
        time = 1_700_000_000,
        lastModify = lastModify,
        from = from,
        fromUsername = "发起人",
        lastFrom = from,
        lastFromUsername = "最后发言人",
        participants = listOf(MessageParticipant(from, "发起人")),
    )

    // ---------- 列表 ----------

    @Test
    fun `list requires login when guest`() = runTest {
        // 服务端对游客返回错误，这里直接验证 Error 态映射（list 403 → NotLoggedIn）
        val repo = FakeMessageRepository()
        val failing = object : MessageRepository by repo {
            override suspend fun list(page: Int): MessageThreadPage =
                throw NgaApiException.NotLoggedIn("请先登录")
        }
        val vm = MessageListViewModel(failing)
        advanceUntilIdle()
        val s = vm.uiState.value as MessageListUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `next page empty keeps current page and hints`() = runTest {
        val repo = FakeMessageRepository()
        repo.listPages = mapOf(1 to listOf(thread(1, 2_000), thread(2, 1_000)))
        val vm = MessageListViewModel(repo)
        advanceUntilIdle()

        vm.nextPage()
        advanceUntilIdle()

        assertEquals(2, repo.listCalls.size) // 1 + 探测第 2 页
        assertEquals("没有更早的会话了", vm.message.value)
        val s = vm.uiState.value as MessageListUiState.Loaded
        assertEquals(1, s.page) // 保留原页
        assertEquals(2, s.threads.size)
        assertFalse(s.loadingMore)
    }

    @Test
    fun `next page advances on non-empty result`() = runTest {
        val repo = FakeMessageRepository()
        repo.listPages = mapOf(1 to listOf(thread(1, 2_000)), 2 to listOf(thread(3, 500)))
        val vm = MessageListViewModel(repo)
        advanceUntilIdle()

        vm.nextPage()
        advanceUntilIdle()

        val s = vm.uiState.value as MessageListUiState.Loaded
        assertEquals(2, s.page)
        assertEquals(1, s.threads.size)
        assertEquals(3L, s.threads[0].mid)
    }

    @Test
    fun `create validates before calling api`() = runTest {
        val repo = FakeMessageRepository()
        val vm = MessageListViewModel(repo)
        advanceUntilIdle()

        vm.create(subject = "", content = "正文", to = "39841854")
        advanceUntilIdle()
        assertTrue(repo.newCalls.isEmpty())
        assertEquals("标题需为 1–65 字符", vm.message.value)

        vm.create(subject = "标题", content = "正文", to = "")
        advanceUntilIdle()
        assertTrue(repo.newCalls.isEmpty())
        assertEquals("请填写收件人（UID 或用户名，多个用逗号分隔）", vm.message.value)
    }

    @Test
    fun `create success reloads page 1`() = runTest {
        val repo = FakeMessageRepository()
        repo.listPages = mapOf(1 to listOf(thread(9, 3_000)))
        val vm = MessageListViewModel(repo)
        advanceUntilIdle()

        vm.create(subject = "标题", content = "正文", to = "39841854")
        advanceUntilIdle()

        assertEquals(listOf(Triple("标题", "正文", "39841854")), repo.newCalls)
        // init(1) + 成功后回到第 1 页
        assertEquals(listOf(1, 1), repo.listCalls)
        assertEquals("已发送（普通账号每天限发 1 个新对话）", vm.message.value)
        val s = vm.uiState.value as MessageListUiState.Loaded
        assertEquals(1, s.page)
    }

    // ---------- 阅读页 ----------

    private fun detail(
        vararg entries: MessageEntry,
        users: Map<String, MessageUserCard> = emptyMap(),
        nextPage: String = "",
    ) = MessageThreadDetail(messages = entries.toList(), nextPage = nextPage, subjectBit = 0, users = users)

    private fun entry(id: Long, from: Long, time: Long, content: String) = MessageEntry(
        id = id, from = from, time = time, subject = "标题", content = content, bit = 0,
        participants = emptyList(),
    )

    private fun vmFor(repo: FakeMessageRepository, selfUid: Long? = 39841854L, onLeft: () -> Unit = {}) =
        MessageThreadViewModel(repo, mid = 5848173, selfUidProvider = { selfUid }, onLeft = onLeft)

    @Test
    fun `thread loads messages and detects system session`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(
            entry(1, 0, 1_000, "你完成了任务"),
            users = mapOf("0" to MessageUserCard(0, "#SYSTEM#", null, -1, 39, "系统账号")),
        )
        val vm = vmFor(repo)
        advanceUntilIdle()

        val s = vm.uiState.value as MessageThreadUiState.Loaded
        assertTrue(s.isSystemSession)
        assertEquals(1, s.messages.size)
        assertEquals("", s.nextPage)
    }

    @Test
    fun `reply blocked on system session without api call`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(
            entry(1, 0, 1_000, "系统"),
            users = mapOf("0" to MessageUserCard(0, "#SYSTEM#", null, -1, 39, "系统账号")),
        )
        val vm = vmFor(repo)
        advanceUntilIdle()

        vm.reply("试试")
        advanceUntilIdle()

        assertTrue(repo.replyCalls.isEmpty())
        assertEquals("系统会话不支持回复", vm.message.value)
    }

    @Test
    fun `reply success reloads current page`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(
            entry(1, 63137267, 1_000, "你好"),
            users = mapOf("63137267" to MessageUserCard(63137267, "bot", null, null, null, null)),
        )
        val vm = vmFor(repo)
        advanceUntilIdle()

        vm.reply("收到")
        advanceUntilIdle()

        assertEquals(listOf(5848173L to "收到"), repo.replyCalls)
        assertEquals(listOf(5848173L to 1, 5848173L to 1), repo.readCalls) // init + 刷新当前页
        assertEquals("操作成功", vm.message.value)
    }

    @Test
    fun `leave uses self uid and notifies host`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(entry(1, 63137267, 1_000, "你好"))
        var left = false
        val vm = vmFor(repo, onLeft = { left = true })
        advanceUntilIdle()

        vm.leave()
        advanceUntilIdle()

        assertEquals(listOf(5848173L to 39841854L), repo.leaveCalls)
        assertEquals("已退出会话", vm.message.value)
        assertTrue(left)
    }

    @Test
    fun `delete permission error surfaces and host stays`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(entry(1, 63137267, 1_000, "你好"))
        repo.deleteError = NgaApiException.ApiError(httpCode = null, code = -1, detail = "权限不够")
        var left = false
        val vm = vmFor(repo, onLeft = { left = true })
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        assertEquals(listOf(5848173L), repo.deleteCalls)
        assertEquals("权限不够", vm.message.value)
        assertFalse(left) // 失败不返回列表
    }

    @Test
    fun `next page requires numeric nextPage`() = runTest {
        val repo = FakeMessageRepository()
        repo.nextRead = detail(entry(1, 63137267, 1_000, "你好")) // nextPage 空串 = 到底
        val vm = vmFor(repo)
        advanceUntilIdle()

        vm.nextPage()
        advanceUntilIdle()

        assertTrue(repo.readCalls.size == 1) // 只有 init 的那一次
        assertEquals("已经到底了", vm.message.value)
    }

    // ---------- 黑名单（9.8 / 2.6） ----------

    @Test
    fun `blacklist loads list and add accepts uid or username`() = runTest {
        val repo = FakeMessageRepository()
        repo.blockNext = listOf(
            MessageBlockedUser(63137267, "少前涩图bot", null),
            MessageBlockedUser(25020670, "银之石", null),
        )
        val vm = MessageBlacklistViewModel(repo, resolveUidByUsername = { if (it == "某人") 99L else 0L })
        advanceUntilIdle()

        val s = vm.uiState.value as MessageBlacklistUiState.Loaded
        assertEquals(2, s.users.size)

        // 纯数字按 UID 直用，不走反查
        vm.add("123")
        advanceUntilIdle()
        assertEquals(listOf(listOf(123L)), repo.blockAddCalls)
        assertEquals("已加入黑名单", vm.message.value)

        // 用户名走反查（9.4 口径）
        vm.add("某人")
        advanceUntilIdle()
        assertEquals(listOf(listOf(123L), listOf(99L)), repo.blockAddCalls)

        // 反查失败（0）给业务错误文案，不发 add_block
        vm.add("不存在")
        advanceUntilIdle()
        assertEquals(2, repo.blockAddCalls.size)
        assertEquals("未找到该用户名对应的 UID", vm.message.value)

        // 空输入不请求
        vm.add("  ")
        advanceUntilIdle()
        assertEquals(2, repo.blockAddCalls.size)
    }

    @Test
    fun `blacklist remove reloads and error surfaces`() = runTest {
        val repo = FakeMessageRepository()
        repo.blockNext = listOf(MessageBlockedUser(63137267, "少前涩图bot", null))
        val vm = MessageBlacklistViewModel(repo, resolveUidByUsername = { 0L })
        advanceUntilIdle()

        // 移除成功后模拟服务端状态变化（§9：list_block 即时反映）
        repo.blockNext = emptyList()
        vm.remove(63137267)
        advanceUntilIdle()

        assertEquals(listOf(listOf(63137267L)), repo.blockRemoveCalls)
        assertEquals("已移出黑名单", vm.message.value)
        assertTrue((vm.uiState.value as MessageBlacklistUiState.Loaded).users.isEmpty())

        // 失败透传且不重拉成功态
        repo.blockRemoveError = NgaApiException.ApiError(null, -1, "权限不够")
        vm.remove(63137267)
        advanceUntilIdle()
        assertEquals("权限不够", vm.message.value)
    }
}
