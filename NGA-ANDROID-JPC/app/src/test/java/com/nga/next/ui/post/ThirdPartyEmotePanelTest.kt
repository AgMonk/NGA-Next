package com.nga.next.ui.post

import com.nga.next.data.remote.ThirdPartyEmoteCategory
import com.nga.next.data.remote.ThirdPartyEmoteGroup
import com.nga.next.data.remote.ThirdPartyEmoteItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 15.7 第三方表情包面板的纯函数单测：远端分类 → chip 分组，条目 → `[img]` BBCode。
 *
 * 远端 JSON 结构对齐 gitee `nga-common-asset` 仓库 `emotes` 目录下的分类 JSON
 * （`{name, groups:[{author,name,data:[{img,name?}]}]}`）。
 */
class ThirdPartyEmotePanelTest {

    private fun cat(name: String, vararg groups: ThirdPartyEmoteGroup) =
        ThirdPartyEmoteCategory(name = name, groups = groups.toList())

    private fun grp(name: String, vararg imgs: String, author: String = "作者") =
        ThirdPartyEmoteGroup(
            author = author,
            name = name,
            data = imgs.map { ThirdPartyEmoteItem(img = it) },
        )

    @Test
    fun `分类名与组名拼成 chip 名`() {
        val groups = thirdPartyEmoteGroupsOf(listOf(cat("AC娘", grp("哭", "./mon_a"))))
        assertEquals(1, groups.size)
        assertEquals("AC娘·哭", groups[0].label)
        assertEquals("./mon_a", groups[0].items.single().img)
    }

    @Test
    fun `分类与组名都空时退到作者名`() {
        val groups = thirdPartyEmoteGroupsOf(listOf(cat("", grp("", "./mon_b", author = "老王"))))
        assertEquals("老王", groups.single().label)
    }

    @Test
    fun `分类 组名 作者都空时给第三方`() {
        val groups = thirdPartyEmoteGroupsOf(listOf(cat("", grp("", "./mon_c", author = ""))))
        assertEquals("第三方", groups.single().label)
    }

    @Test
    fun `空白 img 的条目被丢弃`() {
        val group = ThirdPartyEmoteGroup(
            author = "a",
            name = "g",
            data = listOf(
                ThirdPartyEmoteItem(img = "./mon_ok"),
                ThirdPartyEmoteItem(img = "   "),
                ThirdPartyEmoteItem(),
            ),
        )
        val groups = thirdPartyEmoteGroupsOf(listOf(ThirdPartyEmoteCategory(name = "c", groups = listOf(group))))
        assertEquals(1, groups.single().items.size)
        assertEquals("./mon_ok", groups.single().items.single().img)
    }

    @Test
    fun `整组不可用时该组整块丢弃`() {
        val groups = thirdPartyEmoteGroupsOf(
            listOf(
                cat(
                    "c",
                    grp("空组"),
                    grp("正常", "./mon_d"),
                ),
            ),
        )
        assertEquals(1, groups.size)
        assertEquals("c·正常", groups[0].label)
    }

    @Test
    fun `多个分类按原顺序拍平`() {
        val groups = thirdPartyEmoteGroupsOf(
            listOf(
                cat("一", grp("a", "./mon_1")),
                cat("二", grp("b", "./mon_2"), grp("c", "./mon_3")),
            ),
        )
        assertEquals(listOf("一·a", "二·b", "二·c"), groups.map { it.label })
    }

    @Test
    fun `空分类表返回空分组表`() {
        assertTrue(thirdPartyEmoteGroupsOf(emptyList()).isEmpty())
    }

    @Test
    fun `插入正文用 img 标签包住原始相对路径`() {
        assertEquals("[img]./mon_202612/12/abc.jpg[/img]", thirdPartyEmoteBbCode("./mon_202612/12/abc.jpg"))
    }

    @Test
    fun `插入前去掉首尾空白`() {
        assertEquals("[img]./mon_x[/img]", thirdPartyEmoteBbCode("  ./mon_x  "))
    }
}