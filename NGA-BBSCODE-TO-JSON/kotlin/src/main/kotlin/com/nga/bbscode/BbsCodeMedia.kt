/*
 * 媒体类标签（`[img]` / `[flash]` / `[media]` / `[iframe]`）的地址提取与分派
 * （对齐 web-vite `utils/media.ts` 的 `mediaKindOf` 与 `BbsCodeRender.vue` 的 `mediaUrlOf`）。
 *
 * 为什么按**后缀**而不是标签名分派：NGA 正文里这三个标签长期混用——
 * `[flash]./mon_x.mp4[/flash]`（附件视频）、`[media]./mon_x.jpg[/media]`（图塞进 media）、
 * `[img]./mon_x.mp3[/img]`（音频塞进 img）都真实存在。只看后缀才不会把视频当图片渲染。
 *
 * 地址位置也不固定：
 * - `[img=800,600]addr[/img]`：参数是**显示尺寸**，地址在子节点；
 * - `[flash=video]addr[/flash]` / `[media=audio]addr[/media]`：参数是**类型提示**（官方
 *   `bbscode.js:3579`），地址在子节点；
 * - `[flash=addr]`、`[flash]addr[/flash]`：地址可能落在参数位也可能在子节点，两边都兜。
 * 后缀查不到时回退标签本意：`[img]` 仍按图片（老附件常常没有扩展名），`[flash]`/`[media]`
 * 降级成链接。
 */

package com.nga.bbscode

enum class BbsMediaKind { IMAGE, VIDEO, AUDIO, OTHER }

object BbsCodeMedia {

    private val VIDEO_EXT = setOf(
        "mp4", "m4v", "webm", "ogv", "mov", "avi", "mkv", "flv", "wmv", "mpg", "mpeg", "m3u8",
    )
    private val AUDIO_EXT = setOf(
        "mp3", "m4a", "aac", "wav", "flac", "oga", "ogg", "opus", "wma",
    )
    private val IMAGE_EXT = setOf(
        "jpg", "jpeg", "jfif", "png", "gif", "webp", "bmp", "avif", "svg", "ico", "tif", "tiff",
    )

    /** `[img=800,600]` 这种纯尺寸参数（不是地址）。 */
    private val DIMS_RE = Regex("""^\d+\s*[,x]\s*\d+$""", RegexOption.IGNORE_CASE)
    private val HINT_RE = Regex("""^(video|audio)$""", RegexOption.IGNORE_CASE)
    private val EXT_RE = Regex("""\.([a-z0-9]{2,5})$""", RegexOption.IGNORE_CASE)
    private val FILE_NAME_RE = Regex("""[?&]filename=([^&]+)""", RegexOption.IGNORE_CASE)

    /** 标签里的媒体地址（参数位与子节点都兜，取不到给空串）。 */
    fun addressOf(tag: TagNode): String {
        val value = tagValue(tag).orEmpty()
        if (value.isNotEmpty() && !DIMS_RE.matches(value) && !HINT_RE.matches(value)) return value
        return tagInnerText(tag)
    }

    /** 地址 → 渲染类型；只看后缀（去掉 `?query` / `#hash` 后再取，`?filename=原名.mp4` 很常见）。 */
    fun kindOf(url: String?): BbsMediaKind {
        val ext = extOf(url) ?: return BbsMediaKind.OTHER
        return when {
            ext in VIDEO_EXT -> BbsMediaKind.VIDEO
            ext in AUDIO_EXT -> BbsMediaKind.AUDIO
            ext in IMAGE_EXT -> BbsMediaKind.IMAGE
            else -> BbsMediaKind.OTHER
        }
    }

    /** 展示用文件名：`?filename=` 优先，其次路径末段。 */
    fun nameOf(url: String): String {
        val fromQuery = Regex("""[?&]filename=([^&]+)""", RegexOption.IGNORE_CASE).find(url)
            ?.groupValues?.get(1)
            ?.let { percentDecode(it) }
            ?.takeIf { it.isNotBlank() }
        if (fromQuery != null) return fromQuery
        return url.substringBefore('?').substringBefore('#').substringAfterLast('/').ifBlank { url }
    }

    /**
     * 取扩展名：先看路径，路径没有再看 `?filename=`。
     *
     * 比 web-vite 多兜一层：web-vite 的 `extOf` 只切路径，NGA 附件里
     * `…/read.php?file=xxx&filename=原片.mp4` 这类地址路径没扩展名，只有 `filename`
     * 带后缀，只切路径会把视频判成「其它」去走链接。
     */
    private fun extOf(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val path = trimmed.substringBefore('?').substringBefore('#')
        EXT_RE.find(path)?.let { return it.groupValues[1].lowercase() }
        val fileName = FILE_NAME_RE.find(trimmed)?.groupValues?.get(1) ?: return null
        return EXT_RE.find(fileName)?.groupValues?.get(1)?.lowercase()
    }

    private fun percentDecode(text: String): String = runCatching {
        java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(text)
}
