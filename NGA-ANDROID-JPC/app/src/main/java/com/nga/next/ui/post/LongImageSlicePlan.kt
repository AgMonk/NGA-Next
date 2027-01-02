package com.nga.next.ui.post

import com.nga.webapi.api.PostApi
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 长图上传裁剪纯逻辑（Android 端，2027-01，与 Web `utils/longImage.ts` 同口径）。
 *
 * 背景：NGA 对上传图片压缩严重，长图整图缩放后文字糊成一片。
 * 方案：选附件时静态位图高度超过 [LONG_IMAGE_MAX_HEIGHT] 就弹窗让用户选择切点，
 * 按原宽度切成多张 JPEG 逐张走既有附件上传链路；默认按每段 ≤ 2000px 均分，
 * 单段高度不做硬限制（超过 2000px 仅提示可能被压缩，仍可上传）。
 *
 * 本文件只放纯函数与数据模型（不依赖 Android / Compose API），方便 JVM 单测直接钉住口径。
 */

/** 高度超过该像素的静态图片才提示裁剪（等于 2000 不提示）；默认切点与「偏大」提示以它为参考，不硬限制 */
const val LONG_IMAGE_MAX_HEIGHT = 2000

/** 单段最小高度（仅防零高段 / 切线重叠的结构下限，不限制上限） */
const val LONG_IMAGE_MIN_SLICE = 1

/** 允许裁剪的最大像素数（宽×高）；超过后只允许原图上传或取消 */
const val LONG_IMAGE_MAX_PIXELS = 50_000_000L

/** 切片输出 JPEG 质量 */
const val LONG_IMAGE_JPEG_QUALITY = 92

/** 段数超过该值时提示用户（仅提醒，不阻止） */
const val LONG_IMAGE_MANY_SLICES = 10

/** 自动插入正文时的折叠块标题 */
const val LONG_IMAGE_COLLAPSE_TITLE = "长图折叠"

/** Android 附件白名单内可参与长图裁剪的扩展名（GIF 保留动画不裁剪） */
private val CROPPABLE_EXTENSIONS = setOf("jpg", "jpeg", "png")

/** 无扩展名时的 MIME 兜底 */
private val CROPPABLE_MIME_TYPES = setOf("image/jpeg", "image/png")

/** 图片显示尺寸（已按 EXIF 方向校正） */
data class LongImageSize(val width: Int, val height: Int)

/** 切好的一段（像素坐标，[start, end)） */
data class LongImageSlice(val index: Int, val start: Int, val end: Int, val height: Int)

data class CutValidation(
    val ok: Boolean,
    val slices: List<LongImageSlice>,
    val error: String,
)

/** 长图裁剪弹窗的用户决定（三动作同 Web 口径） */
sealed interface LongImageCropDecision {
    /** 按切点切成多段上传；[autoInsert] 表示上传完成后自动按顺序插入正文折叠块 */
    data class Slices(val cuts: List<Int>, val autoInsert: Boolean) : LongImageCropDecision
    /** 不裁剪，按原图上传这一张 */
    data object Original : LongImageCropDecision
    /** 取消（这张不传） */
    data object Cancel : LongImageCropDecision
}

/** 在切点数组里插入一刀的结果 */
data class CutInsertResult(
    val cuts: List<Int>,
    val index: Int,
    /** false 表示该位置已有切线，未新增，[index] 指向已有切线 */
    val added: Boolean,
)

/**
 * 一次附件批量上传的结果（长图裁剪流使用）：
 * 按顺序串行上传、任一项失败立即停止；[uploaded] 为失败前的成功前缀（顺序与入参一致）。
 */
data class AttachmentUploadOutcome(
    val uploaded: List<PostApi.UploadedAttachment>,
    val aborted: Boolean,
    val error: String? = null,
)

/** Android 可裁剪类型：仅 jpg/jpeg/png；优先扩展名，无扩展名按 MIME 兜底 */
fun isCroppableAttachment(fileName: String, mime: String? = null): Boolean {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    if (ext.isNotEmpty()) return ext in CROPPABLE_EXTENSIONS
    return mime?.lowercase() in CROPPABLE_MIME_TYPES
}

/** 像素规模是否在可裁剪范围内（内存保护，已按 EXIF 方向校正后的显示尺寸） */
fun canCropSize(size: LongImageSize): Boolean =
    size.width > 0 && size.height > 0 && size.width.toLong() * size.height.toLong() <= LONG_IMAGE_MAX_PIXELS

