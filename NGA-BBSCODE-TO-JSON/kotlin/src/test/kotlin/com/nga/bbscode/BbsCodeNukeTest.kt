/*
 * 6.11 处罚遮罩分级：文案 / 配色 / 级别判定，以及引擎 B 产出 HTML 的形态。
 * 事实源是官方 `bbscode.js:1389-1415` 的 `lesserNuke`（三种级别、两种颜色）。
 */

package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BbsCodeNukeTest {

    private fun html(src: String): String = renderBbsCodeHtml(parse(src).children)

    private fun nukeOf(src: String): NukeLevel {
        val tag = parse(src).children.filterIsInstance<TagNode>().first()
        return NukeLevel.of(tag)
    }

    @Test
    fun `级别判定与官方文案一致`() {
        val l1 = nukeOf("[lessernuke]隐藏内容[/lessernuke]")
        assertEquals(1, l1.level)
        assertEquals("用户因此帖中的发言被处罚", l1.text)
        assertTrue(l1.crimson)

        val l2 = nukeOf("[lessernuke2]隐藏内容[/lessernuke2]")
        assertEquals(2, l2.level)
        assertEquals("用户在主题中被处罚", l2.text)
        assertFalse(l2.crimson)

        val l3 = nukeOf("[lessernuke3]隐藏内容[/lessernuke3]")
        assertEquals(3, l3.level)
        assertEquals("被锁定账号发布的内容无法查看", l3.text)
        assertTrue(l3.crimson)
    }

    @Test
    fun `越界级别归 1`() {
        // 官方只认 1/2/3，其他一律按「发言被处罚」处理
        assertEquals(1, nukeOf("[lessernuke9]x[/lessernuke9]").level)
    }

    @Test
    fun `引擎 B 输出带级别与官方文案`() {
        val out2 = html("[lessernuke2]内容A[/lessernuke2]")
        assertTrue(out2.contains("lessernuke2"), "实际输出：$out2")
        assertTrue(out2.contains("用户在主题中被处罚"))
        assertTrue(out2.contains("sienna"))
        assertTrue(out2.contains("点击查看"))
        assertTrue(out2.contains("内容A"))

        val out3 = html("[lessernuke3]内容B[/lessernuke3]")
        assertTrue(out3.contains("被锁定账号发布的内容无法查看"))
        assertTrue(out3.contains("crimson"))
    }

    @Test
    fun `提及输出不带方括号`() {
        // `[@用户名]` 形态在官方 JS 里没有对应标签（服务端会转成 `[uid]`），能进 AST 的
        // 只有 `[at]名字[/at]` 与 `[at=名字]` 两种写法
        val out = html("[at]某人[/at]")
        assertTrue(out.contains(">@某人<"), "实际输出：$out")
        assertFalse(out.contains("[@某人]"))
    }
}
