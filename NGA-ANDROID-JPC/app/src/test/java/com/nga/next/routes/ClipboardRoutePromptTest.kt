package com.nga.next.routes

import com.nga.next.ui.bbcode.NgaRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B1.8 剪贴板链接识别（[routeFromClipboardText] / [clipboardRouteLabel] / [ClipboardPromptMemory]）。
 *
 * 解析本身复用 16.8 的 `NgaUrlRoutes.parse`（另有 `NgaUrlRoutesTest` 22 条覆盖），这里只测
 * 「从一段剪贴板文本里挑目标」和「提示条文案 / 去重」这两层。
 */
class ClipboardRoutePromptTest {

    @Test
    fun `空剪贴板不提示`() {
        assertNull(routeFromClipboardText(null))
        assertNull(routeFromClipboardText(""))
        assertNull(routeFromClipboardText("   \n  "))
    }

    @Test
    fun `普通文本不提示`() {
        assertNull(routeFromClipboardText("今天晚饭吃什么"))
    }

    @Test
    fun `外链不提示`() {
        assertNull(routeFromClipboardText("https://example.com/read.php?tid=1"))
    }

    @Test
    fun `整段就是主题链接`() {
        assertEquals(
            NgaRoute.Topic(48111382),
            routeFromClipboardText("https://bbs.nga.cn/read.php?tid=48111382"),
        )
    }

    @Test
    fun `一句话加链接 取出链接`() {
        assertEquals(
            NgaRoute.Topic(48111382),
            routeFromClipboardText("看这个 https://bbs.nga.cn/read.php?tid=48111382 挺有意思"),
        )
    }

    @Test
    fun `标题换行加链接 取出链接`() {
        assertEquals(
            NgaRoute.User(10000003),
            routeFromClipboardText("测试用户乙\nhttps://bbs.nga.cn/nuke.php?func=ucp&uid=10000003"),
        )
    }

    @Test
    fun `实体转义过的链接仍能识别`() {
        assertEquals(
            NgaRoute.Topic(7, 890696567),
            routeFromClipboardText("https://bbs.nga.cn/read.php?tid=7&amp;pid=890696567"),
        )
    }

    @Test
    fun `负版面号按版面识别`() {
        assertEquals(
            NgaRoute.Forum(-10000004),
            routeFromClipboardText("https://bbs.nga.cn/thread.php?fid=-10000004"),
        )
    }

    @Test
    fun `只有 pid 的楼层链接 解析出 Floor 由宿主反查 tid`() {
        assertEquals(
            NgaRoute.Floor(890696567),
            routeFromClipboardText("https://bbs.nga.cn/read.php?pid=890696567"),
        )
    }

    @Test
    fun `同一个目标的中英文文案`() {
        assertEquals("主题 48111382", clipboardRouteLabel(NgaRoute.Topic(48111382)))
        assertEquals("版面 -7", clipboardRouteLabel(NgaRoute.Forum(-7)))
        assertEquals("用户 10000003", clipboardRouteLabel(NgaRoute.User(10000003)))
        assertEquals("楼层 1", clipboardRouteLabel(NgaRoute.Floor(1)))
    }

    @Test
    fun `同一条文本只提示一次`() {
        ClipboardPromptMemory.lastHandled = null
        assertTrue(ClipboardPromptMemory.shouldPrompt("https://bbs.nga.cn/read.php?tid=1"))
        ClipboardPromptMemory.lastHandled = "https://bbs.nga.cn/read.php?tid=1"
        assertFalse(ClipboardPromptMemory.shouldPrompt("  https://bbs.nga.cn/read.php?tid=1  "))
        assertTrue(ClipboardPromptMemory.shouldPrompt("https://bbs.nga.cn/read.php?tid=2"))
        // 空剪贴板永远不提示，也不要把 lastHandled 弄脏
        assertFalse(ClipboardPromptMemory.shouldPrompt(null))
        ClipboardPromptMemory.lastHandled = null
    }
}