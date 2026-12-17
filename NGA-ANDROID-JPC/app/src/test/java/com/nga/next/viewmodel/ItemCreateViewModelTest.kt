package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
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

/**
 * 创建道具 VM（§7，`ItemApi.create`）用例。
 *
 * 钉住口径：
 * ① 校验边界：type/subType/uid >0、count >=1、price >=0 且留空补 0；
 * ② 合法参数原样透传到 `create` lambda；
 * ③ 提交成功出一次性回执并重置表单（uid 回填当前登录账号）；失败透出可读文案、保留输入、busy 复位；
 * ④ busy 连点只调一次 create；ApiError 文案剥离服务端码前缀。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemCreateViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private inner class Harness(
        private val selfUid: Long? = 993945L,
    ) {
        val calls = mutableListOf<CreateCall>()
        var result: Result<String> = Result.success("操作成功")

        fun vm(): ItemCreateViewModel = ItemCreateViewModel(
            selfUid = { selfUid },
            create = { type, subType, uid, count, price ->
                calls += CreateCall(type, subType, uid, count, price)
                result.getOrThrow()
            },
        )
    }

    private data class CreateCall(
        val type: Int,
        val subType: Int,
        val uid: Long,
        val count: Int,
        val price: Int,
    )

    @Test
    fun `合法字段 校验通过 透传全部参数`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("63137267")
        vm.updateCount("5")
        vm.updatePrice("100")

        vm.submit()
        advanceUntilIdle()

        assertEquals(1, h.calls.size)
        val call = h.calls.first()
        assertEquals(3, call.type)
        assertEquals(7, call.subType)
        assertEquals(63137267L, call.uid)
        assertEquals(5, call.count)
        assertEquals(100, call.price)
        assertFalse(vm.state.value.submitting)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `price 留空 提交时补 0`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("2")
        vm.updateSubType("260")
        vm.updateUid("993945")
        vm.updateCount("1")
        vm.updatePrice("")

        vm.submit()
        advanceUntilIdle()

        assertEquals(1, h.calls.size)
        assertEquals(0, h.calls.first().price)
    }

    @Test
    fun `price 显式 0 原样透传`() = runTest(main.dispatcher) {
        val validation = ItemCreateViewModel.validate(
            type = "1",
            subType = "1",
            uid = "993945",
            count = "3",
            price = "0",
        )
        assertTrue(validation is ItemCreateValidation.Valid)
        validation as ItemCreateValidation.Valid
        assertEquals(0, validation.price)
    }

    @Test
    fun `type 非整数 校验失败 不发请求`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("abc")
        vm.updateSubType("1")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()

        assertTrue(h.calls.isEmpty())
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.error!!.contains("大类"))
        assertNotNull(vm.state.value.fieldErrors[ItemCreateField.TYPE])
    }

    @Test
    fun `type 为 0 校验失败`() = runTest(main.dispatcher) {
        val validation = ItemCreateViewModel.validate("0", "1", "993945", "1", "0")
        assertTrue(validation is ItemCreateValidation.Invalid)
        validation as ItemCreateValidation.Invalid
        assertNotNull(validation.fieldErrors[ItemCreateField.TYPE])
    }

    @Test
    fun `subType 为 0 校验失败`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("0")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()

        assertTrue(h.calls.isEmpty())
        assertNotNull(vm.state.value.fieldErrors[ItemCreateField.SUB_TYPE])
    }

    @Test
    fun `uid 非正数 校验失败`() = runTest(main.dispatcher) {
        val validation = ItemCreateViewModel.validate("3", "7", "-1", "1", "0")
        assertTrue(validation is ItemCreateValidation.Invalid)
        validation as ItemCreateValidation.Invalid
        assertNotNull(validation.fieldErrors[ItemCreateField.UID])
    }

    @Test
    fun `uid 非整数 校验失败`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("abc")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()

        assertTrue(h.calls.isEmpty())
        assertNotNull(vm.state.value.fieldErrors[ItemCreateField.UID])
    }

    @Test
    fun `count 为 0 校验失败`() = runTest(main.dispatcher) {
        val validation = ItemCreateViewModel.validate("3", "7", "993945", "0", "0")
        assertTrue(validation is ItemCreateValidation.Invalid)
        validation as ItemCreateValidation.Invalid
        assertNotNull(validation.fieldErrors[ItemCreateField.COUNT])
        assertTrue(validation.message.contains("数量"))
    }

    @Test
    fun `count 留空 校验失败`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("993945")
        vm.updateCount("")

        vm.submit()
        advanceUntilIdle()

        assertTrue(h.calls.isEmpty())
        assertNotNull(vm.state.value.fieldErrors[ItemCreateField.COUNT])
    }

    @Test
    fun `price 负数 校验失败`() = runTest(main.dispatcher) {
        val validation = ItemCreateViewModel.validate("3", "7", "993945", "1", "-5")
        assertTrue(validation is ItemCreateValidation.Invalid)
        validation as ItemCreateValidation.Invalid
        assertNotNull(validation.fieldErrors[ItemCreateField.PRICE])
        assertTrue(validation.message.contains("价格"))
    }

    @Test
    fun `提交成功 出回执 重置表单 回填当前 uid`() = runTest(main.dispatcher) {
        val h = Harness(selfUid = 993945L)
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("63137267")
        vm.updateCount("5")
        vm.updatePrice("100")

        vm.submit()
        advanceUntilIdle()

        assertEquals("操作成功", vm.state.value.receipt)
        assertFalse(vm.state.value.submitting)
        assertNull(vm.state.value.error)
        // 成功后重置：type/subType 清空，count/price 回默认，uid 回填当前登录账号
        assertEquals("", vm.state.value.type)
        assertEquals("", vm.state.value.subType)
        assertEquals("993945", vm.state.value.uid)
        assertEquals("1", vm.state.value.count)
        assertEquals("0", vm.state.value.price)
        assertTrue(vm.state.value.fieldErrors.isEmpty())
    }

    @Test
    fun `服务端空回执 回退默认成功文案`() = runTest(main.dispatcher) {
        val h = Harness()
        h.result = Result.success("")
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()

        assertEquals("创建成功", vm.state.value.receipt)
    }

    @Test
    fun `提交失败 透出错误文案 保留输入 busy 复位`() = runTest(main.dispatcher) {
        val h = Harness()
        h.result = Result.failure(NgaApiException.ApiError(200, 6, "6 参数错误"))
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()

        assertNull(vm.state.value.receipt)
        assertNotNull(vm.state.value.error)
        // 服务端码前缀「6:」被剥离，文案本身透出
        assertTrue(vm.state.value.error!!.contains("参数错误"))
        assertFalse(vm.state.value.error!!.contains("6:"))
        assertFalse(vm.state.value.submitting)
        // 失败保留已输入内容，不静默清空
        assertEquals("7", vm.state.value.subType)
        assertEquals("3", vm.state.value.type)
    }

    @Test
    fun `busy 连点 只调一次 create`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        vm.submit()
        vm.submit()
        advanceUntilIdle()

        assertEquals(1, h.calls.size)
        assertFalse(vm.state.value.submitting)
    }

    @Test
    fun `未登录 归属 uid 初始留空`() = runTest(main.dispatcher) {
        val h = Harness(selfUid = null)
        val vm = h.vm()

        assertEquals("", vm.state.value.uid)
        assertEquals("1", vm.state.value.count)
        assertEquals("0", vm.state.value.price)
    }

    @Test
    fun `consumeReceipt 清空一次性回执`() = runTest(main.dispatcher) {
        val h = Harness()
        val vm = h.vm()
        vm.updateType("3")
        vm.updateSubType("7")
        vm.updateUid("993945")
        vm.updateCount("1")

        vm.submit()
        advanceUntilIdle()
        assertNotNull(vm.state.value.receipt)

        vm.consumeReceipt()
        assertNull(vm.state.value.receipt)
    }
}
