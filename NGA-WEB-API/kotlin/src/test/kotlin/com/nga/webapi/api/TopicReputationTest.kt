package com.nga.webapi.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `__REPUTATIONS` 首键选取对齐官方 `read.js#level` / `#r`：
 * 官方用 `for(var k in r){ ... break }`，顺序即 JS 枚举顺序（数组索引键按数值升序在前，
 * 再按插入顺序枚举其他字符串键），`fid` 条件被注释，永远取首个枚举键。
 */
class TopicReputationTest {

    @Test
    fun `数值索引键按 JS 枚举顺序优先于负 fid`() {
        val obj = Json.parseToJsonElement(
            """{"-61285727":{"0":"手游瓜事件","42":7},"428":{"0":"手游综合","42":99}}""",
        ) as JsonObject
        val table = TopicUserTables.reputation(obj)!!
        assertEquals(428, table.kind)
        assertEquals("手游综合", table.name)
        assertEquals(99, table.values[42L])
    }

    @Test
    fun `没有数组索引键时按解析顺序取首键`() {
        val obj = Json.parseToJsonElement(
            """{"-61285727":{"0":"手游瓜事件","42":7},"-100":{"0":"另一版","42":99}}""",
        ) as JsonObject
        val table = TopicUserTables.reputation(obj)!!
        assertEquals(-61285727, table.kind)
        assertEquals("手游瓜事件", table.name)
        assertEquals(7, table.values[42L])
    }

    @Test
    fun `种类名键与零 uid 不进入值表 字符串值照常解析`() {
        val obj = Json.parseToJsonElement(
            """{"-993945":{"39841854":"1749","0":"用户hjg719(993945)的声望"}}""",
        ) as JsonObject
        val table = TopicUserTables.reputation(obj)!!
        assertEquals(-993945, table.kind)
        assertEquals("用户hjg719(993945)的声望", table.name)
        assertEquals(mapOf(39841854L to 1749), table.values)
        assertNull(table.values[0L])
    }

    @Test
    fun `全部外层键提取种类名 首键之外也要收录并忽略空名与非法键`() {
        val obj = Json.parseToJsonElement(
            """{
              "91":{"0":" 脱非入欧 ","42":120},
              "-61285727":{"0":"用户笨猫汤(61285727)的声望","0x":1},
              "61":{"0":"   "},
              "abc":{"0":"非法"},
              "191":{"1":"无名称"}
            }""",
        ) as JsonObject
        val table = TopicUserTables.reputation(obj)!!
        // JS 数组索引键按数值升序枚举：61 是最小索引键（即使其名称空白，官方首键仍取它）
        assertEquals(61, table.kind)
        assertEquals("   ", table.name)
        assertEquals(
            mapOf(91 to "脱非入欧", -61285727 to "用户笨猫汤(61285727)的声望"),
            table.names,
        )
        assertEquals(table.names, TopicUserTables.reputationNames(obj))
    }
}
