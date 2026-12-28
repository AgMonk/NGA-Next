package com.nga.next.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本地图片工具（2.10 / 2.11）：MIME 白名单与 dataURL 前缀。 */
class LocalImageTest {

    @Test
    fun `头像只接受 png jpeg gif`() {
        assertTrue(LocalImage.isAvatarMime("image/png"))
        assertTrue(LocalImage.isAvatarMime("IMAGE/JPEG"))
        assertTrue(LocalImage.isAvatarMime("image/gif"))
        assertFalse(LocalImage.isAvatarMime("image/webp"))
        assertFalse(LocalImage.isAvatarMime(""))
    }

    @Test
    fun `签名图片额外接受 webp`() {
        assertTrue(LocalImage.isSignImageMime("image/webp"))
        assertFalse(LocalImage.isSignImageMime("application/pdf"))
    }

    @Test
    fun `dataUrl 带 MIME 前缀且 base64 无换行`() {
        val url = LocalImage.toDataUrl("image/png", byteArrayOf(1, 2, 3))
        assertTrue(url.startsWith("data:image/png;base64,"))
        assertFalse(url.contains("\n"))
        assertEquals("data:image/png;base64,AQID", url)
    }
}