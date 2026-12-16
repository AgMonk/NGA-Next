package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.UserRemark
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 用户备注 VM（§10–12）。钉住的口径：
 * ① 加载成功展示列表；权限不够 → unavailable 降级，普通失败给可读错误；
 * ② 添加/删除成功后重拉列表；空文本不发请求；失败保留已有列表、busy 防连点；
 * ③ 写操作遇权限不够同样降级 unavailable，不崩。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserRemarkViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun remark(rid: Long, text: String, pub: Boolean = false) =
        UserRemark(rid = rid, uid = 666, remark = text, pub = pub)

    private class Harness(
        val onLoad: suspend () -> List<UserRemark>,
        val onAdd: suspend (String, Boolean) -> String,
        val onDelete: suspend (Long) -> String,
    ) {
        var loadCalls = 0
        var addCalls = 0
        var deleteCalls = 0
        val addArgs = mutableListOf<Pair<String, Boolean>>()
        val deleteArgs = mutableListOf<Long>()

        val vm = UserRemarkViewModel(
            loadRemarks = { loadCalls++; onLoad() },
            addRemark = { text, pub -> addCalls++; addArgs += text to pub; onAdd(text, pub) },
            deleteRemark = { rid -> deleteCalls++; deleteArgs += rid; onDelete(rid) },
        )
    }

    @Test
    fun `load 成功展示列表`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { listOf(remark(1, "备注A"), remark(2, "备注B", pub = true)) },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { "操作成功" },
        )

        h.vm.load()
        advanceUntilIdle()

        val s = h.vm.state.value
        assertEquals(2, s.items.size)
        assertEquals("备注A", s.items[0].remark)
        assertTrue(s.items[1].pub)
        assertTrue(s.loaded)
        assertFalse(s.unavailable)
        assertNull(s.error)
        assertFalse(s.busy)
        assertEquals(1, h.loadCalls)
    }

    @Test
    fun `权限不够 unavailable 且 error 为降级文案`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { throw NgaApiException.ApiError(200, -1, "权限不够") },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { "操作成功" },
        )

        h.vm.load()
        advanceUntilIdle()

        val s = h.vm.state.value
        assertTrue(s.unavailable)
        assertEquals(UserRemarkViewModel.UNAVAILABLE_MESSAGE, s.error)
        assertTrue(s.items.isEmpty())
        assertFalse(s.busy)
    }

    @Test
    fun `一般失败 error 可读且保留空列表`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { throw IllegalStateException("timeout") },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { "操作成功" },
        )

        h.vm.load()
        advanceUntilIdle()

        val s = h.vm.state.value
        assertFalse(s.unavailable)
        assertEquals("timeout", s.error)
        assertTrue(s.items.isEmpty())
        assertFalse(s.busy)
    }

    @Test
    fun `add 成功后重拉列表且回执入 message`() = runTest(main.dispatcher) {
        var firstLoad = true
        val h = Harness(
            onLoad = { if (firstLoad) { firstLoad = false; listOf(remark(1, "备注A")) } else listOf(remark(1, "备注A"), remark(3, "备注C")) },
            onAdd = { _, _ -> "备注已添加" },
            onDelete = { "操作成功" },
        )

        h.vm.load()
        advanceUntilIdle()
        h.vm.add("新备注", pub = true)
        advanceUntilIdle()

        assertEquals(2, h.loadCalls)
        assertEquals(1, h.addCalls)
        assertEquals("新备注" to true, h.addArgs.first())
        assertEquals(2, h.vm.state.value.items.size)
        assertEquals("备注C", h.vm.state.value.items[1].remark)
        assertEquals("备注已添加", h.vm.message.value)
        assertFalse(h.vm.state.value.busy)
        // 成功后草稿清空
        assertEquals("", h.vm.state.value.draft)
    }

    @Test
    fun `add 空文本不发请求只提示`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { emptyList() },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { "操作成功" },
        )

        h.vm.add("   ")
        advanceUntilIdle()

        assertEquals(0, h.addCalls)
        assertEquals("备注内容不能为空", h.vm.message.value)
        assertTrue(h.vm.state.value.items.isEmpty())
    }

    @Test
    fun `add 失败保留原列表 error 可读且 busy 防连点`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { listOf(remark(1, "备注A")) },
            onAdd = { _, _ -> throw NgaApiException.ApiError(200, 2048, "2048:你必须绑定手机激活账号以进行此操作") },
            onDelete = { "操作成功" },
        )

        h.vm.load()
        advanceUntilIdle()
        h.vm.add("新备注")
        h.vm.add("再点一次") // 闸门：上一次还在失败流程里，直接忽略
        advanceUntilIdle()

        assertEquals(1, h.addCalls)
        val s = h.vm.state.value
        assertEquals(1, s.items.size)
        assertEquals("备注A", s.items[0].remark)
        assertEquals("你必须绑定手机激活账号以进行此操作", s.error)
        assertFalse(s.busy)
        assertFalse(s.unavailable)
    }

    @Test
    fun `add 权限不够降级 unavailable`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { emptyList() },
            onAdd = { _, _ -> throw NgaApiException.ApiError(200, -1, "权限不够") },
            onDelete = { "操作成功" },
        )

        h.vm.add("备注")
        advanceUntilIdle()

        val s = h.vm.state.value
        assertTrue(s.unavailable)
        assertEquals(UserRemarkViewModel.UNAVAILABLE_MESSAGE, s.error)
        assertFalse(s.busy)
    }

    @Test
    fun `delete 成功重拉并回执 message`() = runTest(main.dispatcher) {
        var firstLoad = true
        val h = Harness(
            onLoad = { if (firstLoad) { firstLoad = false; listOf(remark(1, "备注A"), remark(2, "备注B")) } else listOf(remark(1, "备注A")) },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { "备注已删除" },
        )

        h.vm.load()
        advanceUntilIdle()
        h.vm.delete(2)
        advanceUntilIdle()

        assertEquals(2, h.loadCalls)
        assertEquals(1, h.deleteCalls)
        assertEquals(2L, h.deleteArgs.first())
        assertEquals(1, h.vm.state.value.items.size)
        assertEquals("备注已删除", h.vm.message.value)
        assertFalse(h.vm.state.value.busy)
    }

    @Test
    fun `delete 失败不崩保留列表`() = runTest(main.dispatcher) {
        val h = Harness(
            onLoad = { listOf(remark(1, "备注A"), remark(2, "备注B")) },
            onAdd = { _, _ -> "操作成功" },
            onDelete = { throw NgaApiException.ApiError(200, 2048, "2048:参数错误") },
        )

        h.vm.load()
        advanceUntilIdle()
        h.vm.delete(2)
        advanceUntilIdle()

        assertEquals(1, h.deleteCalls)
        val s = h.vm.state.value
        assertEquals(2, s.items.size)
        assertEquals("参数错误", s.error)
        assertFalse(s.busy)
        assertFalse(s.unavailable)
    }
}
