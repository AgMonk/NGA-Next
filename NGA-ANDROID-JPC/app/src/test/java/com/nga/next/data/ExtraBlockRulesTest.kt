package com.nga.next.data

import com.nga.next.ui.block.blockedReplyUser
import com.nga.next.ui.block.blockedUserNoticeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 额外屏蔽规则纯函数单测（A04 / A05）。
 *
 * 覆盖：摸鱼脚本 JSON 原文 / Base64 双形态导入、`keywords_list` / `ban_list`（uid/name/desc）
 * 字段解析、未知字段忽略、坏输入不抛异常给 error、导出→导入往返、合并去重计数、
 * 关键词归一化匹配（全角空格 / 零宽字符 / 大小写 / 首尾空白）、用户按 uid 命中且 uid<=0 不命中、
 * 屏蔽提示文案带备注 / 无备注。不触 Android / MMKV。
 */
class ExtraBlockRulesTest {

    private val sampleJson = """
        {
          "name": "NGA-BBS-SCRIPT",
          "ver": "4.5.2",
          "timestamp": "2026-12-17T00:00:00Z",
          "keywords_list": ["菠菜", "剧透"],
          "ban_list": [
            {"uid": 123, "name": "某人", "desc": "嘴臭"},
            {"uid": 456, "name": "另一人", "desc": null}
          ]
        }
    """.trimIndent()

    // ==================== 脚本 JSON 解码 ====================

    @Test
    fun `解析 JSON 原文 keywords_list 与 ban_list 字段`() {
        val result = decodeMoyuConfig(sampleJson)

        assertTrue(result.success)
        assertEquals(2, result.config.keywords.size)
        assertEquals("菠菜", result.config.keywords[0].value)
        assertEquals("剧透", result.config.keywords[1].value)

        assertEquals(2, result.config.users.size)
        assertEquals(123L, result.config.users[0].uid)
        assertEquals("某人", result.config.users[0].name)
        assertEquals("嘴臭", result.config.users[0].remark)
        assertEquals(456L, result.config.users[1].uid)
        assertEquals("另一人", result.config.users[1].name)
        assertNull(result.config.users[1].remark)
    }

    @Test
    fun `解析 Base64 编码的 JSON`() {
        val base64 = encodeMoyuConfigBase64(
            ExtraBlockConfig(
                users = listOf(ExtraBlockUser(uid = 789L, name = "用户", remark = "备注")),
                keywords = listOf(ExtraBlockKeyword("关键词")),
            ),
        )

        val result = decodeMoyuConfig(base64)

        assertTrue(result.success)
        assertEquals(789L, result.config.users.single().uid)
        assertEquals("备注", result.config.users.single().remark)
        assertEquals("关键词", result.config.keywords.single().value)
    }

    @Test
    fun `未知字段忽略 不报错`() {
        val raw = """
            {
              "unknown_field": 1,
              "nested": {"a": [1, 2]},
              "keywords_list": ["菠菜"],
              "ban_list": [{"uid": 11, "name": "甲", "desc": "乙", "extra": "x"}]
            }
        """.trimIndent()

        val result = decodeMoyuConfig(raw)

        assertTrue(result.success)
        assertEquals("菠菜", result.config.keywords.single().value)
        assertEquals(11L, result.config.users.single().uid)
    }

    @Test
    fun `坏输入返回 error 不抛异常`() {
        listOf(null, "", "   ", "not a json", "!!!@#$%", "{{{").forEach { raw ->
            val result = decodeMoyuConfig(raw)
            assertTrue("应返回错误文案: $raw", !result.success)
            assertTrue(result.error != null)
            assertTrue(result.config.users.isEmpty())
            assertTrue(result.config.keywords.isEmpty())
        }
    }

    @Test
    fun `导出导入往返 配置一致`() {
        val config = ExtraBlockConfig(
            users = listOf(
                ExtraBlockUser(uid = 1L, name = "甲", remark = "备注一"),
                ExtraBlockUser(uid = 2L, name = null, remark = null),
            ),
            keywords = listOf(ExtraBlockKeyword("菠菜"), ExtraBlockKeyword("剧透")),
        )

        val json = encodeMoyuConfig(config)
        val result = decodeMoyuConfig(json)

        assertTrue(result.success)
        assertEquals(config.users, result.config.users)
        assertEquals(config.keywords, result.config.keywords)
    }

