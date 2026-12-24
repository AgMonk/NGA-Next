/*
 * 4.11 列表状态角标 / 4.12 匿名作者 / 行内收藏星 的模型层单测。
 * 位义与算法对齐 web-vite `typeBadges` / `anonymous.ts`（见 TopicListApi.md §补充）。
 */

package com.nga.webapi.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicBadgesAndAnonymousTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    // ---------- 4.12 匿名名换算 ----------

    @Test
    fun `anonymous name from hex`() {
        // 算法逐字移植 web-vite anonymous.ts；同 hex 必须得到同一个名字
        val hex = "#anony_d336230eb421f412160655e58c448a62"
        val name = anonymousNameOf(hex)
        assertTrue("换算结果应为中文匿名名：$name", !name.isNullOrEmpty() && name != hex)
        assertEquals("匿名名固定 6 个字", 6, name!!.length)
        // 同 hex 再算一次结果一致
        assertEquals(name, anonymousNameOf(hex))
    }

    @Test
    fun `non anonymous passthrough`() {
        assertEquals("某用户", anonymousNameOf("某用户"))
        assertEquals(null, anonymousNameOf(null))
    }

    @Test
    fun `anonymous row survives decode`() {
        // 实测形态：author/authorid 都是 #anony_<hex> 字符串，authorid 按 Long 解会整行丢
        val raw = """{"tid":48071901,"fid":-7,"subject":"测试","author":"#anony_d336230eb421f412160655e58c448a62",""" +
            """"authorid":"#anony_d336230eb421f412160655e58c448a62","type":0}"""
        val row = json.decodeFromString(TopicSummary.serializer(), raw)
        assertTrue(row.isAnonymous)
        // 换算成功时显示中文名；换不出才兜底「匿名」（displayAuthor == anonymousNameOf）
        assertEquals(anonymousNameOf(row.author), row.displayAuthor)
        assertTrue(row.authorUid == null)
    }

    @Test
    fun `normal row keeps numeric authorid`() {
        val raw = """{"tid":1,"author":"某人","authorid":12345,"type":0}"""
        val row = json.decodeFromString(TopicSummary.serializer(), raw)
        assertFalse(row.isAnonymous)
        assertEquals("某人", row.displayAuthor)
        assertEquals(12345L, row.authorUid)
    }

    @Test
    fun `display name equals computed anonymous name`() {
        val hex = "#anony_d336230eb421f412160655e58c448a62"
        val row = json.decodeFromString(
            TopicSummary.serializer(),
            """{"tid":2,"author":"$hex","authorid":"$hex"}""",
        )
        assertEquals(anonymousNameOf(hex), row.displayAuthor)
    }

    // ---------- 4.11 状态角标 ----------

    @Test
    fun `locked and digest badges`() {
        // type 位 10 = 锁定；digest > 0 = 精华
        val row = TopicSummary(type = 1 shl 10, digest = 2)
        val labels = row.statusBadges.map { it.label }
        assertTrue("锁定" in labels)
        assertTrue("精华" in labels)
        assertEquals("warn", row.statusBadges.first { it.label == "锁定" }.kind)
    }

    @Test
    fun `verifying dedups across both bits`() {
        // 位 9 与 14 都是「审核」，同现时去重只留一条
        val row = TopicSummary(type = (1 shl 9) or (1 shl 14))
        assertEquals(1, row.statusBadges.count { it.label == "审核" })
    }

    @Test
    fun `entry row detection`() {
        assertTrue(TopicSummary(type = 1 shl 15).isEntryRow)
        assertTrue(TopicSummary(type = 1 shl 21).isEntryRow)
        assertFalse(TopicSummary(type = 1 shl 10).isEntryRow)
        // 合集入口行有角标
        assertTrue(TopicSummary(type = 1 shl 15).statusBadges.any { it.key == "isset" })
    }

    @Test
    fun `reply post shares the same type badge rules as topic row`() {
        val locked = TopicPost(type = 1 shl 10)
        assertEquals(listOf("锁定"), locked.statusBadges.map { it.label })
        assertEquals("warn", locked.statusBadges.first().kind)

        val all = TopicPost(
            type = (1 shl 10) or (1 shl 1) or (1 shl 9) or (1 shl 14) or (1 shl 7) or
                (1 shl 6) or (1 shl 5) or (1 shl 15) or (1 shl 21),
        )
        assertEquals(
            listOf("锁定", "隐藏", "审核", "编辑", "不提示", "举报", "合集入口", "版面入口"),
            all.statusBadges.map { it.label },
        )
        assertEquals(1, all.statusBadges.count { it.label == "审核" })
        assertTrue(TopicPost(type = 0).statusBadges.isEmpty())
    }

    @Test
    fun `reply post bit 26 is not verified while topic same bit is not`() {
        // 位 26（67108864）：回复 = 审核未通过（实测 tid=25209967 pid=487060184）；主题同位是「带图」
        val reply = TopicPost(type = 67108864)
        assertEquals(listOf("审核未通过"), reply.statusBadges.map { it.label })
        assertEquals("notverified", reply.statusBadges.first().key)
        assertEquals("warn", reply.statusBadges.first().kind)

        // 主题行不因位 26 被误标成审核未通过
        assertTrue(TopicSummary(type = 67108864).statusBadges.isEmpty())

        // 与审核中并现时两条都要（位 9/14 仍合并为一条「审核」）
        val both = TopicPost(type = (1 shl 9) or (1 shl 26))
        assertEquals(listOf("审核", "审核未通过"), both.statusBadges.map { it.label })
    }

    @Test
    fun `plain row has no badges`() {
        assertTrue(TopicSummary(type = 0).statusBadges.isEmpty())
    }

    @Test
    fun `mirror row badge comes from quote_from not type`() {
        // 实测 2026-12-24：fid=-61285727 镜像行 tid=48127248、quote_from=48081424、type=134221824
        // （位 27「内容」+ 位 12，与镜像无关；不能在 type 里找镜像位）
        val raw = """{"tid":48127248,"fid":-61285727,"quote_from":48081424,""" +
            """"subject":"[银色黎明裁判所 - Judicatory of Argent Dawn][公告] 标题","type":134221824}"""
        val row = json.decodeFromString(TopicSummary.serializer(), raw)
        assertTrue(row.isMirrorRow)
        assertEquals(48081424L, row.openTid)
        assertEquals(listOf("镜像"), row.statusBadges.map { it.label })
        assertEquals("mirror", row.statusBadges.first().key)
        assertEquals("info", row.statusBadges.first().kind)
    }

    @Test
    fun `mirror badge precedes type badges and absent when quote_from is zero`() {
        val mirror = TopicSummary(tid = 48127248, quoteFrom = 48081424, type = 1 shl 5)
        assertEquals(listOf("镜像", "举报"), mirror.statusBadges.map { it.label })

        val normal = TopicSummary(tid = 48081424, type = 1 shl 5)
        assertFalse(normal.isMirrorRow)
        assertEquals(48081424L, normal.openTid)
        assertEquals(listOf("举报"), normal.statusBadges.map { it.label })
    }

    // ---------- 行内收藏星 ----------

    @Test
    fun `fav marker in tpcurl`() {
        val favored = TopicSummary(tpcurl = "/read.php?tid=123&fav=:F0e5d321")
        val plain = TopicSummary(tpcurl = "/read.php?tid=456")
        assertTrue(favored.isFavored)
        assertFalse(plain.isFavored)
    }
}
