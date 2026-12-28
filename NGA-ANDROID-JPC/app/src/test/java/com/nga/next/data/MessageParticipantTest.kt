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
        val out = normalizeRecipients("10000003，测试用户乙 10000001,左牵黄")
        assertEquals(4, out.size)
        assertEquals(10000003L, out[0].uid)
        assertEquals("测试用户乙", out[1].username)
        assertEquals(10000001L, out[2].uid)
        assertEquals("左牵黄", out[3].username)
    }

    @Test
    fun `dedupes numeric uids and drops non-positive`() {
        val out = normalizeRecipients("10000003 10000003 0 -1 测试用户乙 测试用户乙")
        assertEquals(2, out.size)
        assertEquals(10000003L, out[0].uid)
        assertEquals("测试用户乙", out[1].username)
    }

    @Test
    fun `join recipients renders uid for numeric and token for name`() {
        val out = normalizeRecipients("10000003 测试用户乙")
        assertEquals("10000003,测试用户乙", out.joinRecipients())
    }

    @Test
    fun `display token and recipient key are stable`() {
        val (uid, name) = normalizeRecipients("10000003 测试用户乙")
        assertEquals("10000003", uid.displayToken())
        assertEquals("u10000003", uid.recipientKey())
        assertEquals("测试用户乙", name.displayToken())
        assertEquals("n测试用户乙", name.recipientKey())
    }

    @Test
    fun `participants excluding self filters self and drops system card`() {
        val detail = MessageThreadDetail(
            messages = listOf(
                MessageEntry(1, 10000002, 1_000, "标题", "你好", 0, emptyList()),
            ),
            nextPage = "",
            subjectBit = 0,
            users = mapOf(
                "0" to MessageUserCard(0, "#SYSTEM#", null, -1, 39, "系统账号"),
                "10000001" to MessageUserCard(10000001, "左牵黄", null, null, null, null),
                "10000002" to MessageUserCard(10000002, "bot", null, null, null, null),
            ),
        )
        val all = detail.participants
        assertEquals(2, all.size)
        assertFalse(all.any { it.uid == 0L })

        val others = detail.participantsExcludingSelf(10000001L)
        assertEquals(1, others.size)
        assertEquals(10000002L, others[0].uid)

        val nullSelf = detail.participantsExcludingSelf(null)
        assertEquals(2, nullSelf.size)
    }
}
