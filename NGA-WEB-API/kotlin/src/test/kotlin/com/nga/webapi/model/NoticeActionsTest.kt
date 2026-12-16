/*
 * 提醒条目动作纯函数用例（对齐 web-vite `NoticesDrawer.vue` 的 floorsOf / 查看主题 /
 * 查看私信 / gotoFloor 兜底）：覆盖 type 1..17 的楼层按钮文案与目标 pid、pid/pid2 缺失、
 * bit=MSG vs REPLY/SYS 的主题/私信可见性、tid 缺失的楼层兜底、分组位回推。
 */

package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeActionsTest {

    private fun item(
        type: Int,
        bit: Int = NoticeBit.REPLY,
        tid: Long = 48090001L,
        pid: Long = 0L,
        relatedPid: Long = 0L,
    ) = NoticeItem(
        type = type,
        fid = 650,
        uid = 39841854,
        actorName = "某人",
        actorRef = "UID:39841854",
        subject = "标题",
        tid = tid,
        pid = pid,
        relatedPid = relatedPid,
        time = 1796632090L,
        floor = 0,
        reason = "",
        category = "",
        bit = bit,
    )

    // ---------- 楼层按钮（floorsOf 对齐） ----------

    @Test
    fun `type 1 reply topic shows only other reply floor`() {
        val actions = noticeFloorActions(item(type = 1, pid = 890303056L))
        assertEquals(listOf(NoticeFloorAction("查看对方回复", 890303056L)), actions)
    }

    @Test
    fun `type 1 without pid has no floor action`() {
        assertTrue(noticeFloorActions(item(type = 1, pid = 0L)).isEmpty())
    }

    @Test
    fun `type 2 reply reply shows other and my reply floors`() {
        val actions = noticeFloorActions(item(type = 2, pid = 890243880L, relatedPid = 890234408L))
        assertEquals(
            listOf(
                NoticeFloorAction("查看对方回复", 890243880L),
                NoticeFloorAction("查看我的回复", 890234408L),
            ),
            actions,
        )
    }

    @Test
    fun `type 2 tolerates missing pid and pid2 independently`() {
        assertEquals(
            listOf(NoticeFloorAction("查看对方回复", 890243880L)),
            noticeFloorActions(item(type = 2, pid = 890243880L, relatedPid = 0L)),
        )
        assertEquals(
            listOf(NoticeFloorAction("查看我的回复", 890234408L)),
            noticeFloorActions(item(type = 2, pid = 0L, relatedPid = 890234408L)),
        )
        assertTrue(noticeFloorActions(item(type = 2, pid = 0L, relatedPid = 0L)).isEmpty())
    }

    @Test
    fun `type 3 and 7 topic mention show single floor link`() {
        assertEquals(
            listOf(NoticeFloorAction("查看楼层", 890303056L)),
            noticeFloorActions(item(type = 3, pid = 890303056L)),
        )
        assertEquals(
            listOf(NoticeFloorAction("查看楼层", 890303056L)),
            noticeFloorActions(item(type = 7, pid = 890303056L)),
        )
        assertTrue(noticeFloorActions(item(type = 3, pid = 0L)).isEmpty())
        assertTrue(noticeFloorActions(item(type = 7, pid = 0L)).isEmpty())
    }

    @Test
    fun `type 4 and 8 reply mention show other and my reply floors`() {
        val expected = listOf(
            NoticeFloorAction("查看对方回复", 890243880L),
            NoticeFloorAction("查看我的回复", 890234408L),
        )
        assertEquals(expected, noticeFloorActions(item(type = 4, pid = 890243880L, relatedPid = 890234408L)))
        assertEquals(expected, noticeFloorActions(item(type = 8, pid = 890243880L, relatedPid = 890234408L)))
    }

    @Test
    fun `type 4 and 8 tolerate missing second pid`() {
        assertEquals(
            listOf(NoticeFloorAction("查看对方回复", 890243880L)),
            noticeFloorActions(item(type = 4, pid = 890243880L, relatedPid = 0L)),
        )
        assertEquals(
            listOf(NoticeFloorAction("查看我的回复", 890234408L)),
            noticeFloorActions(item(type = 8, pid = 0L, relatedPid = 890234408L)),
        )
    }

    @Test
    fun `type 15 recommend post shows rated floor`() {
        assertEquals(
            listOf(NoticeFloorAction("查看该楼层", 890303056L)),
            noticeFloorActions(item(type = 15, pid = 890303056L)),
        )
        assertTrue(noticeFloorActions(item(type = 15, pid = 0L)).isEmpty())
    }

    @Test
    fun `type 17 upvote shows liked floor only when pid present`() {
        assertEquals(
            listOf(NoticeFloorAction("查看被赞楼层", 890303056L)),
            noticeFloorActions(item(type = 17, bit = NoticeBit.SYS, pid = 890303056L)),
        )
        // 主楼被赞：field7 缺失 → 无楼层按钮
        assertTrue(noticeFloorActions(item(type = 17, bit = NoticeBit.SYS, pid = 0L)).isEmpty())
    }

    @Test
    fun `other types have no floor action even with pid`() {
        listOf(5, 6, 9, 10, 11, 12, 13, 14, 16).forEach { type ->
            assertTrue(
                "type $type 不应出楼层按钮",
                noticeFloorActions(item(type = type, pid = 890303056L, relatedPid = 890234408L)).isEmpty(),
            )
        }
    }

    // ---------- 查看主题 / 查看私信 可见性 ----------

    @Test
    fun `topic link visible when tid present and not msg bit`() {
        assertTrue(noticeTopicVisible(item(type = 1, bit = NoticeBit.REPLY, tid = 48090001L)))
        assertTrue(noticeTopicVisible(item(type = 17, bit = NoticeBit.SYS, tid = 48090001L)))
    }

    @Test
    fun `topic link hidden for missing tid and msg bit`() {
        assertFalse(noticeTopicVisible(item(type = 1, bit = NoticeBit.REPLY, tid = 0L)))
        assertFalse(noticeTopicVisible(item(type = 10, bit = NoticeBit.MSG, tid = 5848173L)))
    }

    @Test
    fun `message link visible for msg bit regardless of tid`() {
        assertTrue(noticeMessageVisible(item(type = 10, bit = NoticeBit.MSG, tid = 5848173L)))
        // tid=0：仍显示「查看私信」，点击进私信列表
        assertTrue(noticeMessageVisible(item(type = 13, bit = NoticeBit.MSG, tid = 0L)))
    }

    @Test
    fun `message link hidden for reply and sys bits`() {
        assertFalse(noticeMessageVisible(item(type = 1, bit = NoticeBit.REPLY)))
        assertFalse(noticeMessageVisible(item(type = 17, bit = NoticeBit.SYS)))
    }

    @Test
    fun `message mid is field 6 and zero means list`() {
        assertEquals(5848173L, noticeMessageMid(item(type = 10, bit = NoticeBit.MSG, tid = 5848173L)))
        assertEquals(0L, noticeMessageMid(item(type = 10, bit = NoticeBit.MSG, tid = 0L)))
    }

    // ---------- 楼层点击兜底（gotoFloor 对齐） ----------

    @Test
    fun `floor target resolves topic pid when tid and pid present`() {
        val target = noticeFloorTarget(item(type = 1, tid = 48090001L, pid = 890303056L), 890303056L)
        assertEquals(NoticeFloorTarget.TopicPid(48090001L, 890303056L), target)
    }

    @Test
    fun `floor target missing topic when tid absent`() {
        assertEquals(
            NoticeFloorTarget.MissingTopic,
            noticeFloorTarget(item(type = 9, bit = NoticeBit.SYS, tid = 0L, pid = 890303056L), 890303056L),
        )
        assertEquals(NOTICE_MISSING_TOPIC_MESSAGE, "该提醒缺少主题信息，无法定位楼层")
    }

    @Test
    fun `floor target none when pid absent`() {
        assertEquals(NoticeFloorTarget.None, noticeFloorTarget(item(type = 1, pid = 0L), 0L))
    }

    // ---------- 分组位回推 ----------

    @Test
    fun `bitOf maps every type to official tab group`() {
        setOf(1, 2, 3, 4, 7, 8, 15).forEach {
            assertEquals("type $it", NoticeBit.REPLY, noticeBitOf(it))
        }
        setOf(10, 11, 12, 13, 14).forEach {
            assertEquals("type $it", NoticeBit.MSG, noticeBitOf(it))
        }
        setOf(5, 6, 9, 16, 17).forEach {
            assertEquals("type $it", NoticeBit.SYS, noticeBitOf(it))
        }
    }
}
