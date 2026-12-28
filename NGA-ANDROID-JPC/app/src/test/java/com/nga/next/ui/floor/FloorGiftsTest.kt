/*
 * 楼层礼物行纯函数用例：可断言部分抽成 internal 函数，不依赖 Compose 运行时。
 * - giftLayoutOf：最多截 5 条，保留原顺序；空列表原样返回空；
 * - giftCountText：count >= 2 显示「×N」；count <= 1（含 0 / 负数）返回 null，不显示数量。
 */

package com.nga.next.ui.floor

import com.nga.webapi.model.PostGift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorGiftsTest {

    private fun gift(id: Int, count: Int = 1): PostGift = PostGift(id, count)

    @Test
    fun `giftLayoutOf 截到 5 条 保留原顺序`() {
        val gifts = (1..7).map { gift(it, it) }
        val layout = giftLayoutOf(gifts)
        assertEquals(5, layout.size)
        assertEquals((1..5).toList(), layout.map { it.id })
    }

    @Test
    fun `giftLayoutOf 不足 5 条原样返回`() {
        val gifts = listOf(gift(10, 3), gift(17, 1))
        assertEquals(2, giftLayoutOf(gifts).size)
        assertEquals(listOf(10, 17), giftLayoutOf(gifts).map { it.id })
    }

    @Test
    fun `giftLayoutOf 空列表返回空`() {
        assertTrue(giftLayoutOf(emptyList()).isEmpty())
    }

    @Test
    fun `giftCountText 带乘号前缀`() {
        assertEquals("×2", giftCountText(2))
        assertEquals("×3", giftCountText(3))
    }

    @Test
    fun `count 为 1 省略 ×1 只显示图标`() {
        assertNull(giftCountText(1))
    }

    @Test
    fun `count 为 0 或负数 同不显示数量档`() {
        assertNull(giftCountText(0))
        assertNull(giftCountText(-4))
    }
}
