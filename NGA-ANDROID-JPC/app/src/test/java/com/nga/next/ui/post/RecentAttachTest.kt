package com.nga.next.ui.post

import com.nga.webapi.model.AttachItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 最近附件（12.6）纯函数单测：列表归约成 UI 行（展示名回退 / 副行归约）、点选后生成的 BBCode 串。
 *
 * BBCode 走接口层 [com.nga.webapi.model.AttachSnippet.bbCode]，这里只钉住产出形态，
 * 不写 Compose instrumentation 测试；光标插入口径由 12.13 的 AttachSnippetTest 钉住。
 */
class RecentAttachTest {

    private fun item(
        url: String,
        ext: String,
        size: Int,
        type: String,
        orgName: String = "",
        name: String = "",
    ) = AttachItem(
        url = url,
        attachUrl = url,
        size = size,
        type = type,
        urlUtf8OrgName = orgName,
        name = name.ifBlank { url.substringAfterLast('/') },
        ext = ext,
    )

    // ---------- recentAttachRows：列表归约 ----------

    @Test
    fun `行标题取原始文件名副行写扩展名与大小`() {
        val rows = recentAttachRows(
            listOf(item("mon_x/a.jpg", "jpg", 402, type = "0", orgName = "截图.png")),
        )
        assertEquals(1, rows.size)
        assertEquals("截图.png", rows.single().title)
        assertEquals("jpg · 402 B", rows.single().subtitle)
    }

    @Test
    fun `展示名回退落盘名再落路径末段`() {
        // 无原始文件名 → 落盘名
        val byName = recentAttachRows(listOf(item("mon_x/b.pdf", "pdf", 88, type = "1", name = "b.pdf")))
        assertEquals("b.pdf", byName.single().title)

        // 原始名与落盘名都空 → 路径末段
        val byPath = recentAttachRows(listOf(item("mon_x/c.zip", "zip", 12, type = "1", name = "")))
        assertEquals("c.zip", byPath.single().title)
    }

    @Test
    fun `扩展名缺失时副行回退到路径末段扩展名`() {
        val rows = recentAttachRows(listOf(item("mon_x/d.gif", "", 33, type = "0")))
        assertEquals("gif · 33 B", rows.single().subtitle)
    }

    @Test
    fun `空列表归约为空行`() {
        assertEquals(emptyList<RecentAttachRow>(), recentAttachRows(emptyList()))
    }

    // ---------- recentAttachBbCode：接口层 AttachSnippet ----------

    @Test
    fun `图片按所选尺寸档拼后缀`() {
        val img = item("mon_x/a.jpg", "jpg", 402, type = "0")
        assertEquals(
            "[img]./mon_x/a.jpg.thumb.jpg[/img]",
            recentAttachBbCode(img, AttachSize.THUMB),
        )
        assertEquals(
            "[img]./mon_x/a.jpg.medium.jpg[/img]",
            recentAttachBbCode(img, AttachSize.MEDIUM),
        )
    }

    @Test
    fun `原图档不补后缀`() {
        val img = item("mon_x/a.jpg", "jpg", 402, type = "0")
        assertEquals("[img]./mon_x/a.jpg[/img]", recentAttachBbCode(img, AttachSize.ORIGINAL))
    }

    @Test
    fun `非图片走 attach 标签且忽略尺寸档`() {
        val pdf = item("mon_x/a.pdf", "pdf", 88, type = "1")
        assertEquals("[attach]./mon_x/a.pdf[/attach]", recentAttachBbCode(pdf, AttachSize.THUMB_SS))
        assertEquals("[attach]./mon_x/a.pdf[/attach]", recentAttachBbCode(pdf, AttachSize.MEDIUM))
    }
}
