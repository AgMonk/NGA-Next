/*
 * NoticeNotifyLogic 单测（分包 A）：水位过滤、三分类平铺倒序、noticeKey 构成、
 * 同 key 去重、标题/正文空白兜底、maxNoticeTime 空列表与取最大值、空列表条目为空。
 * 纯函数，不触 Android / MMKV / WorkManager，不引 Robolectric。
 */

package com.nga.next.data

import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeNotifyLogicTest {

    private fun item(
        type: Int = 1,
        time: Long = 1000L,
        tid: Long = 48090001L,
        pid: Long = 0L,
        actorName: String = "某人",
        subject: String = "标题",
    ) = NoticeItem(
        type = type,
        fid = 650,
        uid = 10000001,
        actorName = actorName,
        actorRef = "UID:10000001",
        subject = subject,
        tid = tid,
        pid = pid,
        relatedPid = 0,
        time = time,
        floor = 0,
        reason = "",
        category = "",
    )

    private fun box(
        reply: List<NoticeItem> = emptyList(),
        message: List<NoticeItem> = emptyList(),
        system: List<NoticeItem> = emptyList(),
    ) = NoticeBox(reply = reply, message = message, system = system)

    @Test
    fun `filters out items at or before watermark`() = runTest {
        val b = box(
            reply = listOf(item(type = 1, time = 900), item(type = 2, time = 1100)),
            message = listOf(item(type = 13, time = 800)),
            system = listOf(item(type = 17, time = 1200)),
        )

        val result = newNoticeItems(b, 1000L)

        // time <= 水位（800 / 900）滤除；1100 / 1200 保留（§9.24.1）
        assertEquals(listOf(1200L, 1100L), result.map { it.time })
    }

    @Test
    fun `zero watermark keeps all items`() = runTest {
        val b = box(reply = listOf(item(time = 900), item(time = 1100)))

        val result = newNoticeItems(b, 0L)

        assertEquals(2, result.size)
        assertEquals(listOf(1100L, 900L), result.map { it.time })
    }

    @Test
    fun `merges three groups and sorts by time descending`() = runTest {
        val b = box(
            reply = listOf(item(time = 1000, tid = 1L)),
            message = listOf(item(time = 3000, tid = 2L)),
            system = listOf(item(time = 2000, tid = 3L)),
        )

        val result = newNoticeItems(b, 0L)

        assertEquals(listOf(3000L, 2000L, 1000L), result.map { it.time })
        assertEquals(listOf(2L, 3L, 1L), result.map { it.tid })
    }

    @Test
    fun `merge keeps old items missing from fetched and lets fetched replace same key`() = runTest {
        val oldOnly = item(type = 1, time = 1000, tid = 1)
        val sameKeyOld = item(type = 2, time = 2000, tid = 2, subject = "旧标题")
        val sameKeyNew = item(type = 2, time = 2000, tid = 2, subject = "新标题")
        val fresh = item(type = 3, time = 3000, tid = 3)

        val merged = mergeNoticeBox(
            existing = box(reply = listOf(oldOnly, sameKeyOld)),
            fetched = box(reply = listOf(sameKeyNew, fresh)),
        )

        assertEquals(listOf(3000L, 2000L, 1000L), merged.reply.map { it.time })
        assertEquals("新标题", merged.reply[1].subject)
    }

    @Test
    fun `unread items exclude watermark and read keys`() = runTest {
        val cleared = item(type = 1, time = 500, tid = 1)
        val read = item(type = 1, time = 1000, tid = 2)
        val unread = item(type = 1, time = 1500, tid = 3)

        val result = unreadNoticeItems(
            box = box(reply = listOf(cleared, read, unread)),
            watermark = 800L,
            readKeys = listOf(noticeKey(read)),
        )

        assertEquals(listOf(unread), result)
    }

    @Test
    fun `noticeKey uses type time tid pid`() = runTest {
        val i = item(type = 7, time = 1700, tid = 48090001, pid = 555)

        assertEquals("7-1700-48090001-555", noticeKey(i))
    }

    @Test
    fun `deduplicates by noticeKey keeping first entry`() = runTest {
        val first = item(type = 1, time = 1000, tid = 111, pid = 222, actorName = "甲", subject = "首条")
        val dup = item(type = 1, time = 1000, tid = 111, pid = 222, actorName = "乙", subject = "重复")
        val other = item(type = 2, time = 1001, tid = 333, pid = 444)

        val entries = buildNoticeEntries(listOf(first, dup, other))

        assertEquals(2, entries.size)
        assertEquals(first, entries[0].item)
        assertEquals("甲：首条", entries[0].body)
        assertEquals(other, entries[1].item)
    }

    @Test
    fun `title and body fall back when fields blank`() = runTest {
        // 双空白：标题回落「NGA 提醒」，正文空串（不冒号悬空）
        val blank = buildNoticeEntries(listOf(item(actorName = "  ", subject = "")))
        assertEquals("NGA 提醒", blank[0].title)
        assertEquals("", blank[0].body)

        // actor 空白：正文只剩 subject
        val noActor = buildNoticeEntries(listOf(item(actorName = "", subject = "主题标题")))
        assertEquals("主题标题", noActor[0].title)
        assertEquals("主题标题", noActor[0].body)

        // subject 空白：正文只剩 actor，标题回落「NGA 提醒」
        val noSubject = buildNoticeEntries(listOf(item(actorName = "某人", subject = "  ")))
        assertEquals("NGA 提醒", noSubject[0].title)
        assertEquals("某人", noSubject[0].body)

        // 双非空：actor：subject
        val both = buildNoticeEntries(listOf(item(actorName = "某人", subject = "回复了主题")))
        assertEquals("回复了主题", both[0].title)
        assertEquals("某人：回复了主题", both[0].body)
    }

    @Test
    fun `upvote notice uses cumulative likes copy with topic title`() = runTest {
        val floorLiked = item(type = 17, time = 1200, subject = "某个主题", actorName = "#SYSTEM#")
        val entries = buildNoticeEntries(listOf(floorLiked))

        assertEquals("点赞提醒", entries[0].title)
        assertEquals("你在 某个主题 中的发言累积又获得了10个赞", entries[0].body)

        val digest = buildNoticeDigest(entries)
        assertEquals("点赞提醒", digest.title)
        assertEquals("你在 某个主题 中的发言累积又获得了10个赞", digest.text)
    }

    @Test
    fun `upvote notice falls back when topic title is blank`() = runTest {
        val entries = buildNoticeEntries(listOf(item(type = 17, time = 1200, subject = "  ")))

        assertEquals("你在该主题中的发言累积又获得了10个赞", entries[0].body)
    }

    @Test
    fun `maxNoticeTime returns zero for empty list`() = runTest {
        assertEquals(0L, maxNoticeTime(emptyList()))
    }

    @Test
    fun `maxNoticeTime returns largest time`() = runTest {
        val items = listOf(item(time = 1000), item(time = 2700), item(time = 1300))

        assertEquals(2700L, maxNoticeTime(items))
    }

    @Test
    fun `empty box builds no entries`() = runTest {
        assertTrue(buildNoticeEntries(newNoticeItems(box(), 0L)).isEmpty())
    }

    @Test
    fun `digest uses entry title and body for single notice`() = runTest {
        val entries = buildNoticeEntries(listOf(item(actorName = "某人", subject = "回复了你的主题")))

        val digest = buildNoticeDigest(entries)

        assertEquals("回复了你的主题", digest.title)
        assertEquals("某人：回复了你的主题", digest.text)
        assertEquals("某人：回复了你的主题", digest.bigText)
    }

    @Test
    fun `digest aggregates multiple notices into one summary`() = runTest {
        val entries = buildNoticeEntries(
            listOf(
                item(time = 3000, tid = 3, actorName = "乙", subject = "第二条"),
                item(time = 2000, tid = 2, actorName = "甲", subject = "第一条"),
                item(time = 1000, tid = 1, actorName = "丙", subject = ""),
            ),
        )

        val digest = buildNoticeDigest(entries)

        assertEquals("NGA 提醒（3 条新消息）", digest.title)
        // 正文取最新一条（列表已按时间倒序）
        assertEquals("乙：第二条", digest.text)
        assertEquals(
            "第二条：乙：第二条\n第一条：甲：第一条\nNGA 提醒：丙",
            digest.bigText,
        )
    }

    @Test
    fun `digest handles blank body and empty entries`() = runTest {
        val entries = buildNoticeEntries(listOf(item(actorName = "  ", subject = "系统通知")))
        val digest = buildNoticeDigest(entries)
        assertEquals("系统通知", digest.title)
        assertEquals("系统通知", digest.text)

        val empty = buildNoticeDigest(emptyList())
        assertEquals("", empty.title)
        assertEquals("", empty.text)
        assertEquals("", empty.bigText)
    }
}
