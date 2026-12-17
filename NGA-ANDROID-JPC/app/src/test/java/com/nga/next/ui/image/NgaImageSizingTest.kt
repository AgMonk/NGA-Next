package com.nga.next.ui.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 正文图片按原图尺寸适配（1px = 1dp）：小图不放大、大图等比限宽限高。 */
class NgaImageSizingTest {

    @Test
    fun `small image keeps natural size`() {
        assertEquals(65f to 17f, fitNaturalImageSize(65, 17, maxWidthDp = 480f, maxHeightDp = 520f))
        assertEquals(30f to 30f, fitNaturalImageSize(30, 30, maxWidthDp = 480f, maxHeightDp = 520f))
    }

    @Test
    fun `wide image scales to available width`() {
        val (w, h) = fitNaturalImageSize(1080, 540, maxWidthDp = 480f, maxHeightDp = 520f)!!
        assertEquals(480f, w, 0.01f)
        assertEquals(240f, h, 0.01f)
    }

    @Test
    fun `tall image scales to max height`() {
        val (w, h) = fitNaturalImageSize(1080, 3000, maxWidthDp = 480f, maxHeightDp = 520f)!!
        assertEquals(520f, h, 0.01f)
        assertEquals(187.2f, w, 0.01f)
    }

    @Test
    fun `invalid size returns null`() {
        assertNull(fitNaturalImageSize(0, 100, 480f, 520f))
        assertNull(fitNaturalImageSize(100, 0, 480f, 520f))
        assertNull(fitNaturalImageSize(100, 100, 0f, 520f))
    }
}