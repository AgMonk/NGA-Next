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

    // ---------- 整码直查（分组面板 / 预览弹窗传入完整 `[s:...]` 键） ----------

    @Test
    fun `整码直查默认分组数字表情`() {
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/smile.gif",
            Smiles.urlOfCode("[s::1]"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/cool.gif",
            Smiles.urlOfCode("[s::7]"),
        )
    }

    @Test
    fun `整码直查 ac 与 a2 命名分组`() {
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/ac28.png",
            Smiles.urlOfCode("[s:ac:愁]"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/ac25.png",
            Smiles.urlOfCode("[s:ac:怒]"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/a2_54.png",
            Smiles.urlOfCode("[s:a2:干杯]"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/a2_27.png",
            Smiles.urlOfCode("[s:a2:doge]"),
        )
    }

    @Test
    fun `整码直查其它分组仍命中`() {
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/ng_11.png",
            Smiles.urlOfCode("[s:ng:doge]"),
        )
        assertEquals(
            "https://img4.nga.cn/ngabbs/post/smile/pt00.png",
            Smiles.urlOfCode("[s:pst:举手]"),
        )
    }

    @Test
    fun `整码直查未收录返回 null`() {
        assertNull(Smiles.urlOfCode("[s:xx:不存在]"))
        assertNull(Smiles.urlOfCode("   "))
        assertNull(Smiles.urlOfCode(null))
    }

    @Test
    fun `整码直查不会把整码再包一层 s 前缀`() {
        // 回归：旧预览格把整码交给 urlOf 拆 raw，会拼成 [s:[s:ac:愁]] 查不到；
        // 直查辅助必须原样按键命中，不做二次包裹。
        assertEquals(
            Smiles.entries["[s:ac:愁]"],
            Smiles.urlOfCode("[s:ac:愁]"),
        )
    }
}
