package com.nga.next.ui.post

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 长图读取 / 预览 / 切片失败时抛出，调用方按文案提示并保留原图选项 */
class LongImageSliceException(message: String) : Exception(message)

/**
 * Android 侧长图读取与切片（2027-01，与 Web `utils/longImage.ts` 同口径）。
 *
 * - 尺寸读取用 `inJustDecodeBounds`，按 EXIF 方向校正成用户看到的宽高；
 * - 预览图按像素预算降采样（16MP 以内尽量保原分辨率，长截图文字不糊），同样按 EXIF 方向摆正；
 * - 切片保留原宽，EXIF 方向校正后按切点逐段输出 JPEG（质量 92）、透明区域铺白底；
 *   未旋转图用 [BitmapRegionDecoder] 逐段解码，避免整张超大位图常驻内存；
 *   旋转图先纠正方向再分段绘制到白底位图；
 * - 输出文件名 `原名-1.jpg`、`原名-2.jpg`…，contentType 统一 `image/jpeg`。
 */
object LongImageSlicer {

    /** 预览图最大像素数（约 64MB ARGB_8888 上限以内；1080×10000 长截图仍按原分辨率预览） */
    private const val PREVIEW_MAX_PIXELS = 16_000_000L
    private const val PREVIEW_MAX_SIDE = 12_000

    /** 读取按 EXIF 校正后的显示尺寸；解码失败返回 null（调用方按普通文件处理） */
    fun readSize(bytes: ByteArray): LongImageSize? {
        if (bytes.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null
        val orientation = readOrientation(bytes)
        return if (orientationSwapsDimensions(orientation)) {
            LongImageSize(h, w)
        } else {
            LongImageSize(w, h)
        }
    }

    /** 生成裁剪弹窗用预览图（已按 EXIF 方向校正）；失败返回 null */
    fun decodePreview(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while ((w / sample).toLong() * (h / sample).toLong() > PREVIEW_MAX_PIXELS ||
            max(w / sample, h / sample) > PREVIEW_MAX_SIDE
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return applyOrientation(raw, readOrientation(bytes))
    }

    /**
     * 按 [cuts] 把图片切成多张 JPEG。异常（尺寸非法、解码失败、编码失败、内存不足）抛
     * [LongImageSliceException]；调用方负责提示并跳过该图。
     */
    fun slice(bytes: ByteArray, originalName: String, cuts: List<Int>): List<AttachmentPick> {
        val size = readSize(bytes) ?: throw LongImageSliceException("无法读取图片尺寸")
        val validation = validateCuts(cuts, size.height)
        if (!validation.ok) throw LongImageSliceException(validation.error)
        val orientation = readOrientation(bytes)
        try {
            val result = ArrayList<AttachmentPick>(validation.slices.size)
            if (orientation == ExifInterface.ORIENTATION_NORMAL ||
                orientation == ExifInterface.ORIENTATION_UNDEFINED ||
                orientation == 0
            ) {
                sliceWithRegionDecoder(bytes, size, validation.slices, originalName, result)
            } else {
                sliceFullBitmap(bytes, size, orientation, validation.slices, originalName, result)
            }
            return result
        } catch (e: LongImageSliceException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw LongImageSliceException("内存不足，无法裁剪长图")
        } catch (e: Exception) {
            throw LongImageSliceException(e.message?.takeIf { it.isNotBlank() } ?: "长图处理失败")
        }
    }

    @Suppress("DEPRECATION")
    private fun sliceWithRegionDecoder(
        bytes: ByteArray,
        size: LongImageSize,
        slices: List<LongImageSlice>,
        originalName: String,
        out: MutableList<AttachmentPick>,
    ) {
        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            ?: throw LongImageSliceException("无法解码图片")
        try {
            for (s in slices) {
                val regionRect = Rect(0, s.start, size.width, s.end)
                val region = decoder.decodeRegion(regionRect, null)
                    ?: throw LongImageSliceException("第 ${s.index + 1} 段解码失败")
                val encoded = try {
                    encodeSlice(region, size.width, s.height)
                } finally {
                    region.recycle()
                }
                out += AttachmentPick(
                    fileName = sliceFileName(originalName, s.index),
                    bytes = encoded,
                    contentType = "image/jpeg",
                )
            }
        } finally {
            runCatching { decoder.recycle() }
        }
    }

    private fun sliceFullBitmap(
        bytes: ByteArray,
        size: LongImageSize,
        orientation: Int,
        slices: List<LongImageSlice>,
        originalName: String,
        out: MutableList<AttachmentPick>,
    ) {
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw LongImageSliceException("图片解码失败")
        val oriented = applyOrientation(raw, orientation)
        try {
            for (s in slices) {
                val dst = Bitmap.createBitmap(size.width, s.height, Bitmap.Config.ARGB_8888)
                val encoded = try {
                    val canvas = Canvas(dst)
                    canvas.drawColor(Color.WHITE)
                    val srcRect = Rect(0, s.start, size.width, s.end)
                    val dstRect = Rect(0, 0, size.width, s.height)
                    canvas.drawBitmap(oriented, srcRect, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))
                    val stream = ByteArrayOutputStream()
                    if (!dst.compress(Bitmap.CompressFormat.JPEG, LONG_IMAGE_JPEG_QUALITY, stream)) {
                        throw LongImageSliceException("第 ${s.index + 1} 段编码失败")
                    }
                    stream.toByteArray()
                } finally {
                    dst.recycle()
                }
                out += AttachmentPick(
                    fileName = sliceFileName(originalName, s.index),
                    bytes = encoded,
                    contentType = "image/jpeg",
                )
            }
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
        }
    }

    private fun encodeSlice(region: Bitmap, width: Int, height: Int): ByteArray {
        val dst = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(dst)
            canvas.drawColor(Color.WHITE)
            // decodeRegion 可能带透明通道（PNG），必须画到白底上再编码，不能直接压缩
            canvas.drawBitmap(region, 0f, 0f, null)
            val stream = ByteArrayOutputStream()
            if (!dst.compress(Bitmap.CompressFormat.JPEG, LONG_IMAGE_JPEG_QUALITY, stream)) {
                throw LongImageSliceException("图片编码失败")
            }
            return stream.toByteArray()
        } finally {
            dst.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun readOrientation(bytes: ByteArray): Int = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun orientationSwapsDimensions(orientation: Int): Boolean = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED ||
            orientation == 0
        ) {
            return src
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return src
        }
        val transformed = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (transformed !== src) src.recycle()
        return transformed
    }
}