    // ==================== 合并去重 ====================

    @Test
    fun `合并按 uid 与归一化关键词去重 统计新增条数`() {
        val current = ExtraBlockConfig(
            users = listOf(ExtraBlockUser(uid = 123L, name = "某人", remark = "旧备注")),
            keywords = listOf(ExtraBlockKeyword("菠菜")),
        )
        val imported = ExtraBlockConfig(
            users = listOf(
                ExtraBlockUser(uid = 123L, name = "重复", remark = "新备注"),
                ExtraBlockUser(uid = 789L, name = "新用户", remark = "新备注"),
            ),
            keywords = listOf(ExtraBlockKeyword("菠菜"), ExtraBlockKeyword("剧透")),
        )

        val merged = current.merge(imported)

        // 已有条目保留，不覆盖备注
        assertEquals(2, merged.config.users.size)
        assertEquals("旧备注", merged.config.users.first { it.uid == 123L }.remark)
        assertEquals(2, merged.config.keywords.size)
        assertEquals(1, merged.addedUsers)
        assertEquals(1, merged.addedKeywords)
    }

    @Test
    fun `合并导入空配置 不新增`() {
        val current = ExtraBlockConfig(
            users = listOf(ExtraBlockUser(uid = 1L, name = "甲")),
            keywords = listOf(ExtraBlockKeyword("菠菜")),
        )

        val merged = current.merge(ExtraBlockConfig())

        assertEquals(current.users, merged.config.users)
        assertEquals(current.keywords, merged.config.keywords)
        assertEquals(0, merged.addedUsers)
        assertEquals(0, merged.addedKeywords)
    }

    // ==================== 关键词匹配 ====================

    @Test
    fun `关键词归一化匹配 全角空格 零宽 大小写 首尾空白`() {
        val config = ExtraBlockConfig(
            keywords = listOf(
                ExtraBlockKeyword(" 菠菜 "),
                ExtraBlockKeyword("AbC"),
            ),
        )

        // 全角空格 / 零宽字符不影响命中
        assertTrue(config.keywordOf("菠　菜") != null)
        assertTrue(config.keywordOf("菠\u200B菜") != null)
        // 大小写归一化
        assertTrue(config.keywordOf("abc") != null)
        // 首尾空白归一化
        assertTrue(config.keywordOf(" 菠菜 ") != null)
        // 子串包含
        assertTrue(config.keywordOf("这里有菠菜剧透") != null)
    }

    @Test
    fun `关键词匹配 空文本与空关键词不命中`() {
        val config = ExtraBlockConfig(keywords = listOf(ExtraBlockKeyword(" ")))

        assertNull(config.keywordOf(null))
        assertNull(config.keywordOf(""))
        assertNull(config.keywordOf("   "))
        assertNull(config.keywordOf("菠菜"))
    }

    // ==================== 用户匹配 ====================

    @Test
    fun `用户按 uid 精确命中 uid 与非正数不命中`() {
        val config = ExtraBlockConfig(users = listOf(ExtraBlockUser(uid = 123L, name = "某人")))

        assertEquals(123L, config.userOf(123L)?.uid)
        assertNull(config.userOf(124L))
        assertNull(config.userOf(0L))
        assertNull(config.userOf(-5L))
    }

    @Test
    fun `blockedReplyUser 匿名 uid 不命中`() {
        val config = ExtraBlockConfig(users = listOf(ExtraBlockUser(uid = 123L, name = "某人")))

        assertNull(blockedReplyUser(config, 0L))
        assertNull(blockedReplyUser(config, -1L))
        assertEquals(123L, blockedReplyUser(config, 123L)?.uid)
    }

    // ==================== 提示文案 ====================

    @Test
    fun `提示文案 带备注包含备注原文`() {
        val text = blockedUserNoticeText(ExtraBlockUser(uid = 1L, name = "甲", remark = "嘴臭剧透"))

        assertEquals("已屏蔽该用户（备注：嘴臭剧透）", text)
    }

    @Test
    fun `提示文案 无备注与空白备注给基础文案`() {
        assertEquals("已屏蔽该用户", blockedUserNoticeText(ExtraBlockUser(uid = 1L, name = "甲", remark = null)))
        assertEquals("已屏蔽该用户", blockedUserNoticeText(ExtraBlockUser(uid = 1L, name = "甲", remark = "   ")))
    }
}
