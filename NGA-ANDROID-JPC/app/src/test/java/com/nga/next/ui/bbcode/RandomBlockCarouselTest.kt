package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsCodeAlbum
import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `[randomblock]` 多图随机块按轮播渲染；含版头布局块（fixsize/style）时保持原布局。 */
class RandomBlockCarouselTest {

    private fun firstTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first()

    @Test
    fun `随机块内多张图片收集为轮播图列表`() {
        val tag = firstTag("[randomblock][img]https://img.nga.cn/a.jpg[/img][img]https://img.nga.cn/b.jpg[/img][/randomblock]")
        assertFalse(BbsCodeAlbum.randomBlockHasLayout(tag))
        assertEquals(listOf("https://img.nga.cn/a.jpg", "https://img.nga.cn/b.jpg"), BbsCodeAlbum.randomBlockImagesOf(tag))
    }

    @Test
    fun `随机块里行内链接包裹的图片也能收集且不把链接地址当图片`() {
        val tag = firstTag(
            "[randomblock][url=https://bbs.nga.cn/read.php?tid=1][img]https://img.nga.cn/a.jpg[/img][/url]" +
                "[url=/read.php?tid=2][img]./mon_b.jpg[/img][/url][/randomblock]",
        )
        assertEquals(listOf("https://img.nga.cn/a.jpg", "./mon_b.jpg"), BbsCodeAlbum.randomBlockImagesOf(tag))
    }

    @Test
    fun `随机块里整个 fixsize 版头不走轮播而保持原布局`() {
        val tag = firstTag(
            "[randomblock][fixsize height 19.3 width 90 153]" +
                "[style width 50% height 100%][img]./bg.webp[/img][/style]" +
                "[style left 0 top 0][img]./mask.png[/img][/style]" +
                "[/fixsize][/randomblock]",
        )
        assertTrue(BbsCodeAlbum.randomBlockHasLayout(tag))
        assertTrue(BbsCodeAlbum.randomBlockImagesOf(tag).isEmpty())
    }

    @Test
    fun `纯文本随机块没有图片候选`() {
        val tag = firstTag("[randomblock]纯文字[/randomblock]")
        assertFalse(BbsCodeAlbum.randomBlockHasLayout(tag))
        assertTrue(BbsCodeAlbum.randomBlockImagesOf(tag).isEmpty())
    }

    @Test
    fun `连续多个随机块合并为同一组轮播候选`() {
        val tags = parse(
            "[randomblock][img]https://img.nga.cn/a.jpg[/img][/randomblock]\n" +
                "[randomblock][url=https://bbs.nga.cn/read.php?tid=1][img]./mon_b.jpg[/img][/url][/randomblock]\n" +
                "[randomblock][img]https://img.nga.cn/c.jpg[/img][/randomblock]",
        ).children.filterIsInstance<TagNode>()
        assertEquals(3, tags.size)
        assertFalse(BbsCodeAlbum.randomBlockHasLayout(tags))
        assertEquals(
            listOf("https://img.nga.cn/a.jpg", "./mon_b.jpg", "https://img.nga.cn/c.jpg"),
            BbsCodeAlbum.randomBlockImagesOf(tags),
        )
    }

    @Test
    fun `连续随机块里有一个版头布局块时整体保持原布局`() {
        val tags = parse(
            "[randomblock][img]https://img.nga.cn/a.jpg[/img][/randomblock]\n" +
                "[randomblock][fixsize height 19.3 width 90 153][img]./bg.webp[/img][/fixsize][/randomblock]",
        ).children.filterIsInstance<TagNode>()
        assertEquals(2, tags.size)
        assertTrue(BbsCodeAlbum.randomBlockHasLayout(tags))
        assertTrue(BbsCodeAlbum.randomBlockImagesOf(tags).isEmpty())
    }
}