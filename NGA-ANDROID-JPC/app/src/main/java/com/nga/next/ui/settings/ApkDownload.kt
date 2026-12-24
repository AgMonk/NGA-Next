package com.nga.next.ui.settings

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

/**
 * 生成系统「下载」目录里的 APK 文件名：保留资产原名主体，追加秒级时间戳避免重复下载时
 * 命中 DownloadManager 的「目标文件已存在」失败。资产名缺失或全是非法字符时回退 `NGA-Next`。
 */
internal fun apkDownloadFileName(assetName: String?, nowMillis: Long = System.currentTimeMillis()): String {
    val raw = assetName?.trim().orEmpty()
    val stem = if (raw.endsWith(".apk", ignoreCase = true)) raw.dropLast(4) else raw
    val safeStem = stem
        .replace(Regex("[^A-Za-z0-9._-]+"), "_")
        .trim('_', '.')
        .ifBlank { "NGA-Next" }
    val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMillis))
    return "$safeStem-$timestamp.apk"
}

/**
 * 把 APK 地址交给 Android 系统下载服务（[DownloadManager]）入队，不在应用进程内直接下载。
 *
 * 优先落盘到公共「下载」目录（Android 10+ 无需存储权限；Android 9 及以下由调用方先申请
 * `WRITE_EXTERNAL_STORAGE`）。公共目录入队失败时回退到应用专属外部下载目录，仍由系统下载服务
 * 完成并展示通知。
 */
internal fun enqueueApkDownload(
    context: Context,
    url: String,
    fileName: String,
): Result<Long> {
    if (url.isBlank()) return Result.failure(IllegalArgumentException("APK 下载地址为空"))
    val appContext = context.applicationContext
    val downloadManager = appContext.getSystemService(DownloadManager::class.java)
        ?: return Result.failure(IllegalStateException("系统下载服务不可用"))

    fun buildRequest(): DownloadManager.Request =
        DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription("NGA-Next 安装包")
            .setMimeType(APK_MIME_TYPE)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

    val primary = runCatching {
        downloadManager.enqueue(
            buildRequest().setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName),
        )
    }
    if (primary.isSuccess) return primary

    val fallback = runCatching {
        downloadManager.enqueue(
            buildRequest().setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, fileName),
        )
    }
    if (fallback.isSuccess) return fallback
    return primary
}