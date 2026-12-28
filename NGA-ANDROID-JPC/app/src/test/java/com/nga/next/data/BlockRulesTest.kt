package com.nga.next.data

import com.nga.webapi.model.TopicSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 屏蔽规则匹配（tid / fid / 关键词）、三种屏蔽方式判定、TSV 编解码纯函数单测。
 *
 * 覆盖：归一化口径、主题 tid 精确命中、关键词子串命中（大小写 / 全角）、版面 fid/stid/名称命中、
 * 多规则命中时严重度取 HIDE 优先、编解码往返与坏行兜底。
 */
class BlockRulesTest {

    private fun topic(tid: Long, subject: String = "主题$tid", fid: Long = 7L) =
        TopicSummary(tid = tid, fid = fid, subject = subject)

    // ==================== 归一化 ====================

    @Test
    fun `归一化 全角转半角 去零宽 压缩空白 小写`() {
        assertEquals("abc 123", normalizeBlockText("ＡＢＣ　１２３"))
        assertEquals("菠菜 剧透", normalizeBlockText("菠\u200B菜  剧透\t"))
        assertEquals("敏感词", normalizeBlockText("敏感词"))
    }

    @Test
    fun `归一化 空串与空白返回空串`() {
        assertEquals("", normalizeBlockText(""))
        assertEquals("", normalizeBlockText("   \t\n "))
        assertEquals("", normalizeBlockText(null))
    }

    // ==================== 主题命中 ====================

    @Test
    fun `主题命中 按 tid 精确相等`() {
        val rule = BlockEntry(BlockTargetType.TOPIC, targetId = 12345L)
        assertTrue(matchesTopic(rule, topic(12345L)))
        assertFalse(matchesTopic(rule, topic(12346L)))
    }

    @Test
    fun `主题规则 targetId 为零不命中`() {
        val rule = BlockEntry(BlockTargetType.TOPIC, targetId = 0L)
        assertFalse(matchesTopic(rule, topic(1L)))
    }

    @Test
    fun `关键词规则 按标题归一化子串命中 大小写不敏感`() {
        val rule = BlockEntry(BlockTargetType.KEYWORD, targetName = "菠菜")
        assertTrue(matchesKeyword(rule, "今天菠菜降价了"))
        assertTrue(matchesTopic(rule, topic(1L, subject = "菠菜实录")))
        assertFalse(matchesTopic(rule, topic(2L, subject = "白菜实录")))
    }

    @Test
    fun `关键词规则 全角与零宽字符两边归一后命中`() {
        val rule = BlockEntry(BlockTargetType.KEYWORD, targetName = "菠\u200B菜")
        assertTrue(matchesKeyword(rule, "菠　菜上场"))
    }

    @Test
    fun `关键词为空 不命中任何文本`() {
        val rule = BlockEntry(BlockTargetType.KEYWORD, targetName = "   ")
        assertFalse(matchesKeyword(rule, "随便什么标题"))
        assertFalse(matchesTopic(rule, topic(1L)))
    }

    @Test
    fun `版面规则不参与主题行命中`() {
        val rule = BlockEntry(BlockTargetType.FORUM, targetId = -7L, targetName = "网事杂谈")
        assertFalse(matchesTopic(rule, topic(1L, subject = "网事杂谈里的帖子")))
    }

    // ==================== 版面 / 子版块命中 ====================

    @Test
    fun `版面命中 fid 精确相等`() {
        val rule = BlockEntry(BlockTargetType.FORUM, targetId = -7L)
        assertTrue(matchesForum(rule, fid = -7L, stid = null, name = "网事杂谈"))
        assertFalse(matchesForum(rule, fid = 7L, stid = null, name = "网事杂谈"))
    }

    @Test
    fun `版面命中 合集 stid 相等也算`() {
        val rule = BlockEntry(BlockTargetType.FORUM, targetId = 47206901L)
        assertTrue(matchesForum(rule, fid = 510567L, stid = 47206901L, name = "[股市]技术分析"))
    }

    @Test
    fun `版面命中 归一化名称相等 与 id 无关`() {
        val rule = BlockEntry(BlockTargetType.FORUM, targetId = 0L, targetName = " 网事杂谈 ")
        assertTrue(matchesForum(rule, fid = 0L, stid = null, name = "网事杂谈"))
        assertFalse(matchesForum(rule, fid = 0L, stid = null, name = "军情六处"))
    }

    @Test
    fun `非版面规则不参与版面命中`() {
        val rule = BlockEntry(BlockTargetType.TOPIC, targetId = 123L)
        assertFalse(matchesForum(rule, fid = 123L, stid = null, name = "某版"))
    }

