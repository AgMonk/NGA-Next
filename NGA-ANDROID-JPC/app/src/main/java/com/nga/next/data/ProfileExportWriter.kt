package com.nga.next.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nga.next.ui.profile.ProfilePngBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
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
 * 落盘位置：手机公共下载目录下的 `Downloads/nga-next/`。
 * - Android 10+ 通过 `MediaStore.Downloads` 写入 `Download/nga-next`，无需存储权限；
 * - Android 10 以下直接写公共下载目录（失败时回退应用外部下载目录）。
 * BBCode / HTML 以 UTF-8 文本写入，PNG 由 [ProfilePngBitmap] 压缩为位图；
 * 全程纯工具，异常以 [Result] 透出，不弹系统弹窗。
 */
object ProfileExportWriter {

    private const val DIR_NAME = "nga-next"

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
     * 把报告按指定格式写出到手机公共下载目录的 `nga-next/`（Android 10+ 走 MediaStore，免权限）。
     *
     * 调用方应在后台协程中调用；本函数内部已切到 [Dispatchers.IO]。
     *
     * @return [Result.success] 带展示路径 / 字节数；写入异常以 [Result.failure] 透出。
     */
    suspend fun write(
        context: Context,
        data: ProfileReportData,
        format: ProfileExportFormat,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
    ): Result<ExportedFile> = withContext(Dispatchers.IO) {
        runCatching {
            val name = buildFileName(data.uid, data.uname, format, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeToMediaStoreDownloads(context, name, format, data, forumNames, forumStids)
            } else {
                writeToLegacyDownloads(context, name, format, data, forumNames, forumStids)
            }
        }
    }

    /** Android 10+：MediaStore.Downloads → `Download/nga-next/<name>`。 */
    private fun writeToMediaStoreDownloads(
        context: Context,
        name: String,
        format: ProfileExportFormat,
        data: ProfileReportData,
        forumNames: Map<Long, String>,
        forumStids: Map<Long, Long>,
    ): ExportedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, format.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DIR_NAME")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("无法在公共下载目录创建文件")
        val bytes: Long
        try {
            val counting = CountingOutputStream(
                resolver.openOutputStream(uri) ?: error("无法打开导出文件输出流"),
            )
            counting.use {
                writeContent(it, format, data, forumNames, forumStids)
            }
            bytes = counting.count
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        return ExportedFile("下载/$DIR_NAME/$name", bytes, format)
    }

    /** Android 10 以下：直接写公共 `Download/nga-next/`；失败回退应用外部下载目录。 */
    private fun writeToLegacyDownloads(
        context: Context,
        name: String,
        format: ProfileExportFormat,
        data: ProfileReportData,
        forumNames: Map<Long, String>,
        forumStids: Map<Long, Long>,
    ): ExportedFile {
        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            DIR_NAME,
        )
        val fallbackDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
            DIR_NAME,
        )
        val targetDir = when {
            runCatching { publicDir.mkdirs() || publicDir.isDirectory }.getOrDefault(false) -> publicDir
            runCatching { fallbackDir.mkdirs() || fallbackDir.isDirectory }.getOrDefault(false) -> fallbackDir
            else -> error("无法创建导出目录：${publicDir.absolutePath}")
        }
        val file = File(targetDir, name)
        file.outputStream().use { out ->
            writeContent(out, format, data, forumNames, forumStids)
        }
        return ExportedFile(file.absolutePath, file.length(), format)
    }

    private fun writeContent(
        out: OutputStream,
        format: ProfileExportFormat,
        data: ProfileReportData,
        forumNames: Map<Long, String>,
        forumStids: Map<Long, Long>,
    ) {
        val utf8 = Charsets.UTF_8
        when (format) {
            ProfileExportFormat.BBCode ->
                out.write(ProfileExport.buildBbcode(data, forumNames, forumStids).toByteArray(utf8))
            ProfileExportFormat.HTML ->
                out.write(ProfileExport.buildStandaloneHtml(data, forumNames, forumStids).toByteArray(utf8))
            ProfileExportFormat.PNG -> {
                val bitmap = ProfilePngBitmap.render(data, forumNames, forumStids)
                try {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    /** 统计写出字节数的小包装。 */
    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            count += len
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()
    }
}
