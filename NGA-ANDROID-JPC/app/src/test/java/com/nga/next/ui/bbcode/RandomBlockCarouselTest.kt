package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `[randomblock]` 对齐 web-vite：只从直接子标签里随机挑一个渲染。 */
class RandomBlockCarouselTest {

    private fun firstTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first()

    @Test
    fun `直接子标签进入候选池`() {
        val tag = firstTag("[randomblock][img]a[/img][img]b[/img][/randomblock]")
        val pool = randomBlockChildPool(tag)
        assertEquals(listOf("img", "img"), pool.map { it.name })
    }

    @Test
    fun `随机块里整个 fixsize 版头只作为一个候选项`() {
        val tag = firstTag(
            "[randomblock][fixsize height 19.3 width 90 153]" +
                "[style width 50% height 100%][img]./bg.webp[/img][/style]" +
                "[style left 0 top 0][img]./mask.png[/img][/style]" +
                "[/fixsize][/randomblock]",
        )
        val pool = randomBlockChildPool(tag)
        assertEquals(listOf("fixsize"), pool.map { it.name })
    }

    @Test
    fun `纯文本随机块没有子标签候选`() {
        val tag = firstTag("[randomblock]纯文字[/randomblock]")
        assertTrue(randomBlockChildPool(tag).isEmpty())
    }
}