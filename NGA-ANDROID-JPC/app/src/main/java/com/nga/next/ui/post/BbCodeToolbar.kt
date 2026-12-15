package com.nga.next.ui.post

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 一个 BBCode 包裹动作（工具条按钮）。
 *
 * [placeholder] 用于「没有选中文字」的情况：插入 `[b]粗体[/b]` 并把这段占位词选中，
 * 用户直接打字就是替换占位词，比插入空标签后让用户自己把光标挪进中间省事。
 * 引用 / 代码这类块级标签没有合适的占位词，占位留空。
 */
enum class BbCodeWrap(
    val label: String,
    val open: String,
    val close: String,
    val placeholder: String,
) {
    Bold("加粗", "[b]", "[/b]", "粗体"),
    Italic("斜体", "[i]", "[/i]", "斜体"),
    Underline("下划线", "[u]", "[/u]", "下划线"),
    Strike("删除线", "[del]", "[/del]", "删除线"),
    Quote("引用", "[quote]", "[/quote]", ""),
    Link("链接", "[url]", "[/url]", "链接地址"),
    Image("图片", "[img]", "[/img]", "图片地址"),
    Collapse("折叠", "[collapse]", "[/collapse]", "标题"),
    Code("代码", "[code]", "[/code]", ""),
}

/**
 * 插入后的文本与光标/选区（纯数据，便于 JVM 单测）。
 *
 * @property selectionStart 与 [selectionEnd] 相等时是光标位置，不等时是选区
 */
data class BbCodeEdit(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

/**
 * 把 [wrap] 套到 `[selectionStart, selectionEnd)` 上（纯函数，不碰 Compose）。
 *
 * 口径：
 * - **有选区**：`选中内容` 前后各加一个标签，光标落到 `close` 之后，方便接着往后写；
 * - **无选区**：插入 `open + placeholder + close`，并把占位词**选中**（占位词为空时只落光标在 open 后）；
 * - 选区越界一律夹到 `0..length`，`end < start` 时按单点光标处理，不抛异常。
 *
 * 表情面板需要完整表情表（`smilies` 数据），本工具条不提供表情按钮，避免插入并不存在的表情码。
 */
fun applyBbCodeWrap(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
    wrap: BbCodeWrap,
): BbCodeEdit {
    val s = selectionStart.coerceIn(0, text.length)
    val e = selectionEnd.coerceIn(s, text.length)
    val selected = text.substring(s, e)
    val hasSelection = selected.isNotEmpty()
    val body = if (hasSelection) selected else wrap.placeholder
    val newText = text.substring(0, s) + wrap.open + body + wrap.close + text.substring(e)
    val bodyStart = s + wrap.open.length
    val bodyEnd = bodyStart + body.length
    return if (hasSelection) {
        // 有选区：标签已包住原文，光标移到 close 之后继续写
        val caret = bodyEnd + wrap.close.length
        BbCodeEdit(newText, caret, caret)
    } else {
        // 无选区：选中占位词（空占位词时就是一个光标点）
        BbCodeEdit(newText, bodyStart, bodyEnd)
    }
}

/**
 * BBCode 输入辅助工具条（发帖 / 编辑 / 签名编辑共用同一套）。
 *
 * 只负责「点哪个按钮」→ 抛 [onAction]；文本与光标由宿主托管（[applyBbCodeWrap] 算好后回填），
 * 组件自身不持有状态，方便同一份 UI 挂在不同输入框上。
 *
 * 九个动作按 [FlowRow] 自动换行：1080px 宽度一行只放得下 6 个，横向滚动会把「折叠 / 代码」
 * 藏在屏幕外看不见（真机 2026-12-15 撞到），换行后一眼全见。
 */
@Composable
fun BbCodeToolbar(
    onAction: (BbCodeWrap) -> Unit,
    modifier: Modifier = Modifier,
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        BbCodeWrap.entries.forEach { wrap ->
            TextButton(onClick = { onAction(wrap) }) {
                Text(text = wrap.label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}