package com.nga.next.ui.floor

import com.nga.webapi.model.AttachItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 7.17 楼层「本版回复 / 附件」菜单的纯判定与文案口径。
 *
 * 界面接线在 `TopicReadScreen` 宿主挂载；这里钉死「匿名 / 0 版面号 / 空附件不该出入口」
 * 与「负数 fid 同样有效、文件大小后缀、图片不给大小」这类不靠眼睛就能判死的规则。
 */
class FloorMenuExtrasTest {

    @Test
    fun `本版回复 作者与版面都有效才可用 负数版面同样有效`() {
        assertTrue(forumReplyEnabled(authorid = 666120, fid = 7))
        // NGA 正式版面大量使用负 fid
        assertTrue(forumReplyEnabled(authorid = 666120, fid = -7))
        assertTrue(forumReplyEnabled(authorid = 666120, fid = -10000004))
        // 匿名楼 authorid 为负（-1..-19），查不到版面发言
        assertFalse(forumReplyEnabled(authorid = -3, fid = 7))
        // uid 缺失 / 游客占位
        assertFalse(forumReplyEnabled(authorid = 0, fid = 7))
        // 版面号缺失（0）才不挂本版入口
        assertFalse(forumReplyEnabled(authorid = 666120, fid = 0))
    }

    @Test
    fun `附件 至少有一条带真实地址才可用`() {
        assertFalse(attachmentsAvailable(emptyList()))
        assertFalse(
            attachmentsAvailable(
                listOf(AttachItem(url = "   ", name = "无地址.dat")),
            ),
        )
        assertTrue(
            attachmentsAvailable(
                listOf(AttachItem(url = "mon_202612/10/a.jpg", name = "a.jpg")),
            ),
        )
    }

    @Test
    fun `附件文案 图片只给名 文件带 KB 大小`() {
        val image = AttachItem(
            url = "mon_202612/10/a.jpg",
            name = "a.jpg",
            ext = "jpg",
            size = 512,
            urlUtf8OrgName = "截图.jpg",
        )
        assertEquals("截图.jpg", attachmentRowLabel(image))

        val fileWithSize = AttachItem(
            url = "mon_202612/10/qa.zip",
            name = "qa.zip",
            ext = "zip",
            size = 12,
            urlUtf8OrgName = "qa_attach_sample.zip",
        )
        assertEquals("qa_attach_sample.zip（12 KB）", attachmentRowLabel(fileWithSize))

        val fileNoSize = AttachItem(
            url = "mon_202612/10/b.zip",
            name = "b.zip",
            ext = "zip",
            size = 0,
            urlUtf8OrgName = "b.zip",
        )
        assertEquals("b.zip", attachmentRowLabel(fileNoSize))
    }

    @Test
    fun `附件弹窗标题带数量且负数兜底为 0`() {
        assertEquals("附件（3）", attachmentDialogTitle(3))
        assertEquals("附件（0）", attachmentDialogTitle(0))
        assertEquals("附件（0）", attachmentDialogTitle(-1))
    }
}
