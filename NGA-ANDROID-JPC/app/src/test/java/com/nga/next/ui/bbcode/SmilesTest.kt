package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 表情表查表（任务 5–7 的表情切片）。
 *
 * 关键形态（实测 `tid=48071974` 正文）：`[s:ac:愁]` 经预处理变成 `[smile=ac:愁]`，
 * 解析出的 [TagNode.rawParams] **带前导 `=`**（`=ac:愁`），`params["value"]` 是不带 `=` 的
 * `ac:愁`。查表时要先去掉 `=`，否则整页表情都会降级成「[表情]」。
 */
class SmilesTest {

    private fun smileTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first { it.name == "smile" }

    @Test
    fun `命名分组表情查表`() {
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/ac28.png",
            Smiles.urlOf(smileTag("没人回啊[s:ac:愁]")),
        )
    }

    @Test
    fun `默认分组数字表情查表`() {
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/smile.gif",
            Smiles.urlOf(smileTag("[s::1]")),
        )
    }

    @Test
    fun `未收录表情返回 null 由调用方降级`() {
        assertNull(Smiles.urlOf("不存在的分组:不存在的名字"))
        assertNull(Smiles.urlOf(null))
    }
}
