/*
 * 道具模型 / 解析归一纯函数用例：itemInfo 包裹解包、缺图标兜底、说明前缀剥离、
 * 大类文案、状态标记与标价文案。网络信封与错误分支见 api/ItemApiTest.kt。
 */

package com.nga.webapi.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun bag(raw: String) = json.parseToJsonElement(raw).jsonObject

    @Test
    fun `meta unwraps data array and data object`() {
        val arrayWrapped = bag("""{"data":[{"name":"便当","dscp":"d","icon":"5_10.png"}]}""")
        val objectWrapped = bag("""{"data":{"name":"一周年","dscp":"d","icon":"260.gif"}}""")

        val a = ItemBagParser.parseItemMeta(arrayWrapped, 5, 10)
        assertEquals("便当", a?.name)
        assertEquals("5_10.png", a?.icon)

        val o = ItemBagParser.parseItemMeta(objectWrapped, 2, 260)
        assertEquals("一周年", o?.name)
        assertEquals("/static/res/ngabbs/medal/260.gif", o?.iconPath)
    }

    @Test
    fun `missing icon falls back to type subType png`() {
        val raw = bag("""{"name":"未知道具","dscp":"d"}""")
        val meta = ItemBagParser.parseItemMeta(raw, 3, 7)

        assertEquals("", meta?.icon)
        assertEquals("/static/res/ngabbs/nga_classic/items/3_7.png", meta?.iconPath)
    }

    @Test
    fun `description strips medal comment prefix`() {
        val raw = bag("""{"name":"一周年","dscp":"徽章注释: 连续签到一年"}""")
        val meta = ItemBagParser.parseItemMeta(raw, 2, 260)
        assertEquals("连续签到一年", meta?.description)
    }

    @Test
    fun `null raw meta returns null`() {
        assertNull(ItemBagParser.parseItemMeta(null, 5, 10))
    }

    @Test
    fun `type label covers known types and fallback`() {
        assertEquals("激活码", itemTypeLabel(1))
        assertEquals("徽章", itemTypeLabel(2))
        assertEquals("对人", itemTypeLabel(3))
        assertEquals("其他", itemTypeLabel(4))
        assertEquals("对贴", itemTypeLabel(5))
        assertEquals("类型9", itemTypeLabel(9))
    }

    @Test
    fun `state flags combine lock in use sell in code`() {
        assertEquals(listOf("锁定"), itemStateFlags(ItemBit.LOCK))
        assertEquals(listOf("使用中"), itemStateFlags(ItemBit.IN_USE))
        assertEquals(listOf("出售中"), itemStateFlags(ItemBit.IN_SELL))
        assertEquals(listOf("等待兑换"), itemStateFlags(ItemBit.IN_CODE))
        assertEquals(
            listOf("锁定", "使用中", "出售中", "等待兑换"),
            itemStateFlags(ItemBit.LOCK or ItemBit.IN_USE or ItemBit.IN_SELL or ItemBit.IN_CODE),
        )
        assertTrue(itemStateFlags(0).isEmpty())
    }

    @Test
    fun `price text splits currency and decimals`() {
        // trade_bit & 1 = 1 → N币；非整数保留两位
        assertEquals("10.25 N币", itemPriceText(10248, tradeBit = 1))
        // 整数价取整
        assertEquals("2 铜币", itemPriceText(2000, tradeBit = 0))
        // 0 价兜底
        assertEquals("0 铜币", itemPriceText(0, tradeBit = 0))
        assertEquals("0 N币", itemPriceText(0, tradeBit = 3))
    }

    @Test
    fun `parser skips non digit keys and keeps digit entries`() {
        val store = ItemBagParser.parseStore(
            bag(
                """{"79506":{"id":79506,"type":5,"sub_type":10,"count":11,"price":10248,"trade_bit":1,"bit":9406},
                "itemInfo":{"5_10":{"name":"便当","dscp":"d","icon":"5_10.png"}},"currentPage":1}""",
            ),
        )
        assertEquals(1, store.size)
        assertEquals(79506L, store[0].id)
        assertEquals("便当", store[0].meta?.name)

        val inventory = ItemBagParser.parseInventory(
            bag(
                """{"2501724":{"id":2501724,"type":3,"sub_type":2,"count":3,"bit":12423,"time":1}}""",
            ),
        )
        assertEquals(1, inventory.size)
        assertEquals(3, inventory[0].count)
        assertTrue(inventory[0].available)
    }

    @Test
    fun `bad entries with non positive id are dropped`() {
        val store = ItemBagParser.parseStore(
            bag(
                """{"1":{"id":0,"type":5,"sub_type":10,"count":1,"price":1,"trade_bit":0,"bit":0},
                  "2":{"id":-3,"type":5,"sub_type":11,"count":1,"price":1,"trade_bit":0,"bit":0}}""",
            ),
        )
        assertTrue(store.isEmpty())
    }
}
