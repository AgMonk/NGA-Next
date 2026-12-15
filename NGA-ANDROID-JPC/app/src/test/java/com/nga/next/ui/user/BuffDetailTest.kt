/*
 * 8.7 BUFF 明细卡单测：
 * - form A（{0:from,1:end,2:bid,3:v0,4:v1,5:id}）与 form B（数字键 0=id,1=bid,5=end,6=v0）
 *   两条链路（normalize → buffDetails）；
 * - 映射纯函数：已知 bid 语义、未知 bid 降级「未知效果」不崩、到期时间格式化。
 */

package com.nga.next.ui.user

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuffDetailTest {

    private fun normalize(raw: String) = BuffAvatar.normalize(Json.parseToJsonElement(raw), nowSec = 1700000000L)

    @Test
    fun `form A object maps to detail cards`() {
        // v0=1 命中 FACE_AVATARS[1] = a_sheep.png
        val buffs = normalize(
            """{"131":{"0":456,"1":1900000000,"2":131,"3":1,"4":0,"5":789}}""",
        )
        val cards = buffDetails(buffs)
        assertEquals(1, cards.size)
        val card = cards[0]
        assertEquals(131, card.bid)
        assertEquals("换脸头像", card.title)
        assertEquals("a_sheep.png", card.effect)
        assertEquals("2030-03-18 01:46", card.endText) // 1900000000 → 本地时区
    }

    @Test
    fun `form B numeric keys maps to detail cards`() {
        // form B：下标 0=id,1=bid,5=end,6=v0（parseRecord 的判定依据是「有下标 6」）
        val buffs = normalize(
            """{"111":{"0":900,"1":111,"5":1900000000,"6":0,"7":0}}""",
        )
        val cards = buffDetails(buffs)
        assertEquals(1, cards.size)
        assertEquals(111, cards[0].bid)
        assertEquals("隐藏头像", cards[0].title)
        assertEquals("头像不可见", cards[0].effect)
    }

    @Test
    fun `unknown bid degrades to unknown effect`() {
        val buffs = normalize(
            """{"999":{"0":1,"1":1900000000,"2":999,"3":7,"4":0,"5":2}}""",
        )
        val cards = buffDetails(buffs)
        assertEquals("道具 #999", cards[0].title)
        assertEquals("未知效果", cards[0].effect)
    }

    @Test
    fun `portrait fx bid degrades gracefully`() {
        val buffs = normalize(
            """{"120":{"0":1,"1":1900000000,"2":120,"3":3,"4":0,"5":4}}""",
        )
        val cards = buffDetails(buffs)
        assertEquals("头像特效", cards[0].title)
        assertEquals("特效参数 3（动效未还原）", cards[0].effect)
    }

    @Test
    fun `no end means permanent`() {
        val buffs = normalize(
            """{"111":{"0":1,"1":111,"6":0}}""",
        )
        assertNull(buffDetails(buffs)[0].endText)
    }

    @Test
    fun `multiple buffs sorted by bid`() {
        val buffs = normalize(
            """{"131":{"0":1,"1":1900000000,"2":131,"3":5,"4":0,"5":8},
                 "111":{"0":2,"1":1900000000,"2":111,"3":0,"4":0,"5":9},
                 "999":{"0":3,"1":1900000000,"2":999,"3":0,"4":0,"5":10}}""",
        )
        val bids = buffDetails(buffs).map { it.bid }
        assertEquals(listOf(111, 131, 999), bids)
    }

    @Test
    fun `unknown face key degrades to style code`() {
        val buffs = normalize(
            """{"131":{"0":1,"1":1900000000,"2":131,"3":9999,"4":0,"5":1}}""",
        )
        assertEquals("样式 #9999", buffDetails(buffs)[0].effect)
    }

    @Test
    fun `empty buffs produce no cards`() {
        assertTrue(buffDetails(BuffAvatar.normalize(null)).isEmpty())
        assertTrue(buffDetails(BuffAvatar.normalize(Json.parseToJsonElement("{}"))).isEmpty())
    }
}
