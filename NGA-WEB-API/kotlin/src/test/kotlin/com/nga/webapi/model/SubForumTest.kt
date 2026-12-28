package com.nga.webapi.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 子版面条目解析契约测试（需求 2，对齐 web-vite `parseSubForums`，forum.ts §子版面）：
 *
 * - 对象形态 key 前缀 `t` = 合集（[SubForum.isSet]），数组形态无 key 回落看 bit 位 16；
 * - `merged` = bit & 4；`selectable` = bit & 2，或 256+512 / 256+1024 同时置位；
 * - mirrorId 是屏蔽 / 合并操作的目标。
 */
class SubForumTest {

    private fun parse(json: String) = parseSubForums(Json.parseToJsonElement(json))

    @Test
    fun `对象形态 t 前缀 key 判合集 位标记归一`() {
        // 实测 fid=7 样本：普通子版面 bit=4654（含 bit4 合并 + bit2 可选），合集 t47206901 bit=2590
        val list = parse(
            """{
            "570": [570, "优惠信息 购物指南", null, 12700430, 4654],
            "t47206901": [47206901, "[股市]技术分析", null, 47206901, 2590]
        }""",
        )

        assertEquals(2, list.size)
        val normal = list[0]
        assertFalse(normal.isSet)
        assertFalse(normal.isCollection)
        assertTrue(normal.merged)
        assertTrue(normal.selectable)
        assertEquals(12700430L, normal.mirrorId)

        val collection = list[1]
        assertTrue(collection.isSet)
        assertTrue(collection.isCollection)
        assertTrue(collection.merged)
        assertTrue(collection.selectable)
        assertEquals(47206901L, collection.mirrorId)
    }

    @Test
    fun `数组形态无 key 合集回落 bit 位 16`() {
        val list = parse(
            """[
            [510567, "综合讨论", "", 0, 2],
            [47206901, "[股市]技术分析", "", 510567, 16]
        ]""",
        )

        assertFalse(list[0].isSet)
        assertFalse(list[0].isCollection)
        assertFalse(list[0].merged)
        assertTrue(list[0].selectable)

        assertFalse(list[1].isSet)
        assertTrue(list[1].isCollection)
    }

    @Test
    fun `仅屏蔽位 256 不可配置也未合并`() {
        val list = parse("""[[123, "已屏蔽版面", "", 999, 256]]""")
        val sub = list.single()
        assertFalse(sub.merged)
        assertFalse(sub.selectable)
    }

    @Test
    fun `256+512 与 256+1024 组合位判可配置`() {
        val a = parse("""[[1, "x", "", 1, 768]]""").single()
        val b = parse("""[[2, "y", "", 2, 1280]]""").single()
        assertTrue(a.selectable)
        assertTrue(b.selectable)
    }

    @Test
    fun `缺字段非法行跳过`() {
        val list = parse("""[["bad", "无 id", "", 0, 0], [5, "有名无镜像", "", "", 4]]""")
        assertEquals(1, list.size)
        assertEquals(5L, list.single().id)
        assertEquals(0L, list.single().mirrorId)
        assertTrue(list.single().merged)
    }

    @Test
    fun `缺失与空值返回空列表`() {
        assertTrue(parseSubForums(null).isEmpty())
        assertTrue(parse("""[]""").isEmpty())
        assertTrue(parse("""{}""").isEmpty())
    }
}
