package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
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
 * 签名编辑 VM（2.4 / B5.3 写入部分）。钉住的口径：
 * ① 保存成功回读一致 → 原样展示服务端文案，不画蛇添足；
 * ② 回读仍是旧值 / 读失败 → 提示缓存延迟数秒，不假装已更新；
 * ③ 空串提交 = 删除签名；失败保留已输入内容，只透出异常文案；
 * ④ 保存中连点只写一次。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SignatureEditViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun vm(
        initial: String = "",
        onSet: suspend (String) -> String = { "操作成功" },
        onGet: suspend () -> String = { "" },
    ) = SignatureEditViewModel(
        initialSignature = initial,
        setSignature = onSet,
        getSignature = onGet,
    )

    @Test
    fun `保存成功且回读一致 提示服务端文案`() = runTest(main.dispatcher) {
        var submitted = ""
        val vm = vm(
            initial = "[b]old[/b]",
            onSet = { submitted = it; "操作成功" },
            onGet = { "[b]new[/b]" },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        assertEquals("[b]new[/b]", submitted)
        val outcome = vm.outcome.value!!
        assertEquals("操作成功", outcome.message)
        assertEquals("[b]new[/b]", outcome.freshRaw)
        assertFalse(vm.state.value.saving)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `回读仍是旧值 提示缓存延迟`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { "操作成功" },
            onGet = { "[b]old[/b]" },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertTrue(outcome.message.contains("服务端缓存可能延迟数秒生效"))
        // 回读滞后：本地展示如实保留旧值，不替换成提交内容
        assertEquals("[b]old[/b]", outcome.freshRaw)
    }

    @Test
    fun `回读失败 按滞后处理并回退提交内容`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { "操作成功" },
            onGet = { throw IllegalStateException("timeout") },
        )
        vm.updateText("[b]new[/b]")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertTrue(outcome.message.contains("服务端缓存可能延迟数秒生效"))
        assertEquals("[b]new[/b]", outcome.freshRaw)
    }

    @Test
    fun `空串提交且回读为空 视为已删除不带延迟说明`() = runTest(main.dispatcher) {
        val vm = vm(
            initial = "[b]old[/b]",
            onSet = { "签名已删除" },
            onGet = { "" },
        )
        vm.updateText("")

        vm.save()
        advanceUntilIdle()

        val outcome = vm.outcome.value!!
        assertEquals("签名已删除", outcome.message)
        assertEquals("", outcome.freshRaw)
    }

    @Test
    fun `服务端文案为空 按保存或删除给兜底提示`() = runTest(main.dispatcher) {
        val saved = vm(onSet = { "" }, onGet = { "[b]x[/b]" })
        saved.updateText("[b]x[/b]")
        saved.save()
        advanceUntilIdle()
        assertEquals("签名已保存", saved.outcome.value!!.message)

        val cleared = vm(onSet = { "" }, onGet = { "" })
        cleared.updateText("   ")
        cleared.save()
        advanceUntilIdle()
        assertEquals("签名已删除", cleared.outcome.value!!.message)
    }

    @Test
    fun `保存失败 透出异常文案且保留输入`() = runTest(main.dispatcher) {
        var setCalls = 0
        var getCalls = 0
        val vm = vm(
            onSet = { setCalls++; throw NgaApiException.ApiError(200, 2048, "2048:你必须绑定手机激活账号以进行此操作") },
            onGet = { getCalls++; throw IllegalStateException("不该回读") },
        )
        vm.updateText("[b]草稿[/b]")

        vm.save()
        advanceUntilIdle()

        assertNull(vm.outcome.value)
        assertEquals("[b]草稿[/b]", vm.state.value.text)
        assertEquals("你必须绑定手机激活账号以进行此操作", vm.state.value.error)
        assertFalse(vm.state.value.saving)
        assertEquals(1, setCalls)
        assertEquals(0, getCalls)
    }

    @Test
    fun `未登录失败 提示未登录类文案`() = runTest(main.dispatcher) {
        val vm = vm(
            onSet = { throw NgaApiException.NotLoggedIn(null) },
            onGet = { throw IllegalStateException("不该回读") },
        )
        vm.updateText("[b]x[/b]")

        vm.save()
        advanceUntilIdle()

        assertEquals("未登录", vm.state.value.error)
        assertEquals("[b]x[/b]", vm.state.value.text)
    }

    @Test
    fun `保存中连点 只写一次`() = runTest(main.dispatcher) {
        var setCalls = 0
        val vm = vm(
            onSet = { setCalls++; "操作成功" },
            onGet = { "[b]x[/b]" },
        )
        vm.updateText("[b]x[/b]")

        vm.save()
        vm.save() // 闸门：上一次还在保存中，直接忽略
        advanceUntilIdle()

        assertEquals(1, setCalls)
    }
}
