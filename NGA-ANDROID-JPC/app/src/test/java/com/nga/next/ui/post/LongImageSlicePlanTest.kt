package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长图上传裁剪纯逻辑单测（2027-01，Web `utils/longImage.ts` 同口径）：
 * 可裁剪类型、像素保护、默认均分切点、校验口径（无单段高度硬上限）、拖动夹取、
 * 添加切线（中心/双击共用）、切片文件名、折叠引用 BBCode。
 */
class LongImageSlicePlanTest {

    // ---------- 可裁剪类型 ----------

    @Test
    fun `仅 jpg jpeg png 参与长图裁剪`() {
        assertTrue(isCroppableAttachment("a.jpg", "image/jpeg"))
        assertTrue(isCroppableAttachment("a.JPEG", "image/jpeg"))
        assertTrue(isCroppableAttachment("a.png", "image/png"))
        assertFalse(isCroppableAttachment("a.gif", "image/gif"))
        assertFalse(isCroppableAttachment("a.webp", "image/webp"))
        assertFalse(isCroppableAttachment("a.zip", "application/zip"))
        assertFalse(isCroppableAttachment("a.mp4", "video/mp4"))
    }

    @Test
    fun `无扩展名时按 MIME 兜底`() {
        assertTrue(isCroppableAttachment("image", "image/jpeg"))
        assertTrue(isCroppableAttachment("image", "image/png"))
        assertFalse(isCroppableAttachment("image", "image/gif"))
        assertFalse(isCroppableAttachment("image", null))
    }

    // ---------- 像素保护 ----------

    @Test
    fun `像素上限五千万允许等于不允许超过`() {
        assertTrue(canCropSize(5000, 10_000))
        assertTrue(canCropSize(LongImageSize(1080, 10_000)))
        assertFalse(canCropSize(5000, 10_001))
        assertFalse(canCropSize(0, 1000))
        assertFalse(canCropSize(1000, -1))
    }

    // ---------- 默认切点 ----------

    @Test
    fun `高度不超过 2000 不产生切点`() {
        assertEquals(emptyList<Int>(), defaultCuts(100))
        assertEquals(emptyList<Int>(), defaultCuts(1999))
        assertEquals(emptyList<Int>(), defaultCuts(2000))
    }

    @Test
    fun `超过 2000 按 ceil 段数均分`() {
        // 2001 → 2 段，切点四舍五入 1001（两段 1001 + 1000）
        assertEquals(listOf(1001), defaultCuts(2001))
        // 4500 → 3 段，[1500, 3000]
        assertEquals(listOf(1500, 3000), defaultCuts(4500))
        // 4600 → 3 段，[1533, 3067]
        assertEquals(listOf(1533, 3067), defaultCuts(4600))
        // 4001 → 3 段，[1334, 2667]
        assertEquals(listOf(1334, 2667), defaultCuts(4001))
    }

    @Test
    fun `默认均分后每段都不超过 2000`() {
        for (h in listOf(2001, 3000, 4001, 4600, 6000, 7999, 9000)) {
            val slices = slicesFromCuts(defaultCuts(h), h)
            assertEquals(h, slices.sumOf { it.height })
            assertTrue("height=$h 应每段 ≤ 2000", slices.all { it.height <= LONG_IMAGE_MAX_HEIGHT })
            assertTrue(slices.all { it.height >= LONG_IMAGE_MIN_SLICE })
        }
    }

    // ---------- 切段 / 校验 ----------

    @Test
    fun `按切点切段的起止与高度`() {
        val slices = slicesFromCuts(listOf(100, 200), 300)
        assertEquals(3, slices.size)
        assertEquals(LongImageSlice(0, 0, 100, 100), slices[0])
        assertEquals(LongImageSlice(1, 100, 200, 100), slices[1])
        assertEquals(LongImageSlice(2, 200, 300, 100), slices[2])
    }

    @Test
    fun `无切线是合法的单段整图`() {
        val v = validateCuts(emptyList(), 4500)
        assertTrue(v.ok)
        assertEquals(1, v.slices.size)
        assertEquals(4500, v.slices[0].height)
    }

    @Test
    fun `不限制单段高度上限超过 2000 仍合法`() {
        val v = validateCuts(listOf(2500), 4400)
        assertTrue(v.ok)
        assertEquals(listOf(2500, 1900), v.slices.map { it.height })
        assertTrue(isOversizeSlice(v.slices[0]))
        assertFalse(isOversizeSlice(v.slices[1]))
    }

    @Test
    fun `最小间隔 1px 即可`() {
        val v = validateCuts(listOf(1), 4600)
        assertTrue(v.ok)
        assertEquals(listOf(1, 4599), v.slices.map { it.height })
    }

