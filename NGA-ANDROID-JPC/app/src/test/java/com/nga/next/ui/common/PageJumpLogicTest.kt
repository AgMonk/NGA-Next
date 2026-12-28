/*
 * 翻页 / 楼层跳转弹窗纯逻辑单测（JUnit4，不依赖 Compose UI 测试框架）：
 * 初值夹值、打开全选区间、首页 / 尾页 / 确认目标值、按钮文案常量、非法输入回落。
 */

package com.nga.next.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageJumpLogicTest {

    @Test
    fun `pageMax floors invalid totals to one`() {
        assertEquals(11, pageMax(11))
        assertEquals(1, pageMax(0))
        assertEquals(1, pageMax(-3))
    }

    @Test
    fun `floorMax floors to zero for tiny reply counts`() {
        assertEquals(213, floorMax(214))
        assertEquals(0, floorMax(1))
        assertEquals(0, floorMax(0))
        assertEquals(0, floorMax(-5))
    }

    @Test
    fun `pageInitial clamps current into one to max`() {
        assertEquals(4, pageInitial(4, 11))
        assertEquals(1, pageInitial(0, 11))
        assertEquals(1, pageInitial(-2, 11))
        assertEquals(11, pageInitial(99, 11))
        // total 非法时上界兜底为 1
        assertEquals(1, pageInitial(7, 0))
    }

    @Test
    fun `filterDigits keeps digits only and caps length`() {
        assertEquals("123", filterDigits("abc123"))
        assertEquals("12345", filterDigits("12 34-5"))
        assertEquals("1234567", filterDigits("1234567890"))
        assertEquals("", filterDigits(""))
        assertEquals(PAGE_JUMP_MAX_DIGITS, 7)
    }

    @Test
    fun `fullSelectLength equals text length for open-all selection`() {
        assertEquals(2, fullSelectLength("12"))
        assertEquals(1, fullSelectLength(FLOOR_JUMP_INITIAL_TEXT))
        assertEquals(0, fullSelectLength(""))
    }

    @Test
    fun `pageConfirmTarget clamps valid input into range`() {
        assertEquals(7, pageConfirmTarget("7", 1, 11))
        assertEquals(11, pageConfirmTarget("99", 1, 11))
        assertEquals(1, pageConfirmTarget("0", 1, 11))
    }

    @Test
    fun `pageStepTarget adds delta and clamps into range`() {
        assertEquals(8, pageStepTarget("7", 1, 1, 11))
        assertEquals(6, pageStepTarget("7", -1, 1, 11))
        assertEquals(11, pageStepTarget("11", 1, 1, 11))
        assertEquals(1, pageStepTarget("1", -1, 1, 11))
        // 输入为空/非法时按确认回落当前页再加减
        assertEquals(6, pageStepTarget("", 1, 5, 11))
        assertEquals(4, pageStepTarget("abc", -1, 5, 11))
        // 当前页越界也先夹值
        assertEquals(11, pageStepTarget("", 1, 99, 11))
        assertEquals(1, pageStepTarget("", -1, 0, 11))
    }

    @Test
    fun `pageConfirmTarget falls back to coerced current when raw invalid`() {
        assertEquals(5, pageConfirmTarget("", 5, 11))
        assertEquals(5, pageConfirmTarget("abc", 5, 11))
        // 溢出 Int 范围的数字解析失败，同样回落
        assertEquals(5, pageConfirmTarget("99999999999", 5, 11))
        // 回落的当前页本身也要夹值
        assertEquals(11, pageConfirmTarget("", 99, 11))
        assertEquals(1, pageConfirmTarget("", -2, 11))
    }

    @Test
    fun `floorConfirmTarget clamps into zero to max or falls back to zero`() {
        assertEquals(5, floorConfirmTarget("5", 214))
        assertEquals(213, floorConfirmTarget("999", 214))
        assertEquals(0, floorConfirmTarget("0", 214))
        assertEquals(0, floorConfirmTarget("", 214))
        assertEquals(0, floorConfirmTarget("abc", 214))
        // 只有楼主一层时任何输入都回落 0
        assertEquals(0, floorConfirmTarget("3", 1))
    }

    @Test
    fun `pageLastTarget honors server-side last-page override`() {
        // 有 onJumpLast：返回 null，由 UI 层走服务端 page=e 回调
        assertNull(pageLastTarget(11, hasLastOverride = true))
        // 无回调：按本地 max 兜底
        assertEquals(11, pageLastTarget(11, hasLastOverride = false))
    }

    @Test
    fun `button labels match agreed wording`() {
        assertEquals("首页", PAGE_JUMP_LABEL_FIRST)
        assertEquals("尾页", PAGE_JUMP_LABEL_LAST)
        assertEquals("确认", PAGE_JUMP_LABEL_CONFIRM)
        // 文案必须是「确认」，不是「确定」
        assertNotEquals("确定", PAGE_JUMP_LABEL_CONFIRM)
        assertEquals("1", FLOOR_JUMP_INITIAL_TEXT)
    }
}
