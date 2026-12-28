/*
 * 16.8 站内链接改写：`bbs.nga.cn/read.php?tid=…` 这类地址 → 站内路由。
 *
 * 纯解析、无 Compose，跳转决策留给宿主（TopicReadScreen 的 openAnyUrl）。
 */

package com.nga.next.ui.bbcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NgaUrlRoutesTest {

    @Test
    fun `主题链接 带不带 pid 都能认出`() {
        assertEquals(NgaRoute.Topic(48077781), NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?tid=48077781"))
        assertEquals(
            NgaRoute.Topic(48077781, 12345),
            NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?tid=48077781&pid=12345#pidAnchor"),
        )
        // 参数顺序无关
        assertEquals(
            NgaRoute.Topic(48077781, 12345),
            NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?pid=12345&tid=48077781"),
        )
    }

    @Test
    fun `只有 pid 的老帖链接`() {
        assertEquals(NgaRoute.Floor(12345), NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?pid=12345"))
    }

    @Test
    fun `版面 用户 链接`() {
        assertEquals(NgaRoute.Forum(7), NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?fid=7"))
        assertEquals(
            NgaRoute.User(38941176),
            NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?func=ucp&uid=38941176"),
        )
        assertEquals(
            NgaRoute.User(42),
            NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?__lib=ucp&uid=42&other=1"),
        )
        assertEquals(NgaRoute.User(9), NgaUrlRoutes.parse("https://bbs.nga.cn/space.php?uid=9"))
    }

    @Test
    fun `历史域名与子域名算站内`() {
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("http://nga.178.com/read.php?tid=1"))
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("https://bbs.ngacn.cc/read.php?tid=1"))
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?tid=1"))
    }

    @Test
    fun `站外地址与不可路由形态返回 null`() {
        assertNull(NgaUrlRoutes.parse("https://example.com/read.php?tid=1"))
        assertNull(NgaUrlRoutes.parse("https://img.nga.cn/attachments/a.jpg"))
        assertNull(NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?__lib=login"))
        assertNull(NgaUrlRoutes.parse(""))
        assertNull(NgaUrlRoutes.parse(null))
        assertNull(NgaUrlRoutes.parse("不是链接"))
    }

    @Test
    fun `uid 为负数时取绝对值 零给 null`() {
        assertEquals(NgaRoute.User(7), NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?func=ucp&uid=-7"))
        assertNull(NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?func=ucp&uid=0"))
    }

    @Test
    fun `负版面号能识别 零与非数字给 null`() {
        assertEquals(NgaRoute.Forum(-7), NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?fid=-7"))
        assertEquals(NgaRoute.Forum(-10000004), NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?fid=-10000004"))
        assertNull(NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?fid=0"))
        assertNull(NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?fid=abc"))
    }

    @Test
    fun `二次转义的 query 参数实体还原后再解析`() {
        assertEquals(
            NgaRoute.User(10000003),
            NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?func=ucp&amp;uid=10000003"),
        )
        assertEquals(
            NgaRoute.Topic(123, 456),
            NgaUrlRoutes.parse("https://bbs.nga.cn/read.php?tid=123&amp;pid=456"),
        )
    }

    @Test
    fun `多层转义的 amp 解到不动点`() {
        assertEquals(
            NgaRoute.User(10000003),
            NgaUrlRoutes.parse("https://bbs.nga.cn/nuke.php?func=ucp&amp;amp;uid=10000003"),
        )
    }

    // ==================== 2026-12-18：站内相对形态（`/xxx.php`） ====================

    @Test
    fun `不带域名的站内相对地址也能识别`() {
        // 画像分析导出的 `[url=]` 就是这种写法，不能再当外链丢浏览器
        assertEquals(NgaRoute.Forum(650), NgaUrlRoutes.parse("/thread.php?fid=650"))
        assertEquals(NgaRoute.Forum(-10000004), NgaUrlRoutes.parse("/thread.php?fid=-10000004"))
        assertEquals(NgaRoute.Topic(47928797), NgaUrlRoutes.parse("/read.php?tid=47928797"))
        assertEquals(NgaRoute.Topic(47928797, 890499975), NgaUrlRoutes.parse("/read.php?tid=47928797&pid=890499975"))
        assertEquals(NgaRoute.Floor(890499975), NgaUrlRoutes.parse("/read.php?pid=890499975"))
        assertEquals(NgaRoute.User(10000001), NgaUrlRoutes.parse("/nuke.php?func=ucp&uid=10000001"))
        assertEquals(NgaRoute.User(10000001), NgaUrlRoutes.parse("/space.php?uid=10000001"))
    }

    @Test
    fun `相对形态的三种前缀都认`() {
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("/read.php?tid=1"))
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("./read.php?tid=1"))
        assertEquals(NgaRoute.Topic(1), NgaUrlRoutes.parse("read.php?tid=1"))
    }

    @Test
    fun `合集 stid 走合集通道 并给出 fid 镜像`() {
        assertEquals(NgaRoute.Forum(fid = -61285727, stid = 61285727), NgaUrlRoutes.parse("/thread.php?stid=61285727"))
        assertEquals(
            NgaRoute.Forum(fid = -61285727, stid = 61285727),
            NgaUrlRoutes.parse("https://bbs.nga.cn/thread.php?stid=61285727"),
        )
        assertEquals(
            NgaRoute.Forum(fid = 650, stid = 61285727),
            NgaUrlRoutes.parse("/thread.php?fid=650&stid=61285727"),
        )
    }

    @Test
    fun `相对形态也必须是官方入口脚本`() {
        assertNull(NgaUrlRoutes.parse("/index.php?tid=1"))
        assertNull(NgaUrlRoutes.parse("/read.phpx?tid=1"))
        assertNull(NgaUrlRoutes.parse("/read.php"))
        assertNull(NgaUrlRoutes.parse("/thread.php?fid=0"))
    }
}
