package com.nga.next.viewmodel

import com.nga.webapi.api.InvisibleReason
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 速览楼层数据来源 fake：记录调用 pid，返回可替换的页结果。 */
private class FakeReadReply(
    var onPage: suspend (pid: Long) -> TopicPage = { topicPage() },
) {
    val calls = mutableListOf<Long>()

    suspend fun invoke(pid: Long): TopicPage {
        calls += pid
        return onPage(pid)
    }
}

private fun topicPage(posts: List<TopicPost> = emptyList()): TopicPage = TopicPage(
    header = null,
    posts = posts,
    users = emptyMap(),
    totalRows = posts.size,
    page = 1,
    rowsPage = 20,
)

private fun post(pid: Long, tid: Long = 42L, authorid: Long = 100L): TopicPost = TopicPost(
    pid = pid,
    tid = tid,
    authorid = authorid,
    subject = "楼层标题",
    content = "楼层正文",
)

/**
 * 需求 2：`ReplyPeekViewModel` 状态流转——open 单块加载、expandAbove 向上链式插入、
 * 同 pid 去重、非法 pid 拦截、retry 重载、失败路径错误文案 / 5.21 原因透出。
 *
 * 纯 JVM 单测，不接 Compose / 网络；`TopicReadApi` 是具体类没法 fake，这里用构造器里的
 * `readReply` lambda 接缝喂 fake。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReplyPeekViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `open 单块 loading 后成功回填`() = runTest(main.dispatcher) {
        val fake = FakeReadReply { pid -> topicPage(listOf(post(pid = pid))) }
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(100L)
        advanceUntilIdle()

        val state = vm.state.value!!
        assertEquals(1, state.blocks.size)
        val block = state.blocks.single()
        assertFalse(block.loading)
        assertEquals(100L, block.pid)
        assertNotNull(block.post)
        assertNull(block.error)
        assertNull(block.reason)
    }

    @Test
    fun `expandAbove 把新块插到当前块上方形成链式顺序`() = runTest(main.dispatcher) {
        val fake = FakeReadReply { pid -> topicPage(listOf(post(pid = pid))) }
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(100L)
        advanceUntilIdle()
        vm.expandAbove(aboveKey = 1L, pid = 200L)
        advanceUntilIdle()

        val state = vm.state.value!!
        assertEquals(listOf(200L, 100L), state.blocks.map { it.pid })
        assertEquals(2L, state.lastInsertedKey)
    }

    @Test
    fun `同 pid 去重不插入并定位到已有块`() = runTest(main.dispatcher) {
        val fake = FakeReadReply { pid -> topicPage(listOf(post(pid = pid))) }
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(100L)
        advanceUntilIdle()
        vm.expandAbove(aboveKey = 1L, pid = 100L)
        advanceUntilIdle()

        val state = vm.state.value!!
        assertEquals(1, state.blocks.size)
        assertEquals(1L, state.lastInsertedKey)
    }

    @Test
    fun `非法 pid 不发请求且不置状态`() = runTest(main.dispatcher) {
        val fake = FakeReadReply()
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(0L)
        vm.expandAbove(aboveKey = 1L, pid = 0L)
        advanceUntilIdle()

        assertNull(vm.state.value)
        assertTrue(fake.calls.isEmpty())
    }

    @Test
    fun `retry 在失败后重载成功`() = runTest(main.dispatcher) {
        var fail = true
        val fake = FakeReadReply { pid ->
            if (fail) throw IllegalStateException("网络超时") else topicPage(listOf(post(pid = pid)))
        }
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(100L)
        advanceUntilIdle()
        val first = vm.state.value!!.blocks.single()
        assertFalse(first.loading)
        assertNotNull(first.error)
        assertTrue(first.error!!.contains("网络超时"))
        assertNull(first.reason)

        fail = false
        vm.retry(first.key)
        advanceUntilIdle()

        val retried = vm.state.value!!.blocks.single()
        assertFalse(retried.loading)
        assertNotNull(retried.post)
        assertNull(retried.error)
    }

    @Test
    fun `读不到楼层透出不存在文案并带上 521 诊断原因`() = runTest(main.dispatcher) {
        val reason = InvisibleReason(code = 58, message = "此回复被锁定")
        val fake = FakeReadReply { topicPage() }
        val vm = ReplyPeekViewModel(
            readReply = fake::invoke,
            diagnosis = null,
            tid = 42L,
            explainOverride = { _, _, _ -> reason },
        )

        vm.open(100L)
        advanceUntilIdle()

        val block = vm.state.value!!.blocks.single()
        assertEquals("该楼层不存在、审核中或已删除", block.error)
        assertEquals(reason, block.reason)
    }

    @Test
    fun `open 同 pid 已在列表中不重复重置请求`() = runTest(main.dispatcher) {
        val fake = FakeReadReply { pid -> topicPage(listOf(post(pid = pid))) }
        val vm = ReplyPeekViewModel(readReply = fake::invoke, diagnosis = null, tid = 42L)

        vm.open(100L)
        advanceUntilIdle()
        val callsBefore = fake.calls.size

        vm.open(100L)
        advanceUntilIdle()

        assertEquals(callsBefore, fake.calls.size)
        assertEquals(1, vm.state.value!!.blocks.size)
    }

    @Test
    fun `诊断结论按 pid 缓存不重复探测`() = runTest(main.dispatcher) {
        var explainCalls = 0
        val fake = FakeReadReply { topicPage() }
        val vm = ReplyPeekViewModel(
            readReply = fake::invoke,
            diagnosis = null,
            tid = 42L,
            explainOverride = { _, _, _ ->
                explainCalls += 1
                InvisibleReason(code = 23, message = "只有作者或版主可以操作该楼")
            },
        )

        vm.open(100L)
        advanceUntilIdle()
        vm.retry(vm.state.value!!.blocks.single().key)
        advanceUntilIdle()

        assertEquals(1, explainCalls)
    }
}

/** 需求 2：顶栏标题纯函数。 */
class ReplyPeekTitleTest {

    @Test
    fun `正常标题拼固定后缀`() {
        assertEquals("主题A 内的讨论", peekScreenTitle("主题A", 42L))
    }

    @Test
    fun `空白标题回退主题 tid`() {
        assertEquals("主题 42 内的讨论", peekScreenTitle("   ", 42L))
        assertEquals("主题 7 内的讨论", peekScreenTitle("", 7L))
    }

    @Test
    fun `标题固定后缀为 内的讨论`() {
        assertTrue(peekScreenTitle("某主题", 1L).endsWith(" 内的讨论"))
    }
}
