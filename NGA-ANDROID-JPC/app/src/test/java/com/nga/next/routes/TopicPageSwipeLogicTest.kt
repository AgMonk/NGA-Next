package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Test

/** 正文页左右滑翻页动画的纯逻辑：方向判定、越界阻力、抬手是否翻页。 */
class TopicPageSwipeLogicTest {

    // ---- 滑入方向 ----

    @Test
    fun `下一页 新页自右滑入`() {
        assertEquals(1f, pageSlideDir(fromPage = 1, toPage = 2))
    }

    @Test
    fun `上一页 新页自左滑入`() {
        assertEquals(-1f, pageSlideDir(fromPage = 3, toPage = 2))
    }

    @Test
    fun `页码没变 不播滑入`() {
        assertEquals(0f, pageSlideDir(fromPage = 2, toPage = 2))
    }

    @Test
    fun `跨页跳转（末页 跳页）按大小给方向`() {
        assertEquals(1f, pageSlideDir(fromPage = 1, toPage = 9))
        assertEquals(-1f, pageSlideDir(fromPage = 9, toPage = 2))
    }

    // ---- 跟手位移 / 越界阻力 ----

    @Test
    fun `越界方向拖动 带阻力`() {
        assertEquals(25f, swipeFollowOffset(100f, hasPrev = false, hasNext = true, edgeResistance = 0.25f), 0.001f)
        assertEquals(-25f, swipeFollowOffset(-100f, hasPrev = true, hasNext = false, edgeResistance = 0.25f), 0.001f)
    }

    @Test
    fun `有页可翻的方向 一比一跟手`() {
        // 左滑有下一页、右滑有上一页 → 不加阻力
        assertEquals(-100f, swipeFollowOffset(-100f, hasPrev = false, hasNext = true), 0.001f)
        assertEquals(100f, swipeFollowOffset(100f, hasPrev = true, hasNext = false), 0.001f)
    }

    @Test
    fun `中间页两侧都可翻 两个方向都跟手`() {
        assertEquals(-80f, swipeFollowOffset(-80f, hasPrev = true, hasNext = true), 0.001f)
        assertEquals(80f, swipeFollowOffset(80f, hasPrev = true, hasNext = true), 0.001f)
    }

    // ---- 抬手判定 ----

    @Test
    fun `左滑过阈值且有下一页 翻下一页`() {
        assertEquals(1, resolveSwipeFlip(-100f, threshold = 72f, hasPrev = true, hasNext = true))
    }

    @Test
    fun `右滑过阈值且有上一页 翻上一页`() {
        assertEquals(-1, resolveSwipeFlip(100f, threshold = 72f, hasPrev = true, hasNext = true))
    }

    @Test
    fun `未过阈值 回弹不翻页`() {
        assertEquals(0, resolveSwipeFlip(-40f, threshold = 72f, hasPrev = true, hasNext = true))
        assertEquals(0, resolveSwipeFlip(40f, threshold = 72f, hasPrev = true, hasNext = true))
    }

    @Test
    fun `过阈值但方向没有页 回弹不翻页`() {
        assertEquals(0, resolveSwipeFlip(-100f, threshold = 72f, hasPrev = false, hasNext = false))
        assertEquals(0, resolveSwipeFlip(100f, threshold = 72f, hasPrev = false, hasNext = true))
        assertEquals(0, resolveSwipeFlip(-100f, threshold = 72f, hasPrev = true, hasNext = false))
    }
}