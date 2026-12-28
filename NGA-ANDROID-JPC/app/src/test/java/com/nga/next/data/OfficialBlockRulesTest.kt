package com.nga.next.data

import com.nga.webapi.model.BlockConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方屏蔽名单（`ucp get_block_word` 三行）编译与匹配纯函数单测。
 *
 * 覆盖：token 三形态（uid / 用户名 / uid/用户名）、关键词空格分行、作者 uid 优先与用户名归一、
 * 匿名放行、关键词原文与去 BBCode 标签二次匹配。
 */
class OfficialBlockRulesTest {

    @Test
    fun `from 解析三行配置 token 与关键词`() {
        val rules = OfficialBlockRules.from(
            BlockConfig(
                keywords = "菠菜 剧透",
                users = "12345 67890/某用户 某甲 23456/某乙",
            ),
        )
        assertEquals(setOf(12345L, 67890L, 23456L), rules.userUids)
        assertTrue("某甲" in rules.userNames)
        assertTrue("某乙" in rules.userNames)
        assertEquals(listOf("菠菜", "剧透"), rules.keywords)
        assertFalse(rules.isEmpty)
    }

    @Test
    fun `空配置 isEmpty 且不命中`() {
        val rules = OfficialBlockRules.from(BlockConfig())
        assertTrue(rules.isEmpty)
        assertNull(rules.matchAuthor(12345L, "某用户"))
        assertNull(rules.matchKeyword("菠菜"))
        assertTrue(OfficialBlockRules.EMPTY.isEmpty)
    }

    @Test
    fun `作者命中 uid 精确且优先于用户名`() {
        val rules = OfficialBlockRules.from(BlockConfig(users = "12345 某甲"))
        assertEquals(OfficialBlockKind.USER, rules.matchAuthor(12345L, "完全不认识的昵称")?.kind)
        assertNull(rules.matchAuthor(99999L, "路人"))
        assertNotNull(rules.matchAuthor(99999L, "某甲"))
    }

    @Test
    fun `作者用户名归一化 大小写全角与 BBCode 均可命中`() {
        val rules = OfficialBlockRules.from(BlockConfig(users = "Alice 某甲"))
        assertNotNull(rules.matchAuthor(1L, "ALICE"))
        assertNotNull(rules.matchAuthor(1L, "Ａｌｉｃｅ"))
        assertNotNull(rules.matchAuthor(1L, "[b]某甲[/b]"))
        assertNull(rules.matchAuthor(1L, "Alice2"))
    }

    @Test
    fun `匿名与无 uid 不参与用户规则匹配`() {
        val rules = OfficialBlockRules.from(BlockConfig(users = "12345 #anony_abcd"))
        assertNull(rules.matchAuthor(null, "某甲"))
        assertNull(rules.matchAuthor(0L, "某甲"))
        assertNull(rules.matchAuthor(-3L, "某甲"))
        assertNull(rules.matchAuthor(1L, "#anony_abcd"))
    }

    @Test
    fun `关键词命中 大小写不敏感 全角与空白归一`() {
        val rules = OfficialBlockRules.from(BlockConfig(keywords = "Spoiler 菠菜"))
        assertNotNull(rules.matchKeyword("今天有 SPOILER 预警"))
        assertNotNull(rules.matchKeyword("菠　菜上场"))
        assertNull(rules.matchKeyword("白菜上场"))
    }

    @Test
    fun `关键词二次匹配 去 BBCode 标签后命中`() {
        val rules = OfficialBlockRules.from(BlockConfig(keywords = "敏感"))
        assertNotNull(rules.matchKeyword("[b]敏[/b]感内容"))
        assertNull(rules.matchKeyword("[b]敏[/b] 不连续"))
    }

    @Test
    fun `关键词空文本不命中`() {
        val rules = OfficialBlockRules.from(BlockConfig(keywords = "菠菜"))
        assertNull(rules.matchKeyword(null))
        assertNull(rules.matchKeyword(""))
        assertNull(rules.matchKeyword("   "))
    }
}