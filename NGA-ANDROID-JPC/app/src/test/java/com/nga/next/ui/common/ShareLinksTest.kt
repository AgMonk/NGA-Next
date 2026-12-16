/*
 * ShareLinks 纯函数单测：主题 / 用户 / 版面 / 合集 / 楼层五种形态的官方链接与 BBCode 拼接，
 * 覆盖正常值、空名兜底、floorLink 的 pid/page 缺省组合，以及 BBCode 标签形态硬约束。
 *
 * 只测纯拼接；`copy` / `share` 依赖 Android Context，不在本单测覆盖范围。
 */

package com.nga.next.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinksTest {

    // ---- 主题 ----

    @Test
    fun `topicLink 拼出 read_php?tid=`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781",
            ShareLinks.topicLink(48077781),
        )
    }

    @Test
    fun `topicBbCode 正常标题用 tid 标签`() {
        assertEquals(
            "[tid=48077781]测试主题[/tid]",
            ShareLinks.topicBbCode(48077781, "测试主题"),
        )
    }

    @Test
    fun `topicBbCode 标题空退化成 主题 tid`() {
        assertEquals(
            "[tid=48077781]主题 48077781[/tid]",
            ShareLinks.topicBbCode(48077781, ""),
        )
        val bbCode = ShareLinks.topicBbCode(48077781, "  ")
        assertTrue(bbCode.contains("[tid="))
        assertFalse(bbCode.contains("[url="))
    }

    // ---- 用户 ----

    @Test
    fun `userLink 拼出 nuke_php?func=ucp&uid=`() {
        assertEquals(
            "https://bbs.nga.cn/nuke.php?func=ucp&uid=38941176",
            ShareLinks.userLink(38941176),
        )
    }

    @Test
    fun `userBbCode 正常用户名用 uid 标签`() {
        assertEquals(
            "[uid=38941176]某用户[/uid]",
            ShareLinks.userBbCode(38941176, "某用户"),
        )
    }

    @Test
    fun `userBbCode 用户名为空退化成 UID_uid`() {
        assertEquals(
            "[uid=38941176]UID:38941176[/uid]",
            ShareLinks.userBbCode(38941176, ""),
        )
        val bbCode = ShareLinks.userBbCode(38941176, "  ")
        assertTrue(bbCode.contains("[uid="))
        assertFalse(bbCode.contains("[url="))
    }

    // ---- 版面 ----

    @Test
    fun `forumLink 拼出 thread_php?fid=`() {
        assertEquals(
            "https://bbs.nga.cn/thread.php?fid=7",
            ShareLinks.forumLink(7),
        )
    }

    @Test
    fun `forumBbCode 正常版面名用 url 标签`() {
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?fid=7]NGA论坛[/url]",
            ShareLinks.forumBbCode(7, "NGA论坛"),
        )
    }

    @Test
    fun `forumBbCode 版面名为空退化成 版面 fid`() {
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?fid=7]版面 7[/url]",
            ShareLinks.forumBbCode(7, ""),
        )
        val bbCode = ShareLinks.forumBbCode(7, "  ")
        assertTrue(bbCode.contains("[url="))
        assertFalse(bbCode.contains("[fid="))
    }

    // ---- 合集 ----

    @Test
    fun `collectionLink 拼出 thread_php?stid=`() {
        assertEquals(
            "https://bbs.nga.cn/thread.php?stid=9001",
            ShareLinks.collectionLink(9001),
        )
    }

    @Test
    fun `collectionBbCode 正常合集名用 url 标签`() {
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?stid=9001]热门合集[/url]",
            ShareLinks.collectionBbCode(9001, "热门合集"),
        )
    }

    @Test
    fun `collectionBbCode 合集名为空退化成 合集 stid`() {
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?stid=9001]合集 9001[/url]",
            ShareLinks.collectionBbCode(9001, ""),
        )
        val bbCode = ShareLinks.collectionBbCode(9001, "  ")
        assertTrue(bbCode.contains("[url="))
        assertFalse(bbCode.contains("[stid="))
    }

    // ---- 楼层链接：pid / page 缺省组合 ----

    @Test
    fun `floorLink 带 pid 与 page`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781&page=3&pid=12345",
            ShareLinks.floorLink(48077781, pid = 12345, page = 3),
        )
    }

    @Test
    fun `floorLink pid 非正时不带 pid`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781&page=3",
            ShareLinks.floorLink(48077781, pid = 0, page = 3),
        )
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781&page=3",
            ShareLinks.floorLink(48077781, pid = -1, page = 3),
        )
    }

    @Test
    fun `floorLink page 非正时不带 page`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781&pid=12345",
            ShareLinks.floorLink(48077781, pid = 12345, page = 0),
        )
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781&pid=12345",
            ShareLinks.floorLink(48077781, pid = 12345, page = -2),
        )
    }

    @Test
    fun `floorLink pid page 都缺省时退化成 read_php?tid=`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781",
            ShareLinks.floorLink(48077781, pid = 0, page = 0),
        )
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781",
            ShareLinks.floorLink(48077781, pid = -1, page = -1),
        )
    }

    // ---- 楼层 BBCode ----

    @Test
    fun `floorBbCode pid 正常输出 pid 回复与 Re 标题`() {
        assertEquals(
            "[pid=12345]回复[/pid] [b]Re:标题[/b]",
            ShareLinks.floorBbCode(12345, 38941176, "标题"),
        )
    }

    @Test
    fun `floorBbCode pid 正常但标题空时只用前半段`() {
        assertEquals(
            "[pid=12345]回复[/pid]",
            ShareLinks.floorBbCode(12345, 38941176, ""),
        )
    }

    @Test
    fun `floorBbCode pid 缺失用 uid 兜底`() {
        assertEquals(
            "[uid=38941176]回复[/uid] [b]Re:标题[/b]",
            ShareLinks.floorBbCode(0, 38941176, "标题"),
        )
        assertEquals(
            "[uid=38941176]回复[/uid] [b]Re:标题[/b]",
            ShareLinks.floorBbCode(-1, 38941176, "标题"),
        )
    }

    @Test
    fun `floorBbCode pid uid 都非正时只剩粗体标题`() {
        assertEquals(
            "[b]Re:标题[/b]",
            ShareLinks.floorBbCode(0, 0, "标题"),
        )
        assertEquals(
            "[b]Re:标题[/b]",
            ShareLinks.floorBbCode(-1, -2, "标题"),
        )
    }

    @Test
    fun `floorBbCode pid uid 都非正且标题空时为空串`() {
        assertEquals("", ShareLinks.floorBbCode(0, 0, ""))
        assertEquals("", ShareLinks.floorBbCode(-1, -2, "  "))
    }

    // ---- 形态硬约束：主题 / 用户 / 楼层不用 [url=]，版面 / 合集不用 id 标签 ----

    @Test
    fun `形态硬约束 BBCode 标签选型正确`() {
        // 主题 / 用户：id 标签，不得出现 [url=
        val topic = ShareLinks.topicBbCode(1, "主题")
        assertTrue(topic.contains("[tid="))
        assertFalse(topic.contains("[url="))
        val user = ShareLinks.userBbCode(2, "用户")
        assertTrue(user.contains("[uid="))
        assertFalse(user.contains("[url="))

        // 版面 / 合集：只能 [url=]，不得出现 [fid= / [stid=
        val forum = ShareLinks.forumBbCode(3, "版面")
        assertTrue(forum.contains("[url="))
        assertFalse(forum.contains("[fid="))
        val collection = ShareLinks.collectionBbCode(4, "合集")
        assertTrue(collection.contains("[url="))
        assertFalse(collection.contains("[stid="))

        // 楼层：pid / uid 标签，不得出现 [url=
        val floor = ShareLinks.floorBbCode(5, 6, "标题")
        assertTrue(floor.contains("[pid="))
        assertFalse(floor.contains("[url="))
        val floorUidFallback = ShareLinks.floorBbCode(0, 6, "标题")
        assertTrue(floorUidFallback.contains("[uid="))
        assertFalse(floorUidFallback.contains("[url="))
    }
}
