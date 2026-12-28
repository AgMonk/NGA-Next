package com.nga.next.ui.floor

import com.nga.webapi.model.AlterInfoParser
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 操作记录展示文案测试（7.12）。
 *
 * 文案口径对齐 web-vite `TopicReplyItem.vue` 的「操作记录」块；数值以
 * [com.nga.webapi.model.AlterInfoParser] 解析出的**实际变化量**为准。
 */
class AlterLogTextTest {

    private fun logOf(alterinfo: String) =
        AlterInfoParser.parse(alterinfo).logs.first()

    private fun textOf(alterinfo: String) = alterLogText(logOf(alterinfo))

    @Test
    fun `处罚徽标与文案`() {
        val log = logOf("[L6 0 0 300 20 不合适的内容]")
        assertEquals("处罚", alterLogLabel(log))
        assertEquals("✗", alterLogIcon(log))
        assertEquals("禁言 6 天 · 扣除声望 300 · 扣除威望 2 · 理由：不合适的内容", alterLogText(log))
    }

    @Test
    fun `处罚带版面与金钱`() {
        assertEquals("版面 650 · 禁言 2 天 · 扣除 2G · 理由：甲", textOf("[L2 650 2 0 0 甲]"))
    }

    @Test
    fun `扣分用扣字 加分用加字`() {
        val down = logOf("[A-300 0 0 45684785 要点脸吧]")
        assertEquals("扣分", alterLogLabel(down))
        assertEquals("✗", alterLogIcon(down))
        assertEquals("-300 声望 · 理由：要点脸吧", alterLogText(down))

        val up = logOf("[A100 0 0 45684785 表扬]")
        assertEquals("加分", alterLogLabel(up))
        assertEquals("✓", alterLogIcon(up))
        assertEquals("+100 声望 · 理由：表扬", alterLogText(up))
    }

    @Test
    fun `声望为零时徽标为评分`() {
        val log = logOf("[A0 0 0 45684785 平评]")
        assertEquals("评分", alterLogLabel(log))
        assertEquals("✓", alterLogIcon(log))
        assertEquals("理由：平评", alterLogText(log))
    }

    @Test
    fun `取消处罚文案带备注`() {
        val log = logOf("[U0 0 0 UB105]")
        assertEquals("取消处罚", alterLogLabel(log))
        assertEquals("↺", alterLogIcon(log))
        assertEquals("UB105", alterLogText(log))
    }

    @Test
    fun `取消处罚备注为 UM 时显示解除禁言`() {
        assertEquals("解除禁言", textOf("[U0 0 0 UM]"))
    }

    @Test
    fun `未识别类型原样展示`() {
        val log = logOf("[X1 2 3 未知段]")
        assertEquals("操作", alterLogLabel(log))
        assertEquals("[X1 2 3 未知段]", alterLogText(log))
    }
}
