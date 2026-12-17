package com.nga.next.ui.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.ItemCreateField
import com.nga.next.viewmodel.ItemCreateState
import com.nga.webapi.model.ItemType
import com.nga.webapi.model.itemTypeLabel

/**
 * 创建道具表单弹窗（ItemApi.md §7，`func=item&act=new&raw=3`）。
 *
 * 字段：大类（[ItemType] 常量下拉）、子类型、归属 uid（默认当前登录账号，可改）、数量、价格
 * （留空按 0 补）。校验错误逐字段提示；提交中禁用确认按钮；成功回执展示后由 [onDismiss] 关闭。
 *
 * 本弹窗只做创建，不接入购买 / 使用 / 赠送逻辑。
 *
 * @param state 表单与提交状态（由 `ItemCreateViewModel.state` 提供）
 * @param onTypeChange 大类变更回调
 * @param onSubTypeChange 子类型变更回调
 * @param onUidChange 归属用户 ID 变更回调
 * @param onCountChange 数量变更回调
 * @param onPriceChange 价格变更回调
 * @param onSubmit 提交回调（VM 内做校验与防重复提交）
 * @param onDismiss 关闭 / 回执确认回调
 */
@Composable
fun ItemCreateDialog(
    state: ItemCreateState,
    onTypeChange: (String) -> Unit,
    onSubTypeChange: (String) -> Unit,
    onUidChange: (String) -> Unit,
    onCountChange: (String) -> Unit,
    onPriceChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    var typeMenuOpen by remember { mutableStateOf(false) }

    val selectedType = state.type.trim().toIntOrNull()
    val typeLabel = selectedType?.let { itemTypeLabel(it) } ?: "选择大类"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("创建道具", maxLines = 1) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.receipt != null) {
                    Text(
                        text = "已提交：${state.receipt}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    // 大类下拉：取值对齐官方 `ItemType`（1 激活码 / 2 徽章 / 3 对人 / 4 其他 / 5 对贴）。
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { typeMenuOpen = true }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "道具大类",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = typeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        DropdownMenu(
                            expanded = typeMenuOpen,
                            onDismissRequest = { typeMenuOpen = false },
                        ) {
                            TYPE_OPTIONS.forEach { (type, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        typeMenuOpen = false
                                        onTypeChange(type.toString())
                                    },
                                )
                            }
                        }
                    }

                    FormFieldError(state.fieldErrors[ItemCreateField.TYPE])

                    OutlinedTextField(
                        value = state.subType,
                        onValueChange = onSubTypeChange,
                        label = { Text("子类型 ID") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormFieldError(state.fieldErrors[ItemCreateField.SUB_TYPE])

                    OutlinedTextField(
                        value = state.uid,
                        onValueChange = onUidChange,
                        label = { Text("归属用户 ID") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormFieldError(state.fieldErrors[ItemCreateField.UID])

                    OutlinedTextField(
                        value = state.count,
                        onValueChange = onCountChange,
                        label = { Text("数量") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormFieldError(state.fieldErrors[ItemCreateField.COUNT])

                    OutlinedTextField(
                        value = state.price,
                        onValueChange = onPriceChange,
                        label = { Text("价格（留空按 0）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormFieldError(state.fieldErrors[ItemCreateField.PRICE])

                    state.error?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (state.receipt != null) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            } else {
                TextButton(onClick = onSubmit, enabled = !state.submitting) {
                    Text(if (state.submitting) "提交中…" else "提交")
                }
            }
        },
        dismissButton = if (state.receipt != null) {
            null
        } else {
            { TextButton(onClick = onDismiss) { Text("取消") } }
        },
    )
}

/** 逐字段错误文案：无错误时不占位。 */
@Composable
private fun FormFieldError(message: String?) {
    if (message != null) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** 大类可选项：ID 与中文名对齐 `itemTypeLabel`。 */
private val TYPE_OPTIONS = listOf(
    ItemType.ACTIVATION_CODE to itemTypeLabel(ItemType.ACTIVATION_CODE),
    ItemType.MEDAL to itemTypeLabel(ItemType.MEDAL),
    ItemType.TO_USER to itemTypeLabel(ItemType.TO_USER),
    ItemType.UNKNOWN to itemTypeLabel(ItemType.UNKNOWN),
    ItemType.TO_REPLY to itemTypeLabel(ItemType.TO_REPLY),
)