    // ==================== 方式判定 ====================

    @Test
    fun `生效方式 多条命中取严重度最高 HIDE 优先`() {
        val topic = topic(1L, subject = "菠菜")
        val rules = listOf(
            BlockEntry(BlockTargetType.KEYWORD, targetName = "白菜", mode = BlockMode.BANNER),
            BlockEntry(BlockTargetType.KEYWORD, targetName = "菠菜", mode = BlockMode.COLLAPSE),
            BlockEntry(BlockTargetType.TOPIC, targetId = 1L, mode = BlockMode.HIDE),
        )
        assertEquals(BlockMode.HIDE, effectiveMode(rules, topic))
    }

    @Test
    fun `生效方式 折叠与提示条命中时取折叠`() {
        val topic = topic(1L, subject = "菠菜")
        val rules = listOf(
            BlockEntry(BlockTargetType.KEYWORD, targetName = "菠菜", mode = BlockMode.BANNER),
            BlockEntry(BlockTargetType.TOPIC, targetId = 1L, mode = BlockMode.COLLAPSE),
        )
        assertEquals(BlockMode.COLLAPSE, effectiveMode(rules, topic))
    }

    @Test
    fun `生效方式 未命中返回 null`() {
        assertNull(effectiveMode(emptyList(), topic(1L)))
        assertNull(
            effectiveMode(
                listOf(BlockEntry(BlockTargetType.KEYWORD, targetName = "白菜")),
                topic(1L, subject = "菠菜"),
            ),
        )
    }

    @Test
    fun `规则列表扩展方法 命中第一条 未命中 null`() {
        val rules = listOf(
            BlockEntry(BlockTargetType.TOPIC, targetId = 11L, mode = BlockMode.HIDE),
            BlockEntry(BlockTargetType.FORUM, targetId = -7L, mode = BlockMode.COLLAPSE),
        )
        assertEquals(BlockMode.HIDE, rules.matchTopic(topic(11L))?.mode)
        assertNull(rules.matchTopic(topic(12L)))
        assertEquals(BlockMode.COLLAPSE, rules.matchForum(fid = -7L, stid = null, name = "网事杂谈")?.mode)
        assertNull(rules.matchForum(fid = 1L, stid = null, name = "其他"))
    }

    // ==================== 编解码 ====================

    @Test
    fun `编解码 往返保持全部字段`() {
        val entries = listOf(
            BlockEntry(BlockTargetType.TOPIC, targetId = 12345L, targetName = "某主题", mode = BlockMode.HIDE, createdAt = 1700000000000L),
            BlockEntry(BlockTargetType.FORUM, targetId = -7L, targetName = "网事杂谈", mode = BlockMode.COLLAPSE, createdAt = 1700000000001L),
            BlockEntry(BlockTargetType.KEYWORD, targetId = 0L, targetName = "菠菜", mode = BlockMode.BANNER, createdAt = 1700000000002L),
        )
        val restored = decodeBlockEntries(encodeBlockEntries(entries))
        assertEquals(entries, restored)
    }

    @Test
    fun `编解码 名称里的制表换行转义后还原`() {
        val entries = listOf(
            BlockEntry(BlockTargetType.FORUM, targetId = 1L, targetName = "a\tb\nc"),
        )
        val restored = decodeBlockEntries(encodeBlockEntries(entries))
        assertEquals("a\tb\nc", restored.single().targetName)
    }

    @Test
    fun `编解码 空串与空白返回空列表`() {
        assertEquals(emptyList<BlockEntry>(), decodeBlockEntries(""))
        assertEquals(emptyList<BlockEntry>(), decodeBlockEntries("   \n\t "))
        assertEquals(emptyList<BlockEntry>(), decodeBlockEntries(null))
    }

    @Test
    fun `编解码 坏行跳过 不抛异常`() {
        val raw = "TOPIC\tHIDE\t123\t名\t1700000000000\n坏行\t只有两段\nFORUM\tCOLLAPSE\t-7\t网事杂谈\t1700000000001"
        val restored = decodeBlockEntries(raw)
        assertEquals(2, restored.size)
        assertEquals(BlockTargetType.TOPIC, restored[0].type)
        assertEquals(BlockTargetType.FORUM, restored[1].type)
    }

    @Test
    fun `编解码 未知方式兜底 HIDE`() {
        val raw = "KEYWORD\tNO_SUCH_MODE\t0\t菠菜\t1700000000000"
        assertEquals(BlockMode.HIDE, decodeBlockEntries(raw).single().mode)
    }
}
