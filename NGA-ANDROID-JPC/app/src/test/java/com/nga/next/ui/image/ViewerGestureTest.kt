package com.nga.next.ui.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 6.13 回归：翻页失效的根因是「图片层无条件消费单指拖动」。
 * 这里把判定抽成纯函数并锁住口径：1× 单指必须放行给 Pager。
 */
class ViewerGestureTest {

    @Test
    fun `1x single finger must not be claimed`() {
        assertFalse(ViewerGesture.shouldClaim(scale = 1f, pressedCount = 1))
    }

    @Test
    fun `slightly over 1x single finger must not be claimed`() {
        // 0.8× 缩小态同样要能翻页
        assertFalse(ViewerGesture.shouldClaim(scale = 0.8f, pressedCount = 1))
        assertFalse(ViewerGesture.shouldClaim(scale = 1.0005f, pressedCount = 1))
    }

    @Test
    fun `two fingers are always claimed`() {
        assertTrue(ViewerGesture.shouldClaim(scale = 1f, pressedCount = 2))
        assertTrue(ViewerGesture.shouldClaim(scale = 0.8f, pressedCount = 3))
    }

    @Test
    fun `zoomed single finger is claimed`() {
        assertTrue(ViewerGesture.shouldClaim(scale = 1.5f, pressedCount = 1))
        assertTrue(ViewerGesture.shouldClaim(scale = 2.5f, pressedCount = 1))
    }

    @Test
    fun `clampScale keeps range and survives bad input`() {
        assertEquals(0.8f, ViewerGesture.clampScale(0.1f), 0.0001f)
        assertEquals(4f, ViewerGesture.clampScale(99f), 0.0001f)
        assertEquals(1f, ViewerGesture.clampScale(Float.NaN), 0.0001f)
        assertEquals(1f, ViewerGesture.clampScale(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `nextScale multiplies and clamps`() {
        assertEquals(2f, ViewerGesture.nextScale(1f, 2f), 0.0001f)
        assertEquals(4f, ViewerGesture.nextScale(3f, 2f), 0.0001f)
        assertEquals(1f, ViewerGesture.nextScale(1f, 0f), 0.0001f) // 非法倍数按 1×
        assertEquals(1f, ViewerGesture.nextScale(1f, Float.NaN), 0.0001f)
    }

    @Test
    fun `offset accumulates only when zoomed`() {
        val (x1, y1) = ViewerGesture.nextOffset(1f, 0f, 0f, 30f, 10f)
        assertEquals(0f, x1, 0.0001f)
        assertEquals(0f, y1, 0.0001f)

        val (x2, y2) = ViewerGesture.nextOffset(2f, 5f, 6f, 30f, 10f)
        assertEquals(35f, x2, 0.0001f)
        assertEquals(16f, y2, 0.0001f)
    }

    @Test
    fun `offset resets when scaled back to 1x`() {
        val (x, y) = ViewerGesture.nextOffset(1f, 100f, 100f, 5f, 5f)
        assertEquals(0f, x, 0.0001f)
        assertEquals(0f, y, 0.0001f)
    }

    @Test
    fun `double tap toggles between 1x and 2_5x`() {
        assertEquals(2.5f, ViewerGesture.toggleDoubleTap(1f), 0.0001f)
        assertEquals(1f, ViewerGesture.toggleDoubleTap(2.5f), 0.0001f)
        assertEquals(1f, ViewerGesture.toggleDoubleTap(4f), 0.0001f)
    }
}