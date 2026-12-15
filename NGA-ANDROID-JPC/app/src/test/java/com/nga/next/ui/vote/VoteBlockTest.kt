package com.nga.next.ui.vote

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 投票块展示辅助函数测试（5.10）。
 *
 * 口径对齐官方 `read.js` 的 `commonui.votePercentString`：占比**截断**到 0.1%
 * （不是四舍五入）；声望门槛只留名字；均分去掉多余的零。
 */
class VoteBlockTest {

    @Test
    fun `占比整除时不带小数点`() {
        assertEquals("60%", percentText(3, 5))
        assertEquals("0%", percentText(0, 5))
        assertEquals("100%", percentText(5, 5))
    }

    @Test
    fun `占比除不尽时保留一位小数`() {
        assertEquals("33.3%", percentText(1, 3))
        assertEquals("62.5%", percentText(5, 8))
    }

    @Test
    fun `占比按官方口径截断而不是四舍五入`() {
        // 官方 ((x / y * 1000) | 0) / 10 → 2/3 是 66.6%，不是 66.7%
        assertEquals("66.6%", percentText(2, 3))
        assertEquals("83.3%", percentText(5, 6))
    }

    @Test
    fun `分母为 0 时不崩`() {
        assertEquals("0%", percentText(0, 0))
        assertEquals("0%", percentText(3, 0))
    }

    @Test
    fun `声望门槛剥掉等级前缀只留名字`() {
        assertEquals("圈内人", privName("r-21000_圈内人"))
        assertEquals("圈内人", privName("r21000_圈内人"))
        assertEquals("圈内人", privName("圈内人"))
    }

    @Test
    fun `均分去掉多余的零`() {
        assertEquals("4", trimNumber(4.0))
        assertEquals("4.25", trimNumber(4.25))
        assertEquals("0", trimNumber(0.0))
    }
}
