/*
 * A14 深链解析：系统 intent / 分享链接 → 站内路由。
 *
 * 纯 JVM 单测：不依赖 Robolectric / android.net.Uri，覆盖主流形态、host 白名单、
 * page/pid/fragment、nga:// scheme、相对路径与各类非法输入。
 */

package com.nga.next.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkTest {

    // ---------- read.php 主题链接 ----------

    @Test
    fun `read_php 基础主题链接`() {
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123"),
        )
    }

    @Test
    fun `read_php 带 page 与 pid 查询参数`() {
        assertEquals(
            DeepLinkTarget.Topic(123, page = 2, pid = 456),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123&page=2&pid=456"),
        )
    }

    @Test
    fun `read_php 参数顺序无关`() {
        assertEquals(
            DeepLinkTarget.Topic(123, page = 2, pid = 456),
            parseDeepLink("https://bbs.nga.cn/read.php?pid=456&tid=123&page=2"),
        )
    }

    @Test
    fun `fragment pid123 作为楼层定位`() {
        assertEquals(
            DeepLinkTarget.Topic(123, pid = 456),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123#pid456"),
        )
    }

    @Test
    fun `query pid 优先于 fragment pid`() {
        assertEquals(
            DeepLinkTarget.Topic(123, pid = 456),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123&pid=456#pid789"),
        )
    }

    @Test
    fun `无关参数 to 被忽略`() {
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123&to=1&__output=8"),
        )
    }

    // ---------- host 白名单 ----------

    @Test
    fun `白名单各 host 都能识别`() {
        assertEquals(DeepLinkTarget.Topic(1), parseDeepLink("http://g.nga.cn/read.php?tid=1"))
        assertEquals(DeepLinkTarget.Topic(1), parseDeepLink("https://app.nga.cn/read.php?tid=1"))
        assertEquals(DeepLinkTarget.Topic(1), parseDeepLink("https://ngabbs.com/read.php?tid=1"))
        assertEquals(DeepLinkTarget.Topic(1), parseDeepLink("https://bbs.ngabbs.com/read.php?tid=1"))
    }

    @Test
    fun `host 与 scheme 大小写不敏感`() {
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("HTTPS://BBS.NGA.CN/read.php?tid=123"),
        )
    }

    // ---------- thread.php 版面链接 ----------

    @Test
    fun `thread_php 版面链接`() {
        assertEquals(DeepLinkTarget.Forum(650), parseDeepLink("https://bbs.nga.cn/thread.php?fid=650"))
    }

    @Test
    fun `thread_php 带合集 stid`() {
        assertEquals(
            DeepLinkTarget.Forum(650, stid = 777),
            parseDeepLink("https://bbs.nga.cn/thread.php?fid=650&stid=777"),
        )
    }

    @Test
    fun `负版面号合法 零与非数字无效`() {
        assertEquals(DeepLinkTarget.Forum(-7), parseDeepLink("https://bbs.nga.cn/thread.php?fid=-7"))
        assertEquals(DeepLinkTarget.Forum(-10000004), parseDeepLink("https://bbs.nga.cn/thread.php?fid=-10000004"))
        assertNull(parseDeepLink("https://bbs.nga.cn/thread.php?fid=0"))
        assertNull(parseDeepLink("https://bbs.nga.cn/thread.php?fid=abc"))
    }

    // ---------- nga:// scheme ----------

    @Test
    fun `nga topic 深链`() {
        assertEquals(DeepLinkTarget.Topic(123), parseDeepLink("nga://topic/123"))
    }

    @Test
    fun `nga forum 深链`() {
        assertEquals(DeepLinkTarget.Forum(650), parseDeepLink("nga://forum/650"))
    }

    @Test
    fun `nga notices 深链指向提醒消息页`() {
        assertEquals(DeepLinkTarget.Notices, parseDeepLink("nga://notices"))
    }

    @Test
    fun `nga reply-history 深链指向回复历史页`() {
        assertEquals(DeepLinkTarget.ReplyHistory, parseDeepLink("nga://reply-history"))
    }

    @Test
    fun `nga 未知段名返回 null`() {
        assertNull(parseDeepLink("nga://user/123"))
        assertNull(parseDeepLink("nga://post/123"))
    }

    // ---------- 相对路径 ----------

    @Test
    fun `相对路径 read php 可解析`() {
        assertEquals(DeepLinkTarget.Topic(123), parseDeepLink("/read.php?tid=123"))
    }

    @Test
    fun `相对路径 thread php 可解析 带 fragment`() {
        assertEquals(
            DeepLinkTarget.Topic(123, pid = 456),
            parseDeepLink("/read.php?tid=123#pid456"),
        )
        assertEquals(DeepLinkTarget.Forum(650), parseDeepLink("/thread.php?fid=650"))
    }

    // ---------- 非法输入 ----------

    @Test
    fun `null 空白与非链接文本返回 null`() {
        assertNull(parseDeepLink(null))
        assertNull(parseDeepLink(""))
        assertNull(parseDeepLink("   "))
        assertNull(parseDeepLink("不是链接"))
    }

    @Test
    fun `非 http https scheme 返回 null`() {
        assertNull(parseDeepLink("ftp://bbs.nga.cn/read.php?tid=1"))
        assertNull(parseDeepLink("javascript:alert(1)"))
        assertNull(parseDeepLink("nga-web://read.php?tid=1"))
    }

    @Test
    fun `非白名单 host 返回 null`() {
        assertNull(parseDeepLink("https://example.com/read.php?tid=1"))
        assertNull(parseDeepLink("https://img.nga.cn/attachments/a.jpg"))
        assertNull(parseDeepLink("https://nga.178.com/read.php?tid=1"))
    }

    @Test
    fun `缺主参数返回 null`() {
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php"))
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php?page=2"))
        assertNull(parseDeepLink("https://bbs.nga.cn/thread.php"))
    }

    @Test
    fun `tid 零值负值非数字返回 null`() {
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php?tid=0"))
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php?tid=-1"))
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php?tid=abc"))
    }

    @Test
    fun `非法可选参数被忽略 不影响主路由`() {
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123&page=-2&pid=0"),
        )
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123&page=abc&pid=xyz"),
        )
        assertEquals(
            DeepLinkTarget.Forum(650),
            parseDeepLink("https://bbs.nga.cn/thread.php?fid=650&stid=-1"),
        )
    }

    @Test
    fun `thread php 带 tid 不属于 A14 范围 返回 null`() {
        assertNull(parseDeepLink("https://bbs.nga.cn/thread.php?tid=123"))
        assertNull(parseDeepLink("https://bbs.nga.cn/thread.php?tid=123&fid=650"))
    }

    @Test
    fun `fragment 非 pid 前缀不带出 pid`() {
        assertEquals(
            DeepLinkTarget.Topic(123),
            parseDeepLink("https://bbs.nga.cn/read.php?tid=123#anchor"),
        )
    }

    @Test
    fun `畸形 URL 返回 null 不抛异常`() {
        assertNull(parseDeepLink("https://bbs.nga.cn/read.php?tid=%zz"))
        assertNull(parseDeepLink("://broken"))
        assertNull(parseDeepLink("https://bbs.nga.cn/"))
    }
}
