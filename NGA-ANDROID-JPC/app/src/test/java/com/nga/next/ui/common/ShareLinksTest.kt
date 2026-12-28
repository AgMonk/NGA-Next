/*
 * ShareLinks 纯函数单测：主题 / 用户 / 版面 / 合集 / 楼层五种形态的官方链接与 BBCode 拼接，
 * 覆盖正常值、空名兜底、楼层链接仅 pid，以及 BBCode 标签形态硬约束（对齐 00-conventions §9.61）。
 *
 * 只测纯拼接；`copy` 依赖 Android Context，不在本单测覆盖范围。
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
    fun `topicBbCode 标题空退化成 主题`() {
        assertEquals(
            "[tid=48077781]主题[/tid]",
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

    // ---- 图片（大图查看器复制 BBCode）----

    @Test
    fun `imageBbCode 用 img 标签包裹地址 站内附件转相对路径`() {
        assertEquals(
            "[img]./mon_202105/06/test.jpg[/img]",
            ShareLinks.imageBbCode("https://img.nga.cn/attachments/mon_202105/06/test.jpg"),
        )
        // 外站绝对地址原样保留（仅 trim）
        assertEquals(
            "[img]https://example.com/a.png[/img]",
            ShareLinks.imageBbCode("  https://example.com/a.png  "),
        )
    }

    // ---- 楼层链接：只带 pid（可见楼层必有 pid） ----

    @Test
    fun `floorLink 只拼 read_php?pid=`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?pid=12345",
            ShareLinks.floorLink(12345),
        )
    }

    // ---- 主楼 pid=0 回退（真机回归：read.php 主楼 __R.pid=0） ----

    @Test
    fun `主楼 pid=0 的楼层链接回退为 read_php?tid=`() {
        assertEquals(
            "https://bbs.nga.cn/read.php?tid=48077781",
            ShareLinks.floorLink(0, 48077781),
        )
    }

    @Test
    fun `主楼 pid=0 的楼层 BBCode 回退为主题 tid 标签`() {
        assertEquals(
            "[tid=48077781]测试主题[/tid]",
            ShareLinks.floorBbCode(48077781, 0, 38941176, "某用户", "测试主题"),
        )
    }

    // ---- 楼层 BBCode ----

    @Test
    fun `floorBbCode 输出 用户名 在 主题标题 的回复 pid`() {
        assertEquals(
            "[pid=12345]某用户 在 标题 的回复 12345[/pid]",
            ShareLinks.floorBbCode(
                tid = 48077781, pid = 12345, uid = 38941176,
                name = "某用户", title = "标题",
            ),
        )
    }

    @Test
    fun `floorBbCode 用户名为空退化成 UID_uid`() {
        assertEquals(
            "[pid=12345]UID:38941176 在 标题 的回复 12345[/pid]",
            ShareLinks.floorBbCode(
                tid = 48077781, pid = 12345, uid = 38941176,
                name = "", title = "标题",
            ),
        )
    }

    @Test
    fun `floorBbCode 标题为空退化成 主题`() {
        assertEquals(
            "[pid=12345]某用户 在 主题 的回复 12345[/pid]",
            ShareLinks.floorBbCode(
                tid = 48077781, pid = 12345, uid = 38941176,
                name = "某用户", title = "  ",
            ),
        )
    }

    @Test
    fun `floorBbCode 用户名与标题都为空时双兜底`() {
        assertEquals(
            "[pid=12345]UID:38941176 在 主题 的回复 12345[/pid]",
            ShareLinks.floorBbCode(
                tid = 48077781, pid = 12345, uid = 38941176,
                name = "", title = "",
            ),
        )
    }

    // ---- 链接型 BBCode 内文案统一剥任意位置 [***] 话题标签 ----

    @Test
    fun `链接 BBCode 文案剥离任意位置话题标签`() {
        assertEquals(
            "[tid=48077781]测试主题[/tid]",
            ShareLinks.topicBbCode(48077781, "[有剧透][攻略] 测试主题"),
        )
        assertEquals(
            "[tid=48077781]测试主题[/tid]",
            ShareLinks.topicBbCode(48077781, "测试[有剧透]主题"),
        )
        assertEquals(
            "[pid=12345]某用户 在 测试主题 的回复 12345[/pid]",
            ShareLinks.floorBbCode(
                tid = 48077781, pid = 12345, uid = 38941176,
                name = "[标签]某用户", title = "[有剧透]测试主题",
            ),
        )
        // 主楼 pid=0 回退到 [tid=] 时同样剥标签
        assertEquals(
            "[tid=48077781]测试主题[/tid]",
            ShareLinks.floorBbCode(48077781, 0, 38941176, "某用户", "[有剧透]测试主题"),
        )
        assertEquals(
            "[uid=38941176]某用户[/uid]",
            ShareLinks.userBbCode(38941176, "[标签]某用户"),
        )
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?fid=7]NGA论坛[/url]",
            ShareLinks.forumBbCode(7, "[公告]NGA论坛"),
        )
        assertEquals(
            "[url=https://bbs.nga.cn/thread.php?stid=9001]热门合集[/url]",
            ShareLinks.collectionBbCode(9001, "[公告]热门合集"),
        )
    }

    @Test
    fun `链接 BBCode 文案整条只有标签时退化为 主题`() {
        assertEquals(
            "[tid=48077781]主题[/tid]",
            ShareLinks.topicBbCode(48077781, "[有剧透]"),
        )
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

        // 楼层：pid 标签，不得出现 [url=；用户名兜底走 UID: 而非 [uid=] 标签
        val floor = ShareLinks.floorBbCode(5, 12345, 6, "某用户", "标题")
        assertTrue(floor == "[pid=12345]某用户 在 标题 的回复 12345[/pid]")
        assertFalse(floor.contains("[url="))
        assertFalse(floor.contains("[uid="))
    }
}
