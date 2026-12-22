/*
 * 6.13 附件：`[attach]内容[/attach]` 在楼层附件表里的匹配规则 + 大小文案。
 *
 * 模型是 `com.nga.webapi.model.AttachItem`（7.14 那批落地，楼层附件列表与查看器已用它）。
 * 事实依据：真实响应 `read-35183539-p1.json` 的 5 楼（attachurl/name/ext/type/size/org_name）。
 */

package com.nga.next.ui.bbcode

import com.nga.webapi.model.AttachItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeAttachesTest {

    private val img = AttachItem(
        attachUrl = "mon_202301/27/-cckxQ2r-7x50ZfT3cSsg-on.jpg",
        size = 146,
        type = "img",
        urlUtf8OrgName = "%E6%8D%95%E8%8E%B7%2ePNG",
        name = "-cckxQ2r-7x50ZfT3cSsg-on.jpg",
        ext = "jpg",
    )

    private val zip = AttachItem(
        attachUrl = "mon_202301/27/-cckxQ2r-pack.zip",
        size = 2048,
        type = "file",
        urlUtf8OrgName = "pack.zip",
        name = "-cckxQ2r-pack.zip",
        ext = "zip",
    )

    private val attachs = listOf(img, zip)

    @Test
    fun `落盘名精确命中`() {
        assertEquals(img, BbCodeAttaches.resolve("-cckxQ2r-7x50ZfT3cSsg-on.jpg", attachs))
        assertEquals(zip, BbCodeAttaches.resolve("-cckxQ2r-pack.zip", attachs))
    }

    @Test
    fun `相对路径写法与带点前缀都能命中`() {
        assertEquals(img, BbCodeAttaches.resolve("mon_202301/27/-cckxQ2r-7x50ZfT3cSsg-on.jpg", attachs))
        assertEquals(img, BbCodeAttaches.resolve("./mon_202301/27/-cckxQ2r-7x50ZfT3cSsg-on.jpg", attachs))
    }

    @Test
    fun `正文只写文件尾段也能命中`() {
        // 老帖里常见 `[attach]前缀-文件名.jpg[/attach]`
        assertEquals(img, BbCodeAttaches.resolve("prefix-" + img.name, attachs))
    }

    @Test
    fun `认不出的内容返回 null 而不是猜`() {
        assertNull(BbCodeAttaches.resolve("", attachs))
        // 旧 aid 纯数字：现代 attachs 表没有 aid 字段，映射不了就给占位
        assertNull(BbCodeAttaches.resolve("123456", attachs))
        assertNull(BbCodeAttaches.resolve("不存在的文件.jpg", attachs))
        assertNull(BbCodeAttaches.resolve(img.name, emptyList()))
    }

    @Test
    fun `大小文案`() {
        assertEquals("", BbCodeAttaches.sizeText(0))
        assertEquals("146 KB", BbCodeAttaches.sizeText(146))
        assertEquals("1.5 MB", BbCodeAttaches.sizeText(1536))
        assertEquals("2.0 MB", BbCodeAttaches.sizeText(2048))
        assertEquals("12 MB", BbCodeAttaches.sizeText(12345))
    }

    @Test
    fun `附件类型与原文件名沿用模型口径`() {
        assertEquals(true, img.isImage)
        assertEquals(false, zip.isImage)
        assertEquals("捕获.PNG", img.displayName)
        assertEquals("pack.zip", zip.displayName)
        // 地址取值顺序：url 优先，其次 attachurl
        assertEquals(img.attachUrl, img.source)
    }

    @Test
    fun `displayOf 命中附件表走附件行（图片附件也不例外）`() {
        val imgDisplay = BbCodeAttaches.displayOf(img.name, attachs)
        assertTrue(imgDisplay is BbCodeAttaches.AttachDisplay.Resolved)
        assertEquals(img, (imgDisplay as BbCodeAttaches.AttachDisplay.Resolved).item)

        val zipDisplay = BbCodeAttaches.displayOf(zip.name, attachs)
        assertTrue(zipDisplay is BbCodeAttaches.AttachDisplay.Resolved)
        assertEquals(zip, (zipDisplay as BbCodeAttaches.AttachDisplay.Resolved).item)
    }

    @Test
    fun `displayOf 无 resolver 的纯路径走可点附件行`() {
        val display = BbCodeAttaches.displayOf("./mon_202301/27/unknown.jpg", emptyList())
        assertTrue(display is BbCodeAttaches.AttachDisplay.Path)
        assertEquals("unknown.jpg", (display as BbCodeAttaches.AttachDisplay.Path).name)
    }

    @Test
    fun `附件下载地址按 attachBase 归一`() {
        assertEquals(
            "https://img.nga.cn/attachments/mon_202301/27/-cckxQ2r-pack.zip",
            BbCodeAttaches.downloadUrl(zip, "img.nga.cn/attachments"),
        )
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/22/-46qqQ79-lcvxK6.7z",
            BbCodeAttaches.downloadUrl("./mon_202612/22/-46qqQ79-lcvxK6.7z"),
        )
        assertEquals(
            "https://img.nga.cn/attachments/mon_202301/27/-cckxQ2r-pack.zip",
            BbCodeAttaches.downloadUrl("./mon_202301/27/-cckxQ2r-pack.zip"),
        )
        assertNull(BbCodeAttaches.downloadUrl(""))
    }

    @Test
    fun `附件缺地址时退回 path 与 name 拼接`() {
        val bare = AttachItem(path = "mon_202612/22", name = "-file.7z")
        assertEquals(
            "https://img.nga.cn/attachments/mon_202612/22/-file.7z",
            BbCodeAttaches.downloadUrl(bare, "img.nga.cn/attachments"),
        )
    }

    @Test
    fun `displayOf 空串与纯数字 aid 走占位`() {
        assertTrue(BbCodeAttaches.displayOf("", attachs) is BbCodeAttaches.AttachDisplay.Placeholder)
        val aid = BbCodeAttaches.displayOf("123456", attachs)
        assertTrue(aid is BbCodeAttaches.AttachDisplay.Placeholder)
        assertEquals("[附件 #123456]", (aid as BbCodeAttaches.AttachDisplay.Placeholder).text)
    }
}
