/*
 * 自适应分栏纯逻辑单测（JUnit4，不启 Compose 运行时、不读 MMKV）：
 * 手机竖屏 / 平板 / 横屏形态判定、600 与 480 边界、双栏宽度守恒 / 最小宽 / 比例夹取。
 */

package com.nga.next.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun `phone portrait is single pane`() {
        // 常见手机竖屏宽度：360dp / 411dp 都单栏
        assertEquals(PaneMode.SINGLE, paneModeFor(360, 800))
        assertEquals(PaneMode.SINGLE, paneModeFor(411, 891))
        assertFalse(isDualPane(360, 800))
    }

    @Test
    fun `tablet portrait is dual pane by width`() {
        // 平板竖屏 800x1280：宽度 ≥ 600，即使竖屏也双栏
        assertEquals(PaneMode.DOUBLE, paneModeFor(800, 1280))
        assertTrue(isDualPane(800, 1280))
    }

    @Test
    fun `tablet landscape is dual pane`() {
        assertEquals(PaneMode.DOUBLE, paneModeFor(1280, 800))
    }

    @Test
    fun `phone landscape wide enough is dual pane`() {
        // 手机横屏 800x360：宽 > 高且宽度 ≥ 480 → 双栏
        assertEquals(PaneMode.DOUBLE, paneModeFor(800, 360))
    }

    @Test
    fun `tablet width boundary 599 single 600 double`() {
        assertEquals(PaneMode.SINGLE, paneModeFor(599, 1280))
        assertEquals(PaneMode.DOUBLE, paneModeFor(600, 1280))
    }

    @Test
    fun `landscape narrow width boundary 479 single 480 double`() {
        // 横屏（宽 > 高）但宽度不足 480：仍单栏
        assertEquals(PaneMode.SINGLE, paneModeFor(479, 360))
        assertEquals(PaneMode.DOUBLE, paneModeFor(480, 360))
    }

    @Test
    fun `single pane widths fill total with no divider`() {
        val spec = paneWidths(360, PaneMode.SINGLE)
        assertEquals(360, spec.primaryDp)
        assertEquals(0, spec.secondaryDp)
        assertEquals(0, spec.dividerDp)
    }

    @Test
    fun `dual pane widths conserve total width`() {
        val spec = paneWidths(800, PaneMode.DOUBLE, splitRatio = 0.36f)
        assertEquals(800, spec.primaryDp + spec.secondaryDp + spec.dividerDp)
        assertEquals(1, spec.dividerDp)
        assertTrue(spec.primaryDp > 0)
        assertTrue(spec.secondaryDp > 0)
    }

    @Test
    fun `dual pane keeps minimum pane width on narrow width`() {
        val spec = paneWidths(500, PaneMode.DOUBLE, splitRatio = 0.36f)
        assertTrue(spec.primaryDp >= PANE_MIN_PANE_DP)
        assertTrue(spec.secondaryDp >= PANE_MIN_PANE_DP)
        assertEquals(500, spec.primaryDp + spec.secondaryDp + spec.dividerDp)
    }

    @Test
    fun `dual pane does not produce negative widths when extremely narrow`() {
        val spec = paneWidths(300, PaneMode.DOUBLE)
        assertTrue(spec.primaryDp >= 0)
        assertTrue(spec.secondaryDp >= 0)
        assertTrue(spec.primaryDp + spec.secondaryDp + spec.dividerDp <= 300)
    }

    @Test
    fun `default split ratio allocates about 36 percent to primary`() {
        val spec = paneWidths(1001, PaneMode.DOUBLE, splitRatio = 0.36f)
        val available = 1001 - spec.dividerDp
        // 左栏比例落在 0.34~0.38 容差内（四舍五入误差）
        assertTrue(spec.primaryDp.toFloat() / available in 0.34f..0.38f)
    }

    @Test
    fun `split ratio is clamped into valid range`() {
        // 超上限按 0.5 处理：左右均分
        val upper = paneWidths(1001, PaneMode.DOUBLE, splitRatio = 0.9f)
        assertEquals(upper.secondaryDp, upper.primaryDp)
        // 低于下限按 0.2 处理：取足够宽的总宽（20% ≥ 单栏最小宽 240dp），左栏占 20%
        val lower = paneWidths(2001, PaneMode.DOUBLE, splitRatio = -0.2f)
        val available = 2001 - lower.dividerDp
        assertTrue(lower.primaryDp.toFloat() / available in 0.19f..0.21f)
    }
}