    @Test
    fun `切点越界或重复判为无效`() {
        assertFalse(validateCuts(listOf(0), 4600).ok)
        assertFalse(validateCuts(listOf(4600), 4600).ok)
        assertFalse(validateCuts(listOf(100, 100), 4600).ok)
        assertFalse(validateCuts(listOf(-1), 4600).ok)
        assertFalse(validateCuts(emptyList(), 0).ok)
    }

    @Test
    fun `传入乱序切点会排序后再切段`() {
        val v = validateCuts(listOf(200, 100), 300)
        assertTrue(v.ok)
        assertEquals(listOf(100, 100, 100), v.slices.map { it.height })
    }

    @Test
    fun `minSlice 可自定义用于防重叠但默认仅 1px`() {
        assertEquals(LONG_IMAGE_MIN_SLICE, 1)
        assertFalse(validateCuts(listOf(1), 2, minSlice = 2).ok)
        assertTrue(validateCuts(listOf(1), 2, minSlice = 1).ok)
    }

    // ---------- 拖动夹取 ----------

    @Test
    fun `拖动夹在相邻切线之间并保留 1px`() {
        val cuts = listOf(100, 200)
        // 第一条拖到 500 → 不能越过 200，最多 199
        assertEquals(199, clampCut(cuts, 0, 500f, 300))
        // 第一条拖到 -5 → 最少 1
        assertEquals(1, clampCut(cuts, 0, -5f, 300))
        // 第二条拖到 999 → 最多 299
        assertEquals(299, clampCut(cuts, 1, 999f, 300))
        // 第二条拖到 0 → 最小 101（前一条 100 + 1）
        assertEquals(101, clampCut(cuts, 1, 0f, 300))
        // 正常值四舍五入
        assertEquals(150, clampCut(cuts, 0, 149.6f, 300))
    }

    @Test
    fun `单条切线可拖到上下边界 1px 处`() {
        val cuts = listOf(1000)
        assertEquals(1, clampCut(cuts, 0, 0f, 3000))
        assertEquals(2999, clampCut(cuts, 0, 9999f, 3000))
    }

    // ---------- 添加切线（预览中心 / 双击共用） ----------

    @Test
    fun `在指定位置添加切线并返回选中下标`() {
        val r = insertCutAt(listOf(1533, 3067), 2300.4f, 4600)
        assertNotNull(r)
        assertEquals(listOf(1533, 2300, 3067), r!!.cuts)
        assertEquals(1, r.index)
        assertTrue(r.added)
    }

    @Test
    fun `重合位置不重复新增而是选中已有切线`() {
        val r = insertCutAt(listOf(1533, 3067), 1533.2f, 4600)
        assertNotNull(r)
        assertEquals(listOf(1533, 3067), r!!.cuts)
        assertEquals(0, r.index)
        assertFalse(r.added)
    }

    @Test
    fun `添加切线夹回图片范围内`() {
        val high = insertCutAt(emptyList(), 99_999f, 4600)
        assertEquals(listOf(4599), high!!.cuts)
        assertEquals(0, high.index)
        val low = insertCutAt(emptyList(), -10f, 4600)
        assertEquals(listOf(1), low!!.cuts)
        assertEquals(0, low.index)
    }

    @Test
    fun `高度不足 2px 无法添加切线`() {
        assertNull(insertCutAt(emptyList(), 1f, 1))
        assertNull(insertCutAt(emptyList(), 1f, 0))
    }

    // ---------- 切片文件名 ----------

    @Test
    fun `切片文件名去扩展名并加序号`() {
        assertEquals("长图样例-1.jpg", sliceFileName("长图样例.png", 0))
        assertEquals("长图样例-2.jpg", sliceFileName("长图样例.png", 1))
        assertEquals("a.b-3.jpg", sliceFileName("a.b.jpeg", 2))
        assertEquals("foo-1.jpg", sliceFileName("foo", 0))
        assertEquals("image-1.jpg", sliceFileName("", 0))
        assertEquals("image-1.jpg", sliceFileName("   ", 0))
    }

    // ---------- 自动插入正文折叠块 ----------

    @Test
    fun `自动插入折叠块按顺序连排并归一相对路径`() {
        val bb = longImageAutoInsertBbCode(listOf("mon_a/1.jpg", "./mon_a/2.jpg"))
        assertEquals(
            "[quote][collapse=长图折叠]\n" +
                "[img]./mon_a/1.jpg[/img]\n" +
                "[img]./mon_a/2.jpg[/img]\n" +
                "[/collapse][/quote]",
            bb,
        )
    }

    @Test
    fun `自动插入片段组间空行且整体前后换行`() {
        val snippet = longImageAutoInsertSnippet(listOf("A", "B"))
        assertEquals("\nA\n\nB\n", snippet)
        assertEquals("", longImageAutoInsertSnippet(emptyList()))
        assertEquals("", longImageAutoInsertBbCode(emptyList()))
    }

    @Test
    fun `千分位格式固定英文分组`() {
        assertEquals("1,533", formatCutPx(1533))
        assertEquals("12,345,678", formatCutPx(12_345_678))
    }
}
