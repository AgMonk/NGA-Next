/*
 * A06 智能发帖优化纯函数单测（[SmartPost] / 顶层 replace* 与 prefill / submit 入口）。
 *
 * 口径对齐旧 App `PostActivity.kt:540-615`：250 字阈值、长引用折叠、未闭合折叠补闭合、
 * 回复模板去括号、用户名 1024 清理、超长正文外层包 `[quote]`；开关关闭时全部原样。
 */

package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPostTest {

    private fun quoteScaffold(group: String) = "[b]Post by [uid=123]名字[/uid][/b]\n\n$group[/quote]"

    // ---------- replace1024 ----------

    @Test
    fun `replace1024 命中 uid 片段时去掉 1024`() {
        val input = "前缀 [uid=10086]昵称1024后缀[/uid] 后缀"
        assertEquals("前缀 [uid=10086]昵称后缀[/uid] 后缀", replace1024(input))
    }

    @Test
    fun `replace1024 无 1024 时原样返回`() {
        val input = "[uid=10086]昵称[/uid] 正文"
        assertEquals(input, replace1024(input))
    }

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
    fun `replaceQuote 长分组含未闭合 collapse 时补闭合标签`() {
        // 含 `[collapse` 但不含 `[/collapse]`，长度 > 250 → 分组后补 `[/collapse]`
        val group = "[collapse]折叠开头" + "测".repeat(240)
        assertTrue(group.length > SMART_POST_CONTENT_LIMIT)
        val input = quoteScaffold(group)
        val expected = quoteScaffold("$group[/collapse]")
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
    fun `smartPostPrefill 开启时按 1024 清理 引用折叠 模板去括号串联`() {
        val longGroup = "测".repeat(251)
        val input = buildString {
            append("[uid=10086]昵称1024[/uid]")
            append("\n\n")
            append(quoteScaffold(longGroup))
            append("\n\n")
            append("[b]Reply to [tid=1]T[/tid] Post by [uid=2]b[/uid] (2026-12-17 12:00)[/b]")
        }
        val out = smartPostPrefill(input, enabled = true)
        // 1024 已清理
        assertFalse(out.contains("1024"))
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
}
