package com.nga.next.ui.image

import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A15 图集收集：正文里「哪些图能进全屏查看器、按什么顺序」。
 *
 * 规则与 `BbCodeContent` 的渲染口径一致：只收 `[img]` / `[attach]` 里**不是纯数字**的内容，
 * 纯数字是 `aid`（要 `attachs` 表映射），不猜 URL；相册 `[album]` 给占位，也不收。
 */
class ImageGalleryTest {

    private fun collect(raw: String, base: String? = "img.nga.cn/attachments") =
        collectImageUrls(parse(raw).children, base)

    @Test
    fun `按出现顺序收集并归一地址`() {
        val urls = collect("[img]./mon_202612/10/a.jpg[/img] 文本 [img]http://img.nga.cn/attachments/mon_202612/10/b.png[/img]")
        assertEquals(
            listOf(
                "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
                "https://img.nga.cn/attachments/mon_202612/10/b.png",
            ),
            urls,
        )
    }

    @Test
    fun `嵌套在引用与折叠里的图也收`() {
        val raw = "[quote][img]./mon_202612/10/q.jpg[/img][/quote][collapse][img]./mon_202612/10/c.jpg[/img][/collapse]"
        assertEquals(
            listOf(
                "https://img.nga.cn/attachments/mon_202612/10/q.jpg",
                "https://img.nga.cn/attachments/mon_202612/10/c.jpg",
            ),
            collect(raw),
        )
    }

    @Test
    fun `纯数字aid与相册不收集`() {
        val urls = collect("[attach]123456789[/attach][album]./mon_202612/10/a.jpg[/album]")
        assertTrue(urls.isEmpty())
    }

    @Test
    fun `同一地址重复出现只留一份`() {
        val urls = collect("[img]./mon_202612/10/a.jpg[/img][img]./mon_202612/10/a.jpg[/img]")
        assertEquals(listOf("https://img.nga.cn/attachments/mon_202612/10/a.jpg"), urls)
    }

    @Test
    fun `纯文本楼层没有图`() {
        assertTrue(collect("只是文字，没有附件").isEmpty())
    }

    @Test
    fun `正文图与附件图合并时相同地址只保留一份`() {
        val body = collect("[img]./mon_202612/10/a.jpg[/img][img]./mon_202612/10/b.jpg[/img]")
        val attaches = listOf(
            "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
            "https://img.nga.cn/attachments/mon_202612/10/c.jpg",
        )
        assertEquals(
            listOf(
                "https://img.nga.cn/attachments/mon_202612/10/a.jpg",
                "https://img.nga.cn/attachments/mon_202612/10/b.jpg",
                "https://img.nga.cn/attachments/mon_202612/10/c.jpg",
            ),
            mergeImageGallery(body, attaches),
        )
    }

    /** 6.9：混写按后缀分派——`[img]` 里塞 mp4 不是图片，`[flash]` 里塞 jpg 是图片。 */
    @Test
    fun `视频音频不进图片查看器 图片混在媒体标签里要收`() {
        assertTrue(collect("[img]./mon_202612/10/a.mp4[/img]").isEmpty())
        assertTrue(collect("[media]./mon_202612/10/a.mp3[/media]").isEmpty())
        assertEquals(
            listOf("https://img.nga.cn/attachments/mon_202612/10/a.jpg"),
            collect("[flash]./mon_202612/10/a.jpg[/flash]"),
        )
    }
}