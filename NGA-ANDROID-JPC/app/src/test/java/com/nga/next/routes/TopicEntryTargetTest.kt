package com.nga.next.routes

import com.nga.webapi.model.TopicSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 4.5 列表行点击目标（`topicEntryTargetOf`）的 JVM 用例。
 *
 * 背景：`thread.php` 的 `__T` 里有两种非主题行（`type` 位 15「合集入口」/ 位 21「版面镜像」），
 * 之前一律 `onOpenTopic(tid)` → qa 点合集行进了空主题，两次打回。
 *
 * 这里只喂模型层解出来的字段，验证「哪一行该进合集 / 进版面 / 进正文」的判定，不碰 Compose。
 */
class TopicEntryTargetTest {

    private fun json(raw: String) = Json.parseToJsonElement(raw)

    @Test
    fun `普通主题行进正文`() {
        val row = TopicSummary(tid = 48010001, fid = -7, subject = "标题", type = 0)
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Topic)
        assertEquals(48010001, (target as TopicEntryTarget.Topic).tid)
    }

    @Test
    fun `镜像主题行点开原帖 tid 而不是镜像自身 tid`() {
        // 实测 2026-12-24：fid=-61285727 的镜像行 tid=48127248、quote_from=48081424、type=134221824
        val row = TopicSummary(
            tid = 48127248,
            fid = -61285727,
            subject = "[银色黎明裁判所 - Judicatory of Argent Dawn][公告] 标题",
            type = 134221824,
            quoteFrom = 48081424,
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Topic)
        assertEquals(48081424L, (target as TopicEntryTarget.Topic).tid)
        // 状态栏显示「镜像」角标
        assertTrue(row.statusBadges.any { it.label == "镜像" })
    }

    @Test
    fun `合集入口行 tid 就是合集号 父版面号与合集名取自该行`() {
        // 实测：网事杂谈里的 [股市]技术分析 入口行 tid=47206901、type=33792(位15+位10)、
        // topic_misc 为空、parent={"0":510567,"2":"杂谈"}；thread.php?stid=47206901 即该合集
        val row = TopicSummary(
            tid = 47206901,
            fid = 510567,
            subject = "[股市]技术分析",
            type = 33792,
            parent = json("""{"0":510567,"2":"杂谈"}"""),
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        val collection = target as TopicEntryTarget.Collection
        assertEquals(47206901, collection.stid)
        assertEquals(510567, collection.fid)
        assertEquals("[股市]技术分析", collection.name)
    }

    @Test
    fun `合集入口行带 topic_misc 时以 misc 的合集号为准`() {
        val row = TopicSummary(
            tid = 48010002,
            fid = -343809,
            subject = "合集入口",
            // 位 15 = 合集入口
            type = 1 shl 15,
            topicMiscVar = json("""{"2":47206901}"""),
            parent = json("""{"0":-7,"2":"[股市]技术分析"}"""),
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        assertEquals(47206901, (target as TopicEntryTarget.Collection).stid)
    }

    @Test
    fun `合集子主题行按 topic_misc 的合集号进合集`() {
        // type=65536（位 16）的合集子主题行：合集号在 topic_misc 字段 2，父版面名在 parent[2]
        val row = TopicSummary(
            tid = 48109955,
            fid = 510567,
            subject = "推个票",
            type = 65536,
            topicMiscVar = json("""{"2":47206901}"""),
            parent = json("""{"0":510567,"1":47206901,"2":"[股市]技术分析"}"""),
        )
        val target = topicEntryTargetOf(row)
        // 位 16 不是入口行 → 仍然进正文（入口判定只看位 15/21）
        assertTrue(target is TopicEntryTarget.Topic)
    }

    @Test
    fun `合集入口行没有 parent 时合集名退回标题`() {
        val row = TopicSummary(
            tid = 48010003,
            fid = 541,
            subject = "独立游戏",
            type = 1 shl 15,
            topicMiscVar = json("""{"2":35925536}"""),
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        val collection = target as TopicEntryTarget.Collection
        assertEquals(35925536, collection.stid)
        assertEquals(0L, collection.fid)
        assertEquals("独立游戏", collection.name)
    }

    @Test
    fun `版面镜像行按 fid 进版面 负极版面号也算有效`() {
        val row = TopicSummary(
            tid = 48010004,
            fid = -7,
            subject = "网事杂谈",
            // 位 21 = 版面镜像
            type = 1 shl 21,
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Forum)
        val forum = target as TopicEntryTarget.Forum
        assertEquals(-7, forum.fid)
        assertEquals("网事杂谈", forum.name)
    }

    @Test
    fun `合集入口行没有父版面号时 fid 落 0 仍进合集`() {
        // 位 15 的行一定有 tid（tid 就是合集号），所以不存在「入口行没有去处」的情况
        val row = TopicSummary(tid = 48010005, fid = 0, subject = "空入口", type = 1 shl 15)
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        val collection = target as TopicEntryTarget.Collection
        assertEquals(48010005, collection.stid)
        assertEquals(0L, collection.fid)
    }

    @Test
    fun `合集入口优先于版面镜像 stid 存在就进合集`() {
        val row = TopicSummary(
            tid = 48010006,
            fid = 541,
            subject = "双位行",
            type = (1 shl 15) or (1 shl 21),
            topicMiscVar = json("""{"2":39827852}"""),
            parent = json("""{"0":781,"2":"合集事务"}"""),
        )
        val target = topicEntryTargetOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        val collection = target as TopicEntryTarget.Collection
        assertEquals(39827852, collection.stid)
        assertEquals(781, collection.fid)
    }

    @Test
    fun `角标 有 stid 时进合集`() {
        val row = TopicSummary(
            tid = 48010007,
            fid = 541,
            subject = "标题",
            topicMiscVar = json("""{"2":35925536}"""),
            parent = json("""{"0":781,"2":"合集事务"}"""),
        )
        val target = parentEntryOf(row)
        assertTrue(target is TopicEntryTarget.Collection)
        assertEquals(35925536, (target as TopicEntryTarget.Collection).stid)
    }

    @Test
    fun `角标 没有 stid 时退成所属版面`() {
        // 实测形态：跨版引用只有 parent{"0":-1459709,"2":"职场人生"}，topic_misc 为 null
        val row = TopicSummary(
            tid = 48010008,
            fid = -1459709,
            subject = "体制内民主党派对比",
            parent = json("""{"0":-1459709,"2":"职场人生"}"""),
        )
        val target = parentEntryOf(row)
        assertTrue(target is TopicEntryTarget.Forum)
        val forum = target as TopicEntryTarget.Forum
        assertEquals(-1459709, forum.fid)
        assertEquals("职场人生", forum.name)
    }

    @Test
    fun `角标 既无 stid 也无 parent 时不可点`() {
        assertNull(parentEntryOf(TopicSummary(tid = 48010009, fid = 541, subject = "标题")))
    }
}