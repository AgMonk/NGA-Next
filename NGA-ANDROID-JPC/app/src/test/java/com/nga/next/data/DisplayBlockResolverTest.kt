package com.nga.next.data

import com.nga.webapi.model.TopicSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三套屏蔽数据（官方名单 / 额外屏蔽 / B2.7 本地规则）统一判定单测。
 *
 * 覆盖：主题行的优先级（B2.7 显式规则 > 额外 > 官方）与默认 BANNER、
 * 多套同时命中的原因合并、入口行豁免、匿名作者放行、楼层/楼中楼的用户与关键词判定、
 * 官方过滤开关关闭后不再命中。
 */
class DisplayBlockResolverTest {

    private fun topic(
        tid: Long = 1L,
        subject: String = "标题$tid",
        author: String = "丙",
        authorid: String = "200",
        type: Int = 0,
    ) = TopicSummary(tid = tid, fid = 7L, subject = subject, author = author, authorid = authorid, type = type)

    private val extra = ExtraBlockConfig(
        users = listOf(ExtraBlockUser(uid = 100L, name = "甲", remark = "剧透号")),
        keywords = listOf(ExtraBlockKeyword("菠菜")),
    )

    private val official = OfficialBlockRules.from(
        com.nga.webapi.model.BlockConfig(keywords = "官方词", users = "100 乙"),
    )

    // ==================== 主题行 ====================

    @Test
    fun `主题行 未命中返回 null`() {
        assertNull(
            DisplayBlockResolver.resolveTopic(topic(subject = "正常标题"), extra = extra, official = official),
        )
    }

    @Test
    fun `主题行 额外用户命中 带备注并默认占位条`() {
        val d = DisplayBlockResolver.resolveTopic(
            topic(subject = "正常标题", author = "甲", authorid = "100"),
            extra = extra,
        )
        assertNotNull(d)
        assertEquals(BlockMode.BANNER, d!!.mode)
        assertTrue(d.reasons.single().contains("剧透号"))
    }

    @Test
    fun `主题行 额外关键词命中原标题`() {
        val d = DisplayBlockResolver.resolveTopic(topic(subject = "今天的菠菜"), extra = extra)
        assertNotNull(d)
        assertTrue(d!!.reasons.any { it.contains("菠菜") })
    }

    @Test
    fun `主题行 官方作者与关键词命中 关闭开关后不命中`() {
        val t = topic(subject = "官方词测试", authorid = "999", author = "乙")
        val on = DisplayBlockResolver.resolveTopic(t, official = official, officialEnabled = true)
        assertNotNull(on)
        assertEquals(2, on!!.reasons.size)
        assertNull(DisplayBlockResolver.resolveTopic(t, official = official, officialEnabled = false))
    }

    @Test
    fun `主题行 官方与额外命中使用传入的默认屏蔽方式`() {
        val officialHit = DisplayBlockResolver.resolveTopic(
            topic(subject = "官方词测试"),
            official = official,
            defaultMode = BlockMode.COLLAPSE,
        )
        assertEquals(BlockMode.COLLAPSE, officialHit?.mode)

        val extraHit = DisplayBlockResolver.resolveTopic(
            topic(subject = "今天的菠菜"),
            extra = extra,
            defaultMode = BlockMode.HIDE,
        )
        assertEquals(BlockMode.HIDE, extraHit?.mode)
    }

    @Test
    fun `主题行 本地显式规则方式不被默认屏蔽方式改写`() {
        val d = DisplayBlockResolver.resolveTopic(
            topic(tid = 1L, subject = "官方词测试"),
            rules = listOf(BlockEntry(BlockTargetType.TOPIC, targetId = 1L, mode = BlockMode.COLLAPSE)),
            official = official,
            defaultMode = BlockMode.BANNER,
        )
        assertEquals(BlockMode.COLLAPSE, d?.mode)
    }

    @Test
    fun `主题行 B2_7 规则优先决定方式 HIDE 最严 原因合并`() {
        val rules = listOf(
            BlockEntry(BlockTargetType.TOPIC, targetId = 1L, mode = BlockMode.BANNER),
            BlockEntry(BlockTargetType.KEYWORD, targetName = "标题", mode = BlockMode.HIDE),
        )
        val d = DisplayBlockResolver.resolveTopic(
            topic(tid = 1L, subject = "标题与菠菜", author = "甲", authorid = "100"),
            rules = rules,
            official = official,
            extra = extra,
        )
        assertNotNull(d)
        assertEquals(BlockMode.HIDE, d!!.mode)
        // 本地规则两条 + 额外用户 + 额外关键词
        assertTrue(d.reasons.any { it.contains("主题 #1") })
        assertTrue(d.reasons.any { it.contains("本地屏蔽关键词") })
        assertTrue(d.reasons.any { it.contains("剧透号") })
        assertTrue(d.reasons.any { it.contains("菠菜") })
    }

    @Test
    fun `主题行 版面与合集入口行豁免`() {
        val entry = topic(subject = "菠菜入口", type = 1 shl 15)
        assertNull(DisplayBlockResolver.resolveTopic(entry, extra = extra, official = official))
    }

    @Test
    fun `主题行 匿名作者不命中用户规则`() {
        val anon = topic(author = "#anony_1", authorid = "#anony_1")
        assertNull(DisplayBlockResolver.resolveTopic(anon, extra = extra, official = official))
    }

    // ==================== 楼层 / 楼中楼 ====================

    @Test
    fun `楼层 额外用户命中带备注`() {
        val d = DisplayBlockResolver.resolveReply(content = "正常回复", authorUid = 100L, authorName = "甲", extra = extra)
        assertNotNull(d)
        assertEquals("剧透号", d!!.remark)
        assertTrue(d.reasons.contains("已屏蔽该用户"))
    }

    @Test
    fun `楼层 正文与标题关键词命中 两套名称区分`() {
        val d = DisplayBlockResolver.resolveReply(
            content = "这里有菠菜和官方词",
            subject = "标题",
            authorUid = 200L,
            authorName = "丙",
            extra = extra,
            official = official,
        )
        assertNotNull(d)
        assertTrue(d!!.reasons.any { it.contains("正文命中屏蔽关键词「菠菜」") })
        assertTrue(d.reasons.any { it.contains("正文命中官方屏蔽关键词「官方词」") })
    }

    @Test
    fun `楼层 官方用户名命中 开关关闭不命中`() {
        val on = DisplayBlockResolver.resolveReply("hi", authorUid = 300L, authorName = "乙", official = official)
        assertNotNull(on)
        val off = DisplayBlockResolver.resolveReply(
            "hi", authorUid = 300L, authorName = "乙", official = official, officialEnabled = false,
        )
        assertNull(off)
    }

    @Test
    fun `楼层 匿名用户不命中 且无命中返回 null`() {
        assertNull(DisplayBlockResolver.resolveReply("普通内容", authorUid = -1L, authorName = "甲", extra = extra))
        assertNull(DisplayBlockResolver.resolveReply("普通内容", authorUid = 0L, authorName = "甲", extra = extra))
        assertNull(DisplayBlockResolver.resolveReply("普通内容", authorUid = 999L, authorName = "路人", extra = extra, official = official))
    }

    @Test
    fun `楼中楼 标题传 null 时只匹配评论正文`() {
        val d = DisplayBlockResolver.resolveReply(
            content = "楼中楼里有菠菜",
            subject = null,
            authorUid = 200L,
            authorName = "丙",
            extra = extra,
        )
        assertNotNull(d)
        assertEquals(1, d!!.reasons.size)
        assertTrue(d.reasons.single().contains("正文命中屏蔽关键词"))
    }
}