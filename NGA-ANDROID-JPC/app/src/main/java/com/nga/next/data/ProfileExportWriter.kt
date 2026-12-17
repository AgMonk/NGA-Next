package com.nga.next.data

import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import com.nga.next.ui.profile.ProfilePngBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 画像报告导出格式（A22）。
 *
 * @property ext 文件名扩展名（BBCode 复用官方 `.txt` 口径）
 * @property mime MIME 类型（供系统分享 / 打开选择器使用）
 */
enum class ProfileExportFormat(val ext: String, val mime: String) {
    BBCode("txt", "text/plain;charset=utf-8"),
    HTML("html", "text/html;charset=utf-8"),
    PNG("png", "image/png"),
}

/** 导出落盘结果。 */
data class ExportedFile(
    /** 绝对路径。 */
    val path: String,
    /** 文件字节数。 */
    val bytes: Long,
    val format: ProfileExportFormat,
)

/**
 * 画像报告文件输出（A22）。
 *
 * 落盘位置：`context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)/profile_report/`；
 * 外部目录不可用（返回 null）或创建失败时回退到 `context.filesDir/profile_report/`。
 * BBCode / HTML 以 UTF-8 文本写入，PNG 由 [ProfilePngBitmap] 压缩为位图；
 * 全程纯工具，异常以 [Result] 透出，不弹系统弹窗。
 */
object ProfileExportWriter {

    private const val DIR_NAME = "profile_report"

    /** 文件名时间戳格式（yyyyMMdd_HHmmss）。 */
    private val FILE_TIME = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    /** 文件名非法字符（`/ \ : * ? " < > |`），统一替换为 `_`。 */
    private val ILLEGAL_NAME = Regex("[/\\\\:*?\"<>|]")

    /**
     * 导出文件名纯函数（可单测）：`画像分析-<名>-<yyyyMMdd_HHmmss>.<ext>`。
     *
     * 名取用户名，空白 / 缺省回退 `uid<uid>`；文件名非法字符替换为 `_`。
     * 口径对齐 web-vite `fileBase()`：`画像分析-${name}-${日期}`。
     */
    fun buildFileName(
        uid: Long,
        uname: String?,
        format: ProfileExportFormat,
        timestampMs: Long,
    ): String {
        val name = uname?.takeIf { it.isNotBlank() }?.let {
            ILLEGAL_NAME.replace(it.trim(), "_")
        } ?: "uid$uid"
        return "画像分析-$name-${FILE_TIME.format(Date(timestampMs))}.${format.ext}"
    }

    /**
     * 把报告按指定格式写出到应用外部下载目录（失败回退 filesDir）。
     *
     * 调用方应在后台协程中调用；本函数内部已切到 [Dispatchers.IO]。
     *
     * @return [Result.success] 带落盘路径 / 字节数；写入异常以 [Result.failure] 透出。
     */
    suspend fun write(
        context: Context,
        data: ProfileReportData,
        format: ProfileExportFormat,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
    ): Result<ExportedFile> = withContext(Dispatchers.IO) {
        runCatching {
            val primaryDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            val baseDir = primaryDir ?: context.filesDir
            val dir = File(baseDir, DIR_NAME)
            if (!dir.exists()) dir.mkdirs()

            val fallbackDir = File(context.filesDir, DIR_NAME)
            val targetDir = when {
                dir.isDirectory -> dir
                fallbackDir.mkdirs() -> fallbackDir
                else -> error("无法创建导出目录：${dir.absolutePath}")
            }

            val file = File(
                targetDir,
                buildFileName(data.uid, data.uname, format, System.currentTimeMillis()),
            )
            val utf8 = Charset.forName("UTF-8")
            when (format) {
                ProfileExportFormat.BBCode ->
                    file.writeText(ProfileExport.buildBbcode(data, forumNames, forumStids), utf8)
                ProfileExportFormat.HTML ->
                    file.writeText(ProfileExport.buildStandaloneHtml(data, forumNames, forumStids), utf8)
                ProfileExportFormat.PNG -> {
                    val bitmap = ProfilePngBitmap.render(data, forumNames, forumStids)
                    try {
                        file.outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            ExportedFile(file.absolutePath, file.length(), format)
        }
    }
}