fun canCropSize(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && width.toLong() * height.toLong() <= LONG_IMAGE_MAX_PIXELS

/**
 * 默认切点：段数 n = ceil(height / maxHeight)，按高度均分（每段为 ⌊H/n⌋ 或 ⌈H/n⌉，必 ≤ maxHeight）。
 * 例：4500 → n=3 → [1500, 3000]；正好 2000 或更矮 → 空。
 */
fun defaultCuts(height: Int, maxHeight: Int = LONG_IMAGE_MAX_HEIGHT): List<Int> {
    if (height <= maxHeight || height <= 0) return emptyList()
    val n = ceil(height.toDouble() / maxHeight).toInt()
    return (1 until n).map { i -> (i.toDouble() * height / n).roundToInt() }
}

/** 按切点（内部边界，升序整数）算出各段像素范围 */
fun slicesFromCuts(cuts: List<Int>, height: Int): List<LongImageSlice> {
    val bounds = listOf(0) + cuts + height
    return (0 until bounds.size - 1).map { i ->
        LongImageSlice(i, bounds[i], bounds[i + 1], bounds[i + 1] - bounds[i])
    }
}

/**
 * 校验切点：切点须为 (0, height) 内严格递增的整数，且每段高度 ≥ [minSlice]（默认 1px，仅防零高段）。
 * 不限制单段高度上限；超过 2000px 仅由界面软提示，不在这里拦截。
 */
fun validateCuts(cuts: List<Int>, height: Int, minSlice: Int = LONG_IMAGE_MIN_SLICE): CutValidation {
    if (height <= 0) return CutValidation(false, emptyList(), "图片尺寸无效")
    val sorted = cuts.sorted()
    for (i in sorted.indices) {
        val v = sorted[i]
        if (v <= 0 || v >= height) return CutValidation(false, emptyList(), "切点超出图片范围")
        if (i > 0 && v == sorted[i - 1]) return CutValidation(false, emptyList(), "切点重复")
    }
    val slices = slicesFromCuts(sorted, height)
    for (s in slices) {
        if (s.height < minSlice) {
            return CutValidation(false, slices, "第 ${s.index + 1} 段仅 ${s.height}px，低于 ${minSlice}px 下限")
        }
    }
    return CutValidation(true, slices, "")
}

/**
 * 拖动第 [index] 条切线时的取值夹取：落在相邻切线（或图片上下边界）之间，且离两侧至少 [minSlice]。
 * 注意 [cuts] 需为升序数组。
 */
fun clampCut(
    cuts: List<Int>,
    index: Int,
    value: Float,
    height: Int,
    minSlice: Int = LONG_IMAGE_MIN_SLICE,
): Int {
    val prev = if (index > 0) cuts[index - 1] else 0
    val next = if (index < cuts.size - 1) cuts[index + 1] else height
    val rounded = value.roundToInt()
    return minOf(next - minSlice, maxOf(prev + minSlice, rounded))
}

/**
 * 在指定源像素高度处插入切线：四舍五入并夹到 1..(height-1)；
 * 该位置已有切线时不重复新增，返回已有下标（added=false）。
 */
fun insertCutAt(cuts: List<Int>, value: Float, height: Int): CutInsertResult? {
    if (height <= 1) return null
    val v = value.roundToInt().coerceIn(1, height - 1)
    val existing = cuts.indexOf(v)
    if (existing >= 0) return CutInsertResult(cuts, existing, false)
    val next = (cuts + v).sorted()
    return CutInsertResult(next, next.indexOf(v), true)
}

/** 切片文件名：原文件名去扩展名 + `-序号.jpg`（序号从 1 开始） */
fun sliceFileName(originalName: String, index: Int): String {
    val name = originalName.trim()
    val dot = name.lastIndexOf('.')
    var base = if (dot > 0) name.substring(0, dot) else name
    base = base.trim().ifEmpty { "image" }
    return "$base-${index + 1}.jpg"
}

/**
 * 自动插入正文的 BBCode 折叠块（与 Web 最终口径一致）：
 * ```
 * [quote][collapse=长图折叠]
 * [img]…[/img]
 * [img]…[/img]
 * [/collapse][/quote]
 * ```
 * 单张长图的所有切片包在同一个块里；[urls] 为上传返回的相对路径，统一经 [attachRelativePath]
 * 归一 `./` 前缀（不拼任何缩略图尺寸后缀）。
 */
fun longImageAutoInsertBbCode(urls: List<String>): String {
    if (urls.isEmpty()) return ""
    val lines = urls.joinToString("\n") { url ->
        "[img]${attachRelativePath(url, AttachSize.ORIGINAL)}[/img]"
    }
    return "[quote][collapse=$LONG_IMAGE_COLLAPSE_TITLE]\n$lines\n[/collapse][/quote]"
}

/** 组装多组自动插入块：组间空行分隔，整段前后各带一个换行（与 Web 逐组插入后的正文一致） */
fun longImageAutoInsertSnippet(blocks: List<String>): String {
    if (blocks.isEmpty()) return ""
    return "\n" + blocks.joinToString("\n\n") + "\n"
}

/** 判断某段是否超过建议上限 2000px（仅用于橙色提示） */
fun isOversizeSlice(slice: LongImageSlice): Boolean = slice.height > LONG_IMAGE_MAX_HEIGHT

/** 测试/文案用：千分位数字（Web 的 `toLocaleString('en-US')` 等价物） */
fun formatCutPx(value: Int): String = String.format(Locale.US, "%,d", value)
