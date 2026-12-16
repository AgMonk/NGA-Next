package com.nga.next.routes

import com.nga.webapi.model.AttachItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 需求 1：楼层「附件（x）」按钮的纯文案与可见性口径。
 *
 * 纯函数用例，不碰 Compose / API；可见性判定复用 [attachmentsAvailable] 的既有口径。
 */
class TopicAttachButtonLogicTest {

    // ---- floorAttachButtonLabel：全角括号 + 数量 ----

    @Test
    fun `无附件时文案为 附件（0）`() {
        assertEquals("附件（0）", floorAttachButtonLabel(0))
    }

    @Test
    fun `单附件文案为 附件（1）`() {
        assertEquals("附件（1）", floorAttachButtonLabel(1))
    }

    @Test
    fun `两个附件文案为 附件（2）`() {
        assertEquals("附件（2）", floorAttachButtonLabel(2))
    }

    @Test
    fun `多个附件文案数量原样拼入`() {
        assertEquals("附件（5）", floorAttachButtonLabel(5))
        assertEquals("附件（12）", floorAttachButtonLabel(12))
    }

    @Test
    fun `负数数量兜底为 0`() {
        assertEquals("附件（0）", floorAttachButtonLabel(-1))
    }

    // ---- floorAttachButtonVisible：沿用 attachmentsAvailable 口径 ----

    @Test
    fun `空附件列表不显示按钮`() {
        assertFalse(floorAttachButtonVisible(emptyList()))
    }

    @Test
    fun `源地址为空白的附件不显示按钮`() {
        assertFalse(
            floorAttachButtonVisible(
                listOf(AttachItem(url = "   ", name = "无地址.dat")),
            ),
        )
    }

    @Test
    fun `有有效图片附件时显示按钮`() {
        assertTrue(
            floorAttachButtonVisible(
                listOf(
                    AttachItem(
                        url = "mon_202612/10/a.jpg",
                        name = "a.jpg",
                        ext = "jpg",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `有有效文件附件时显示按钮`() {
        assertTrue(
            floorAttachButtonVisible(
                listOf(
                    AttachItem(
                        url = "mon_202612/10/qa.zip",
                        name = "qa.zip",
                        ext = "zip",
                        size = 12,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `空白地址与有效附件混排时显示按钮`() {
        assertTrue(
            floorAttachButtonVisible(
                listOf(
                    AttachItem(url = "", name = "占位.dat"),
                    AttachItem(url = "mon_202612/10/b.png", name = "b.png", ext = "png"),
                ),
            ),
        )
    }
}
