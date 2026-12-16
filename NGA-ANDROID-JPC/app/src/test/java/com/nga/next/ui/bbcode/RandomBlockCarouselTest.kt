package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `[randomblock]` 轮播图图片收集与归一纯逻辑。 */
class RandomBlockCarouselTest {

    private fun firstTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first()

    @Test
    fun `多张图片按出现顺序收集并去重`() {
        val tag = firstTag(
            "[randomblock][img]https://img.nga.cn/a.jpg[/img]" +
                "[img]./mon_202612/10/b.jpg[/img]" +
                "[img]https://img.nga.cn/a.jpg[/img][/randomblock]",
        )
        val urls = randomBlockImageUrls(tag, emptyList(), null)
        assertEquals(
            listOf("https://img.nga.cn/a.jpg", "https://img.nga.cn/attachments/mon_202612/10/b.jpg"),
            urls,
        )
    }

    @Test
    fun `裸地址与 url 包裹图片也能收集`() {
        val tag = firstTag(
            "[randomblock]https://img.nga.cn/c.jpg\n[url=https://img.nga.cn/d.jpg]x[/url][/randomblock]",
        )
        val urls = randomBlockImageUrls(tag, emptyList(), "img.nga.cn/attachments")
        assertTrue(urls.contains("https://img.nga.cn/c.jpg"))
        assertTrue(urls.contains("https://img.nga.cn/d.jpg"))
    }

    @Test
    fun `视频地址不进入轮播且无图返回空表`() {
        val videoTag = firstTag("[randomblock][img]./v.mp4[/img][/randomblock]")
        assertTrue(randomBlockImageUrls(videoTag, emptyList(), null).isEmpty())
        val textTag = firstTag("[randomblock]纯文字[/randomblock]")
        assertTrue(randomBlockImageUrls(textTag, emptyList(), null).isEmpty())
    }
}