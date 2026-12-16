package com.nga.next.ui.common

import android.content.Context
import android.net.Uri
import java.util.Base64

/**
 * 本地图片选择 → dataURL 的共用工具（2.10 头像上传 / 2.11 签名图片上传）。
 *
 * 服务端 `upload` / `uupload` 要的是 `data:image/<type>;base64,<...>` 文本（`ResourceApi.md` §12），
 * 且实测必须走 `x-www-form-urlencoded`。官方限制：头像 5 张、单张 15MB、png/jpeg/gif；
 * 签名图片单文件上限 15360K。
 */
object LocalImage {
    const val MAX_BYTES: Long = 15L * 1024 * 1024
    val AVATAR_MIMES = setOf("image/png", "image/jpeg", "image/gif")
    val SIGN_IMAGE_MIMES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")

    fun normalizeMime(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

    fun isAvatarMime(mime: String): Boolean = normalizeMime(mime) in AVATAR_MIMES

    fun isSignImageMime(mime: String): Boolean = normalizeMime(mime) in SIGN_IMAGE_MIMES

    /** 字节 → `data:image/...;base64,...`。 */
    fun toDataUrl(mime: String, bytes: ByteArray): String {
        val type = normalizeMime(mime).takeIf { it.isNotBlank() } ?: "image/png"
        return "data:$type;base64," + Base64.getEncoder().encodeToString(bytes)
    }

    data class PickedImage(val mime: String, val bytes: ByteArray)

    /**
     * 从 SAF 返回的 content URI 读取图片。读失败 / 超限 / 不支持的 MIME 返回对应 Result.failure，
     * 文案直接给 UI 展示。
     */
    fun read(context: Context, uri: Uri, allowedMimes: Set<String> = AVATAR_MIMES): Result<PickedImage> {
        val resolver = context.contentResolver
        val mime = normalizeMime(resolver.getType(uri))
        if (mime !in allowedMimes) {
            val label = allowedMimes.joinToString("/") { it.substringAfter('/') }
            return Result.failure(IllegalArgumentException("仅支持 $label 图片"))
        }
        val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            ?: return Result.failure(IllegalStateException("读取图片失败"))
        if (bytes.size > MAX_BYTES) {
            return Result.failure(IllegalArgumentException("图片超过 15MB"))
        }
        return Result.success(PickedImage(mime, bytes))
    }
}