package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑器底部工具条纯逻辑单测（[postToolBarItems] / [PostToolPanelState] 转移 / BBS 条目重排）。
 *
 * 对齐旧 App `PostActivity.kt:120-125` 的 `bottomToolFragments` 顺序与 `onTabSelected` /
 * `onTabReselected` / `iv_down` 收起行为；不写 Compose instrumentation 测试。
 */
class PostToolBarTest {

    // ---------- postToolBarItems：组成 / 顺序 / 槽位挂出 ----------

    @Test
    fun `槽位齐备时按旧 App 顺序挂出四个按钮`() {
        val items = postToolBarItems(attachmentAvailable = true, categoryAvailable = true)
        assertEquals(
            listOf(PostToolId.Emoji, PostToolId.Code, PostToolId.Attachment, PostToolId.Category),
            items.map { it.id },
        )
        assertEquals(listOf("表情", "代码", "附件", "话题标签"), items.map { it.label })
    }

    @Test
    fun `无附件无分类时只剩表情与代码`() {
        val items = postToolBarItems(attachmentAvailable = false, categoryAvailable = false)
        assertEquals(listOf(PostToolId.Emoji, PostToolId.Code), items.map { it.id })
    }

    @Test
    fun `仅附件可用时第三项是附件`() {
        val items = postToolBarItems(attachmentAvailable = true, categoryAvailable = false)
        assertEquals(listOf(PostToolId.Emoji, PostToolId.Code, PostToolId.Attachment), items.map { it.id })
    }

    @Test
    fun `仅分类可用时第三项是分类`() {
        val items = postToolBarItems(attachmentAvailable = false, categoryAvailable = true)
        assertEquals(listOf(PostToolId.Emoji, PostToolId.Code, PostToolId.Category), items.map { it.id })
    }

    // ---------- 面板状态转移：展开 / 选中 / 收起 ----------

    @Test
    fun `点按按钮展开并选中对应页`() {
        val state = PostToolPanelState.Collapsed.onToolTapped(2)
        assertTrue(state.visible)
        assertEquals(2, state.selectedIndex)
    }

    @Test
    fun `重复点当前页不折叠 保持展开并停在该页`() {
        // 旧 App onTabReselected 仍走 showViewPager2()，只有 iv_down 收起。
        val state = PostToolPanelState(visible = true, selectedIndex = 1).onToolTapped(1)
        assertTrue(state.visible)
        assertEquals(1, state.selectedIndex)
    }

    @Test
    fun `收起面板保留选中页 再次展开回到上次页`() {
        val collapsed = PostToolPanelState(visible = true, selectedIndex = 3).collapse()
        assertFalse(collapsed.visible)
        assertEquals(3, collapsed.selectedIndex)

        val reopened = collapsed.onToolTapped(3)
        assertTrue(reopened.visible)
        assertEquals(3, reopened.selectedIndex)
    }

    // ---------- BBS 代码面板：旧 App 顺序重排 ----------

    @Test
    fun `合并清单含基础条目与旧 App 补充条目`() {
        assertEquals(12, BBS_CODE_PANEL_ENTRIES.size)
        assertEquals(3, EXTRA_BBS_CODE_PANEL_ENTRIES.size)
        assertEquals(15, ALL_BBS_CODE_PANEL_ENTRIES.size)
    }

    @Test
    fun `命中旧顺序的条目按旧 App 顺序排在前面`() {
        val ordered = orderedBbsCodeEntries(ALL_BBS_CODE_PANEL_ENTRIES)
        assertEquals(BBS_CODE_OLD_APP_ORDER, ordered.take(BBS_CODE_OLD_APP_ORDER.size).map { it.label })
    }

    @Test
    fun `旧顺序之外的既有能力条目追加在后并保持原相对顺序`() {
        val ordered = orderedBbsCodeEntries(ALL_BBS_CODE_PANEL_ENTRIES)
        val leftover = ordered.drop(BBS_CODE_OLD_APP_ORDER.size).map { it.label }
        assertEquals(listOf("对齐", "代码", "图片"), leftover)
    }

    @Test
    fun `空清单重排返回空`() {
        assertTrue(orderedBbsCodeEntries(emptyList()).isEmpty())
    }

    // ---------- 补充条目的插入动作 ----------

    @Test
    fun `列表裸串插入光标处 光标落到骨架之后`() {
        val entry = EXTRA_BBS_CODE_PANEL_ENTRIES.first { it.label == "列表" }
        val edit = applyPanelEntry("ab", 2, 2, entry)
        assertEquals("ab[list]\n[*]\n[*]\n[*]\n[/list]", edit.text)
        assertEquals(2 + "[list]\n[*]\n[*]\n[*]\n[/list]".length, edit.selectionStart)
        assertEquals(edit.selectionStart, edit.selectionEnd)
    }

