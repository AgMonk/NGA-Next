/*
 * 私信参与者/收件人纯逻辑单测（B6.4）：
 * 输入归一（逗号/中文逗号/空白分隔、去空、UID 去重、丢弃 uid<=0）、`to` 表单串组装、
 * 阅读页参与者合并（userInfo 卡片 + 首条消息参与者串，排除系统卡）与排除自己。
 */

package com.nga.next.data

import com.nga.webapi.model.MessageEntry
import com.nga.webapi.model.MessageThreadDetail
import com.nga.webapi.model.MessageUserCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageParticipantTest {

    @Test
    fun `blank or whitespace input yields empty`() {
        assertTrue(normalizeRecipients("").isEmpty())
        assertTrue(normalizeRecipients("   \t\n ").isEmpty())
    }

    @Test
    fun `splits comma chinese comma and whitespace`() {
        val out = normalizeRecipients("25020670，银之石 39841854,左牵黄")
        assertEquals(4, out.size)
        assertEquals(25020670L, out[0].uid)
        assertEquals("银之石", out[1].username)
        assertEquals(39841854L, out[2].uid)
        assertEquals("左牵黄", out[3].username)
    }

    @Test
    fun `dedupes numeric uids and drops non-positive`() {
        val out = normalizeRecipients("25020670 25020670 0 -1 银之石 银之石")
        assertEquals(2, out.size)
        assertEquals(25020670L, out[0].uid)
        assertEquals("银之石", out[1].username)
    }

    @Test
    fun `join recipients renders uid for numeric and token for name`() {
        val out = normalizeRecipients("25020670 银之石")
        assertEquals("25020670,银之石", out.joinRecipients())
    }

    @Test
    fun `display token and recipient key are stable`() {
        val (uid, name) = normalizeRecipients("25020670 银之石")
        assertEquals("25020670", uid.displayToken())
        assertEquals("u25020670", uid.recipientKey())
        assertEquals("银之石", name.displayToken())
        assertEquals("n银之石", name.recipientKey())
    }

    @Test
    fun `participants excluding self filters self and drops system card`() {
        val detail = MessageThreadDetail(
            messages = listOf(
                MessageEntry(1, 63137267, 1_000, "标题", "你好", 0, emptyList()),
            ),
            nextPage = "",
            subjectBit = 0,
            users = mapOf(
                "0" to MessageUserCard(0, "#SYSTEM#", null, -1, 39, "系统账号"),
                "39841854" to MessageUserCard(39841854, "左牵黄", null, null, null, null),
                "63137267" to MessageUserCard(63137267, "bot", null, null, null, null),
            ),
        )
        val all = detail.participants
        assertEquals(2, all.size)
        assertFalse(all.any { it.uid == 0L })

        val others = detail.participantsExcludingSelf(39841854L)
        assertEquals(1, others.size)
        assertEquals(63137267L, others[0].uid)

        val nullSelf = detail.participantsExcludingSelf(null)
        assertEquals(2, nullSelf.size)
    }
}
