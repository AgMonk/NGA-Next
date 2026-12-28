/*
 * A06 智能发帖优化纯函数单测（[SmartPost] / 顶层 replace* 与 prefill / submit 入口）。
 *
 * 口径对齐旧 App `PostActivity.kt:540-615`：250 字阈值、长引用折叠、
 * 回复模板去括号、超长正文外层包 `[quote]`；开关关闭时全部原样。
 */

package com.nga.next.ui.post

import com.nga.next.viewmodel.QuickReplyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPostTest {

    private fun quoteScaffold(group: String) = "[b]Post by [uid=123]名字[/uid][/b]\n\n$group[/quote]"

    // ---------- replaceReply ----------

    @Test
    fun `replaceReply 去掉模板片段里的左右括号`() {
        val input =
            "[b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] (2026-12-09 21:32)[/b]\n\n正文"
        val out = requireNotNull(replaceReply(input))
        assertFalse(out.contains("("))
        assertFalse(out.contains(")"))
        assertTrue(out.contains("2026-12-09 21:32"))
        assertTrue(out.contains("Reply to"))
    }

    // ---------- replaceQuote ----------

    @Test
    fun `replaceQuote 引用分组不足 250 字原样保留`() {
        val group = "短引用内容"
        val input = quoteScaffold(group)
        assertEquals(input, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 引用分组超过 250 字套 collapse 折叠`() {
        val group = "测".repeat(251)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("[collapse=引用内容已折叠]$group[/collapse]")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 长分组含未闭合 collapse 时从开标签截断替换`() {
        val group = "[collapse]折叠开头" + "测".repeat(236)
        assertEquals(SMART_POST_CONTENT_LIMIT, group.length)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("[del]~折叠内容已被截断~[/del]")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 闭标签多于开标签时同样从第一个开标签截断`() {
        val base = "开头[collapse]内容[/collapse]尾[/collapse]"
        val group = base + "测".repeat(SMART_POST_CONTENT_LIMIT - base.length)
        assertEquals(SMART_POST_CONTENT_LIMIT, group.length)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("开头[del]~折叠内容已被截断~[/del]")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 最后闭标签超过 250 时截断到该闭标签末尾`() {
        val group = "前缀[collapse]内容[/collapse]" + "测".repeat(230) + "[/collapse]尾巴"
        assertTrue(group.length > SMART_POST_CONTENT_LIMIT)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("前缀[del]~折叠内容已被截断~[/del]尾巴")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 长分组已闭合的 collapse 保持原样`() {
        val group = "[collapse]折叠块[/collapse]" + "测".repeat(250)
        assertTrue(group.length > SMART_POST_CONTENT_LIMIT)
        val input = quoteScaffold(group)
        assertEquals(input, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 服务端截断切在 collapse 闭合标签中间时替换为截断提示`() {
        // 实测 pid=891230607：服务端 quote 预填按 250 字截断，原文自带 [collapse] 且
        // 恰好把 `[/collapse]` 截成半截；数量不一致，保留折叠前正文并替换为截断提示。
        val prefix = "前缀\n"
        val group = prefix + "[collapse]" + "测".repeat(227) + "[/collapse"
        assertEquals(SMART_POST_CONTENT_LIMIT, group.length)
        val input = quoteScaffold(group)
        val expected = quoteScaffold(prefix + "[del]~折叠内容已被截断~[/del]")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 服务端截断切在 collapse 闭合标签更早位置时也替换为截断提示`() {
        // 截断点可能落在 `[/collapse]` 的任意位置，例如只剩 `[/colla`
        val group = "[collapse]" + "测".repeat(233) + "[/colla"
        assertEquals(SMART_POST_CONTENT_LIMIT, group.length)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("[del]~折叠内容已被截断~[/del]")
        assertEquals(expected, replaceQuote(input))
    }

    @Test
    fun `replaceQuote 服务端截断开标签中间时丢弃残片并套折叠`() {
        val group = "测".repeat(244) + "[colla"
        assertEquals(SMART_POST_CONTENT_LIMIT, group.length)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("[collapse=引用内容已折叠]" + "测".repeat(244) + "[/collapse]")
        assertEquals(expected, replaceQuote(input))
    }

    // ---------- replacePostContent（提交包装） ----------

    @Test
    fun `replacePostContent 不足 250 字原样返回`() {
        val input = "短正文"
        assertEquals(input, replacePostContent(input))
    }

    @Test
    fun `replacePostContent 正好 250 字纯正文包一层 quote`() {
        val input = "字".repeat(SMART_POST_CONTENT_LIMIT)
        val expected = "[quote]\n$input\n[/quote]"
        assertEquals(expected, replacePostContent(input))
    }

    @Test
    fun `replacePostContent 超过 250 字纯正文包一层 quote`() {
        val input = "字".repeat(251)
        val expected = "[quote]\n$input\n[/quote]"
        assertEquals(expected, replacePostContent(input))
    }

    @Test
    fun `replacePostContent 剥离模板与引用后不足 250 字不包 quote`() {
        val scaffold = "[b]Reply to [tid=1]Topic[/tid] Post by [uid=1]a[/uid] (2026-12-17 12:00)[/b]\n\n"
        val quoteBlock = "[quote]" + "引".repeat(300) + "[/quote]"
        val input = scaffold + quoteBlock + "我的回复"
        assertTrue(input.length > SMART_POST_CONTENT_LIMIT)
        assertEquals(input, replacePostContent(input))
    }

    // ---------- 开关入口 ----------

    @Test
    fun `smartPostSubmit 开关关闭时超长正文原样返回`() {
        val input = "字".repeat(300)
        assertEquals(input, smartPostSubmit(input, enabled = false))
    }

    @Test
    fun `smartPostSubmit 开关开启时长正文包 quote`() {
        val input = "字".repeat(300)
        assertEquals("[quote]\n$input\n[/quote]", smartPostSubmit(input, enabled = true))
    }

    @Test
    fun `smartPostPrefill 开关关闭时原样返回 null 归空串`() {
        val input = "[b]Reply to [tid=1]T[/tid] Post by [uid=1]a[/uid] (2026-12-17 12:00)[/b]正文"
        assertEquals(input, smartPostPrefill(input, enabled = false))
        assertEquals("", smartPostPrefill(null, enabled = false))
    }

    @Test
    fun `smartPostPrefill 开启时串联引用折叠与模板去括号`() {
        val longGroup = "测".repeat(251)
        val input = buildString {
            append(quoteScaffold(longGroup))
            append("\n\n")
            append("[b]Reply to [tid=1]T[/tid] Post by [uid=2]b[/uid] (2026-12-17 12:00)[/b]")
        }
        val out = smartPostPrefill(input, enabled = true)
        // 长引用已折叠
        assertTrue(out.contains("[collapse=引用内容已折叠]"))
        assertTrue(out.contains("[/collapse]"))
        // 回复模板括号已去除
        assertFalse(out.contains("("))
        assertFalse(out.contains(")"))
    }

    @Test
    fun `smartPostPrefill 开启时 null 输入返回空串`() {
        assertEquals("", smartPostPrefill(null, enabled = true))
    }

    @Test
    fun `旧引用草稿加载时补跑预填优化会截断未闭合 collapse`() {
        val prefix = "前缀\n"
        val oldDraft = quoteScaffold(prefix + "[collapse]" + "测".repeat(227) + "[/collapse")
        assertEquals(
            quoteScaffold(prefix + "[del]~折叠内容已被截断~[/del]"),
            normalizeReplyDraftContent(QuickReplyKind.QUOTE, oldDraft, smartPostPrefillEnabled = true),
        )
    }

    @Test
    fun `贴条草稿不参与预填优化`() {
        val input = "评论草稿 " + "字".repeat(300)
        assertEquals(input, normalizeReplyDraftContent(QuickReplyKind.COMMENT, input, smartPostPrefillEnabled = true))
    }
}
