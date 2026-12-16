package com.nga.next.ui.post

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * 附件「插入正文」纯函数（追踪表 12.13）。
 *
 * 照旧 App 发帖 / 编辑页附件区每条附件的「插入正文」动作：非图片插 `[attach]./相对路径[/attach]`，
 * 图片按所选尺寸档插 `[img]./相对路径+尺寸后缀[/img]`，落点是正文当前光标处（无选区按光标位置插）。
 *
 * 本文件只放纯函数与枚举，不碰 Android / Compose 组件 API，方便在 JVM 单测里直接钉住
 * 后缀归一、旧后缀剥除、BBCode 形态与选区替换口径。
 */

/**
 * 图片尺寸档位；[suffix] 拼到相对路径末尾（[ORIGINAL] 不补后缀）。
 *
 * 顺序与文案对齐旧 App `getDispThumb(thumb)` 的尺寸选项：完整大小 / 中等 640 / 缩略 320×240 /
 * 小图 130×97 / 微图 60×45。
 */
enum class AttachSize(val label: String, val suffix: String) {
    ORIGINAL("完整大小", ""),
    MEDIUM("中等 640", ".medium.jpg"),
    THUMB("缩略 320×240", ".thumb.jpg"),
    THUMB_S("小图 130×97", ".thumb_s.jpg"),
    THUMB_SS("微图 60×45", ".thumb_ss.jpg"),
}

/**
 * 已知的旧尺寸后缀表，剥除时按「最长 / 最细分」在前：
 * `.thumb_ss.jpg` 必须先于 `.thumb_s.jpg`、`.thumb_s.jpg` 先于 `.thumb.jpg` 匹配，
 * 否则只剥一半会留下 `.s.jpg` 之类的残留后缀。
 */
private val LEGACY_SIZE_SUFFIXES = listOf(
    ".thumb_ss.jpg",
    ".thumb_s.jpg",
    ".thumb.jpg",
    ".medium.jpg",
)

/**
 * 归一附件相对路径：先去掉可能存在的 `./` 前缀，剥掉已有的尺寸后缀（避免叠加出
 * `.thumb.jpg.medium.jpg`），再按 [size] 拼新后缀；最后统一补回 `./` 前缀。
 *
 * [ORIGINAL] 不补后缀，返回 `./<原文件名>`。
 */
fun attachRelativePath(url: String, size: AttachSize): String {
    val withoutPrefix = url.removePrefix("./")
    val base = LEGACY_SIZE_SUFFIXES.fold(withoutPrefix) { acc, suffix -> acc.removeSuffix(suffix) }
    return "./" + base + size.suffix
}

/**
 * 生成插入正文的 BBCode 片段。
 *
 * - 图片：`[img]./mon_xxx/a.jpg.thumb.jpg[/img]`，尺寸后缀由 [attachRelativePath] 按 [size] 拼；
 * - 非图片：`[attach]./mon_xxx/a.pdf[/attach]`，**忽略 [size]**（附件不按尺寸分档）。
 */
fun attachBbCode(url: String, isImg: Boolean, size: AttachSize): String =
    if (isImg) {
        "[img]${attachRelativePath(url, size)}[/img]"
    } else {
        "[attach]${attachRelativePath(url, AttachSize.ORIGINAL)}[/attach]"
    }

/**
 * 从正文移除对某附件的全部引用（对齐旧 App `ON_DELETED_ATTACHMENT`：删已有附件成功后，
 * 把正文里所有该附件的 `[img]…[/img]` / `[attach]…[/attach]` 引用删掉）。
 *
 * 口径：
 * - 先剥除路径上已有的旧尺寸后缀，再按五档尺寸 + 原图路径分别生成标签串移除；
 * - 图片按五档 `[img]`，非图片只按原图路径 `[attach]`（尺寸后缀对附件无意义）；
 * - 未命中任何引用时原样返回；不折叠多余空行（留给用户自己整理）。
 */
fun removeAttachReferences(content: String, relativePath: String): String {
    val base = LEGACY_SIZE_SUFFIXES.fold(
        relativePath.removePrefix("./").removePrefix("/"),
    ) { acc, suffix -> acc.removeSuffix(suffix) }
    var out = content
    AttachSize.entries.forEach { size ->
        val path = "./" + base + size.suffix
        out = out.replace("[img]$path[/img]", "")
    }
    out = out.replace("[attach]./$base[/attach]", "")
    return out
}

/** 允许上传的附件扩展名（对齐旧 App `PostAttachmentUploadFragment` 白名单）。 */
val ALLOWED_ATTACHMENT_EXTENSIONS: Set<String> = setOf("jpg", "jpeg", "png", "gif", "mp3", "mp4", "zip")

/** 附件文件名后缀是否在白名单；无扩展名、大小写差异归一后判断。 */
fun attachmentExtAllowed(fileName: String): Boolean {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return ext in ALLOWED_ATTACHMENT_EXTENSIONS
}

/**
 * 在选区（start..end）处替换插入 [snippet]，光标落到插入内容之后。
 *
 * 口径：
 * - 选区非法（越界 / start > end）夹回文本范围；collapsed 到 0 也算合法，按 0 插；
 * - 即使 [value.selection] 是 [TextRange.Zero] 且正文非空，仍按 0 插入，**不自动改成文末**
 *   （落点由调用方传什么决定，组件不替宿主决策）；
 * - 空文本时插入后光标在末尾（0 + 片段长度）。
 */
fun insertSnippetAtSelection(value: TextFieldValue, snippet: String): TextFieldValue {
    val text = value.text
    val start = value.selection.start.coerceIn(0, text.length)
    val end = value.selection.end.coerceIn(start, text.length)
    val nextText = text.replaceRange(start, end, snippet)
    return TextFieldValue(nextText, TextRange(start + snippet.length))
}
