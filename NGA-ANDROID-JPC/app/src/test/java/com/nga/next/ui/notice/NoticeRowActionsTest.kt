/*
 * 提醒条目行的跳转决策用例（对齐 web-vite `NoticesDrawer.vue`）：
 * 行可点条件 = 有「查看主题」或「查看私信」入口；行点击私信优先；楼层按钮按类型生成。
 * 界面目视留给真机，这里钉死路由参数与可见性判定。
 */

package com.nga.next.ui.notice

import com.nga.webapi.model.NoticeBit
import com.nga.webapi.model.NoticeItem
import com.nga.webapi.model.noticeFloorActions
import com.nga.webapi.model.noticeMessageMid
import com.nga.webapi.model.noticeMessageVisible
import com.nga.webapi.model.noticeTopicVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeRowActionsTest {

    private fun item(
        type: Int,
        bit: Int = NoticeBit.REPLY,
        tid: Long = 48090001L,
        pid: Long = 0L,
        relatedPid: Long = 0L,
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
        relatedPid = relatedPid,
        time = 1796632090L,
        floor = 0,
        reason = "",
        category = "",
        bit = bit,
    )

    /** 行可点：有主题入口或私信入口（与 Row 的 clickable 判定同口径）。 */
    private fun rowClickable(item: NoticeItem): Boolean =
        noticeTopicVisible(item) || noticeMessageVisible(item)

    @Test
    fun `pm row routes to message with field 6 as mid`() {
        val pm = item(type = 10, bit = NoticeBit.MSG, tid = 5848173L)
        assertTrue(rowClickable(pm))
        assertFalse(noticeTopicVisible(pm))
        assertTrue(noticeMessageVisible(pm))
        assertEquals(5848173L, noticeMessageMid(pm))
    }

    @Test
    fun `pm row with zero mid opens list but stays visible`() {
        val pm = item(type = 11, bit = NoticeBit.MSG, tid = 0L)
        assertTrue(rowClickable(pm))
        assertTrue(noticeMessageVisible(pm))
        assertEquals(0L, noticeMessageMid(pm))
    }

    @Test
    fun `system pm row uses field 6 as system conversation mid`() {
        // 真机 2026-12-18 实测：type 11 / #SYSTEM# 提醒条目字段 6 即系统会话 id（1231981）
        val sysPm = item(type = 11, bit = NoticeBit.MSG, tid = 1231981L, actorName = "#SYSTEM#")
        assertTrue(rowClickable(sysPm))
        assertTrue(noticeMessageVisible(sysPm))
        assertEquals(1231981L, noticeMessageMid(sysPm))
    }

    @Test
    fun `reply row routes to topic when tid present`() {
        val reply = item(type = 1, bit = NoticeBit.REPLY, tid = 48090001L)
        assertTrue(rowClickable(reply))
        assertTrue(noticeTopicVisible(reply))
        assertFalse(noticeMessageVisible(reply))
    }

    @Test
    fun `sys row without tid is not clickable`() {
        val ipChange = item(type = 9, bit = NoticeBit.SYS, tid = 0L)
        assertFalse(rowClickable(ipChange))
        assertFalse(noticeTopicVisible(ipChange))
        assertFalse(noticeMessageVisible(ipChange))
    }

    @Test
    fun `upvote row uses topic title in cumulative likes copy`() {
        val floorLiked = item(type = 17, bit = NoticeBit.SYS, pid = 890303056L, subject = "某个主题")
        assertEquals("你在 某个主题 中的发言累积又获得了10个赞", actionLine(floorLiked))

        // 主楼被赞也按同一文案展示，不以 actor / 「你的主题」拼装
        val mainLiked = item(type = 17, bit = NoticeBit.SYS, pid = 0L, actorName = "#SYSTEM#", subject = "另一个主题")
        assertEquals("你在 另一个主题 中的发言累积又获得了10个赞", actionLine(mainLiked))
    }

    @Test
    fun `upvote row falls back when topic title is blank`() {
        val blank = item(type = 17, bit = NoticeBit.SYS, subject = "  ")
        assertEquals("你在该主题中的发言累积又获得了10个赞", actionLine(blank))
    }

    @Test
    fun `row exposes floor actions with correct labels and pids`() {
        val reply = item(type = 2, bit = NoticeBit.REPLY, pid = 890243880L, relatedPid = 890234408L)
        val actions = noticeFloorActions(reply)
        assertEquals(2, actions.size)
        assertEquals("查看对方回复", actions[0].label)
        assertEquals(890243880L, actions[0].pid)
        assertEquals("查看我的回复", actions[1].label)
        assertEquals(890234408L, actions[1].pid)
    }
}