    @Test
    fun `列表裸串替换选中片段`() {
        val entry = EXTRA_BBS_CODE_PANEL_ENTRIES.first { it.label == "列表" }
        val edit = applyPanelEntry("abc", 1, 2, entry)
        assertEquals("a[list]\n[*]\n[*]\n[*]\n[/list]c", edit.text)
    }

    @Test
    fun `骰子无选区插入占位词并选中它`() {
        val entry = EXTRA_BBS_CODE_PANEL_ENTRIES.first { it.label == "骰子" }
        val edit = applyPanelEntry("", 0, 0, entry)
        assertEquals("[dice]1d100[/dice]", edit.text)
        assertEquals("[dice]".length, edit.selectionStart)
        assertEquals("[dice]1d100".length, edit.selectionEnd)
    }

    @Test
    fun `段落标题包裹选区`() {
        val entry = EXTRA_BBS_CODE_PANEL_ENTRIES.first { it.label == "段落标题" }
        val edit = applyPanelEntry("abcdef", 1, 4, entry)
        assertEquals("a[h]bcd[/h]ef", edit.text)
    }

    // ---------- 长按选择器：纯函数与条目挂载 ----------

    @Test
    fun `骰子片段按点数面数拼接`() {
        assertEquals("[dice]3d20[/dice]", diceSnippet(count = 3, range = 20))
    }

    @Test
    fun `骰子点数或面数非法返回 null`() {
        assertEquals(null, diceSnippet(count = 0, range = 100))
        assertEquals(null, diceSnippet(count = 1, range = 0))
        assertEquals(null, diceSnippet(count = -2, range = 6))
    }

    @Test
    fun `多个骰子以加号拼接`() {
        assertEquals(
            "[dice]1d100+2d50[/dice]",
            diceSnippet(listOf(DiceTerm(1, 100), DiceTerm(2, 50))),
        )
        assertEquals(null, diceSnippet(emptyList()))
    }

    @Test
    fun `骰子输入取整并夹在合法范围`() {
        assertEquals(DiceTerm(10, 2), diceTermOf("99", "1"))
        assertEquals(DiceTerm(1, 100000), diceTermOf("", "999999"))
        assertEquals(DiceTerm(2, 100), diceTermOf("2.4", "100"))
        assertEquals(DiceTerm(1, 2), diceTermOf("abc", "-5"))
    }

    @Test
    fun `颜色开标签带 hex`() {
        assertEquals("[color=#ff0000]", colorColorTag("#ff0000"))
    }

    @Test
    fun `颜色条目挂颜色选择器长按`() {
        val entry = BBS_CODE_PANEL_ENTRIES.first { it.label == "颜色" }
        assertEquals(BbsCodeLongAction.ColorPicker, entry.longAction)
    }

    @Test
    fun `骰子条目挂骰子选择器长按`() {
        val entry = EXTRA_BBS_CODE_PANEL_ENTRIES.first { it.label == "骰子" }
        assertEquals(BbsCodeLongAction.DicePicker, entry.longAction)
    }

    @Test
    fun `代码面板条目均带独立图标（icon 加文字）`() {
        // 对齐旧 App PostBbsCodeModel.icon：颜色/字号/引用/折叠/链接/删除线/粗体/下划线/斜体/段落标题/列表/骰子
        val expected = mapOf(
            "颜色" to BbCodeIcon.Color,
            "字号" to BbCodeIcon.Size,
            "引用" to BbCodeIcon.Quote,
            "折叠" to BbCodeIcon.Collapse,
            "链接" to BbCodeIcon.Link,
            "删除线" to BbCodeIcon.Strike,
            "加粗" to BbCodeIcon.Bold,
            "下划线" to BbCodeIcon.Underline,
            "斜体" to BbCodeIcon.Italic,
            "段落标题" to BbCodeIcon.Header,
            "列表" to BbCodeIcon.List,
            "骰子" to BbCodeIcon.Dice,
        )
        ALL_BBS_CODE_PANEL_ENTRIES.forEach { entry ->
            val want = expected[entry.label]
            if (want != null) assertEquals("${entry.label} 图标", want, entry.icon)
            // 非旧 App 条目也必须有明确图标（不得落到默认占位）
            else assertTrue("${entry.label} 缺图标", entry.icon != BbCodeIcon.Quote || entry.label == "引用")
        }
        assertEquals(ALL_BBS_CODE_PANEL_ENTRIES.size, ALL_BBS_CODE_PANEL_ENTRIES.map { it.icon }.toSet().size)
    }
}
