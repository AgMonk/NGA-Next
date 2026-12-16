package com.nga.next.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * 翻页对话框，照旧 App `dialog_pager.xml` + `AbstractPagerListActivity.floatButtonPagerOnclick`：
 * 一个「请输入页码: 1 ~ N」提示、一个数字输入框，外加**首页 / 尾页**两个快捷按钮。
 *
 * 旧 App 用 `IntRangeTextWatcher` 边输边把越界值夹回范围，这里等价地用
 * [coerceIn] 在提交时夹一次，输入框只接受数字且不允许为空串之外的非法字符。
 *
 * @param current 当前页，作为输入框初值
 * @param total 总页数，上界（`≥ 1`）
 * @param onJump 确认后的目标页，已经夹在 `1..total`
 * @param onJumpLast 「尾页」按钮的替代回调（5.3：正文页要发服务端 `page=e` 语义，
 *   不能按 `total` 猜页码——总页数是本地按 `__ROWS / rowsPage` 算的，筛过楼或行数不齐时
 *   会和服务端最后对不上）。null 时仍按 `onJump(total)` 走。
 */
@Composable
fun PageJumpDialog(
    current: Int,
    total: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
    onJumpLast: (() -> Unit)? = null,
) {
val max = total.coerceAtLeast(1)
    // 打开即全选（2026-12-15 用户口径）：用带 selection 的 TextFieldValue，
    // 直接输数字就替换掉原来的页码，不用先手动删
    val initial = current.coerceIn(1, max).toString()
    var text by remember(current, max) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }

    // 旧 App 弹窗后延时 300ms 拉起输入法并全选；Compose 里等首帧焦点即可
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转页码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("请输入页码：1 ~ $max")
OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        val digits = input.text.filter { it.isDigit() }.take(7)
                        text = TextFieldValue(digits, TextRange(digits.length))
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onJump(1) }) { Text("首页") }
                    TextButton(onClick = { if (onJumpLast != null) onJumpLast() else onJump(max) }) { Text("尾页") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onJump(text.text.toIntOrNull()?.coerceIn(1, max) ?: current.coerceIn(1, max)) },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 楼层跳转对话框（旧 App 菜单「楼层跳转」，`ReplyListActivity.goFloor`）：
 * 输入**楼层号**而不是页码，由调用方换算成 `floor / rowsPage + 1` 再落到具体楼层。
 *
 * 旧 App 的上界是 `总回复数 - 1`（楼层号从 0 起），这里同样按 `0..totalFloors-1` 夹。
 */
@Composable
fun FloorJumpDialog(
    totalFloors: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val max = (totalFloors - 1).coerceAtLeast(0)
var text by remember(max) {
        mutableStateOf(TextFieldValue("1", TextRange(0, 1)))
    }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("楼层跳转") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("请输入楼层号：0 ~ $max（0 为楼主）")
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        val digits = input.text.filter { it.isDigit() }.take(7)
                        text = TextFieldValue(digits, TextRange(digits.length))
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onJump(text.text.toIntOrNull()?.coerceIn(0, max) ?: 0) },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}