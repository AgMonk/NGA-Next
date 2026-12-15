/*
 * 浮动按钮组滚动显隐单测（列表页与正文页共用同一套判定）：
 * 下滚隐藏、上滚 / 回顶恢复、原地不动保持原状。
 */

package com.nga.next.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatActionsVisibilityTest {

    @Test
    fun `scrolling down hides`() {
        assertFalse(nextFloatActionsVisible(3, 0, 4, 0, current = true))
        assertFalse(nextFloatActionsVisible(3, 120, 3, 260, current = true))
    }

    @Test
    fun `scrolling up shows`() {
        assertTrue(nextFloatActionsVisible(4, 0, 3, 0, current = false))
        assertTrue(nextFloatActionsVisible(3, 260, 3, 120, current = false))
    }

    @Test
    fun `back to top shows after being hidden`() {
        // 一路下滚隐藏后，回到顶部（index=0）必须恢复
        assertTrue(nextFloatActionsVisible(120, 40, 0, 0, current = false))
    }

    @Test
    fun `no movement keeps current state`() {
        assertTrue(nextFloatActionsVisible(5, 100, 5, 100, current = true))
        assertFalse(nextFloatActionsVisible(5, 100, 5, 100, current = false))
    }

    @Test
    fun `index change wins over offset change`() {
        // 往下翻一项但项内偏移变小，仍算向下滚（先看下标）
        assertFalse(nextFloatActionsVisible(3, 900, 4, 10, current = true))
        // 往上翻一项但项内偏移变大，仍算向上滚
        assertTrue(nextFloatActionsVisible(4, 10, 3, 900, current = false))
    }
}