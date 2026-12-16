package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑器抽出的纯函数单测：光标插入、GBK 字节 / 字数文案、BBS 面板映射、表情分组。
 *
 * 只测纯函数，不写 Compose instrumentation 测试；包裹选区的基础口径由 [BbCodeToolbarTest] 钉住，
 * 这里只验证面板映射是否正确调用了既有逻辑。
 */
class PostEditorLogicTest {

    // ---------- insertAtCursor ----------

    @Test
    fun `在文本中间插入表情码`() {
        val (text, caret) = insertAtCursor("ab cd", 2, "[s::1]")
        assertEquals("ab[s::1] cd", text)
        assertEquals(2 + "[s::1]".length, caret)
    }

    @Test
    fun `在文本末尾插入`() {
        val (text, caret) = insertAtCursor("abc", 3, "[i]x[/i]")
        assertEquals("abc[i]x[/i]", text)
        assertEquals(text.length, caret)
    }

    @Test
    fun `空串插入从 0 开始`() {
        val (text, caret) = insertAtCursor("", 0, "[s:a2:干杯]")
        assertEquals("[s:a2:干杯]", text)
        assertEquals(text.length, caret)
    }

    @Test
    fun `光标越界夹到文本长度`() {
        val (text, caret) = insertAtCursor("abc", 99, "[b]")
        assertEquals("abc[b]", text)
        assertEquals(text.length, caret)
    }

    // ---------- byteCountGbk ----------

    @Test
    fun `中文按双字节计`() {
        assertEquals(4, byteCountGbk("你好"))
    }

    @Test
    fun `ASCII 按单字节计`() {
        assertEquals(3, byteCountGbk("abc"))
    }

    @Test
    fun `中英混合按各自口径累加`() {
        // 你=2 字节，a=1，b=1，合计 4
        assertEquals(4, byteCountGbk("你ab"))
    }

    @Test
    fun `Int 码点重载与字符口径一致`() {
        assertEquals(1, byteCountGbk(65)) // 'A'
        assertEquals(2, byteCountGbk(0x4F60)) // 你
    }

    // ---------- postLengthHint ----------

    @Test
    fun `计数文案含字数与 GBK 字节`() {
        val hint = postLengthHint("你ab")
        assertTrue(hint.contains("3")) // 字数
        assertTrue(hint.contains("4")) // GBK 字节
        assertTrue(hint.contains("GBK"))
    }

    // ---------- BBS 面板映射 ----------

    @Test
    fun `加粗条目映射到 Bold 包裹`() {
        val entry = BBS_CODE_PANEL_ENTRIES.first { it.label == "加粗" }
        val action = entry.action as BbCodePanelAction.Wrap
        assertEquals(BbCodeWrap.Bold, action.wrap)
    }

    @Test
    fun `颜色条目是自定义红色标签`() {
        val entry = BBS_CODE_PANEL_ENTRIES.first { it.label == "颜色" }
        val custom = entry.action as BbCodePanelAction.Custom
        assertEquals("[color=red]", custom.open)
        assertEquals("[/color]", custom.close)
    }

    @Test
    fun `面板共 13 个常用条目`() {
        assertEquals(13, BBS_CODE_PANEL_ENTRIES.size)
    }

    @Test
    fun `Wrap 条目委托既有包裹逻辑包住选区`() {
        val entry = BBS_CODE_PANEL_ENTRIES.first { it.label == "加粗" }
        val edit = applyPanelEntry("abcdef", 1, 4, entry)
        assertEquals("a[b]bcd[/b]ef", edit.text)
    }

    @Test
    fun `Custom 条目无选区插入占位词并选中它`() {
        val entry = BBS_CODE_PANEL_ENTRIES.first { it.label == "颜色" }
        val edit = applyPanelEntry("", 0, 0, entry)
        assertEquals("[color=red]红色文字[/color]", edit.text)
        assertEquals("[color=red]".length, edit.selectionStart)
        assertEquals("[color=red]红色文字".length, edit.selectionEnd)
    }

    // ---------- 表情分组 ----------

    @Test
    fun `默认数字表情归入默认组`() {
        assertEquals("0", smileGroupKeyOf("[s::1]"))
    }

    @Test
    fun `命名表情按前缀归组`() {
        assertEquals("a2", smileGroupKeyOf("[s:a2:干杯]"))
        assertEquals("ac", smileGroupKeyOf("[s:ac:愁]"))
    }

    @Test
    fun `表情按官方分组归组并保持顺序`() {
        val groups = smileGroupsOf(
            mapOf(
                "[s::1]" to "u1",
                "[s:a2:干杯]" to "u2",
                "[s:ac:愁]" to "u3",
            ),
        )
        assertEquals(listOf("0", "ac", "a2"), groups.map { it.key })
    }
}
