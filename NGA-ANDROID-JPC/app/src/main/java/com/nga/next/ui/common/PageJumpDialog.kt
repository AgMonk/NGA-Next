package com.nga.next.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * 翻页对话框，照旧 App `dialog_pager.xml` + `AbstractPagerListActivity.floatButtonPagerOnclick`：
 * 一个「请输入页码: 1 ~ N」提示、一个数字输入框。
 *
 * 交互口径（2026-12-16 用户口径）：
 * - 打开即全选输入框内页码（带 selection 的 [TextFieldValue]），直接输数字就覆盖原来的页码；
 * - 右下角同一行三个按钮：[PAGE_JUMP_LABEL_FIRST] / [PAGE_JUMP_LABEL_LAST] /
 *   [PAGE_JUMP_LABEL_CONFIRM]，**无「取消」按钮**；确认文案是「确认」不是「确定」；
 * - 纯逻辑（夹值 / 回落 / 过滤 / 全选区间）抽在 [PageJumpLogic]，便于 JVM 单测。
 *
 * @param current 当前页，作为输入框初值（夹在 1..max）
 * @param total 总页数，上界（`≥ 1`）
 * @param onDismiss 点返回键 / 点遮罩关闭弹窗（无「取消」按钮）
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
    val max = pageMax(total)
    // 打开即全选：用带 selection 的 TextFieldValue，直接输数字就替换掉原来的页码，不用先手动删
    val initial = pageInitial(current, total).toString()
    var text by remember(current, max) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, fullSelectLength(initial))))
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
                val pageNow = pageConfirmTarget(text.text, current, total)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            val next = pageStepTarget(text.text, -1, current, total)
                            text = TextFieldValue(next.toString(), TextRange(next.toString().length))
                        },
                        enabled = pageNow > 1,
                        contentPadding = PaddingValues(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(48.dp),
                    ) { Text("−") }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { input ->
                            val digits = filterDigits(input.text)
                            text = TextFieldValue(digits, TextRange(digits.length))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                    OutlinedButton(
                        onClick = {
                            val next = pageStepTarget(text.text, 1, current, total)
                            text = TextFieldValue(next.toString(), TextRange(next.toString().length))
                        },
                        enabled = pageNow < max,
                        contentPadding = PaddingValues(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(48.dp),
                    ) { Text("+") }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = { onJump(1) }) { Text(PAGE_JUMP_LABEL_FIRST) }
                TextButton(
                    onClick = {
                        val target = pageLastTarget(max, onJumpLast != null)
                        if (target != null) onJump(target) else onJumpLast?.invoke()
                    },
                ) { Text(PAGE_JUMP_LABEL_LAST) }
                TextButton(
                    onClick = { onJump(pageConfirmTarget(text.text, current, total)) },
                ) { Text(PAGE_JUMP_LABEL_CONFIRM) }
            }
        },
    )
}

/**
 * 楼层跳转对话框（旧 App 菜单「楼层跳转」，`ReplyListActivity.goFloor`）：
 * 输入**楼层号**而不是页码，由调用方换算成 `floor / rowsPage + 1` 再落到具体楼层。
 *
 * 旧 App 的上界是 `总回复数 - 1`（楼层号从 0 起），这里同样按 `0..totalFloors-1` 夹。
 *
 * 交互口径与 [PageJumpDialog] 统一：打开即全选；右下角同一行「首页 / 尾页 / 确认」，
 * 无「取消」；首页 → 楼层 0（楼主），尾页 → 本地 max，确认夹在 `0..max`、非法回落 0。
 */
@Composable
fun FloorJumpDialog(
    totalFloors: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val max = floorMax(totalFloors)
    var text by remember(max) {
        mutableStateOf(
            TextFieldValue(FLOOR_JUMP_INITIAL_TEXT, TextRange(0, fullSelectLength(FLOOR_JUMP_INITIAL_TEXT))),
        )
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
                        val digits = filterDigits(input.text)
                        text = TextFieldValue(digits, TextRange(digits.length))
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = { onJump(0) }) { Text(PAGE_JUMP_LABEL_FIRST) }
                TextButton(onClick = { onJump(max) }) { Text(PAGE_JUMP_LABEL_LAST) }
                TextButton(
                    onClick = { onJump(floorConfirmTarget(text.text, totalFloors)) },
                ) { Text(PAGE_JUMP_LABEL_CONFIRM) }
            }
        },
    )
}
