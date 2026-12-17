package com.nga.next.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.ItemUseLogic

/**
 * 使用 / 购买并使用道具弹窗：按大类收集目标参数并本地校验，通过后把拼好的 `arg` 回调给宿主。
 *
 * - 对人 / 激活码：目标用户 uid（可一键填自己）；
 * - 徽章：固定对自己使用（arg = 自己的 uid）；
 * - 对贴：主题 ID + 可选回复 ID + 立场（支持 1 / 中立 0 / 反对 -1），拼成 `tid\tpid\trecommend`。
 */
@Composable
internal fun ItemUseArgDialog(
    title: String,
    itemName: String,
    type: Int,
    typeLabel: String,
    description: String,
    willConsume: Boolean,
    selfUid: Long?,
    enabled: Boolean,
    confirmLabel: String,
    onConfirm: (arg: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var uid by remember(itemName, title) { mutableStateOf("") }
    var tid by remember(itemName, title) { mutableStateOf("") }
    var pid by remember(itemName, title) { mutableStateOf("") }
    var recommend by remember(itemName, title) { mutableStateOf(0) }
    var error by remember(itemName, title) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$itemName · $typeLabel",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    ItemUseLogic.needsTargetUid(type) -> {
                        OutlinedTextField(
                            value = uid,
                            onValueChange = { input ->
                                uid = input.filter { it.isDigit() }
                                error = null
                            },
                            singleLine = true,
                            label = { Text("目标 uid") },
                            placeholder = { Text("例如 63137267") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val me = selfUid
                        if (me != null && me > 0L) {
                            TextButton(onClick = { uid = me.toString(); error = null }) { Text("填自己") }
                        }
                    }

                    ItemUseLogic.useSelfOnly(type) -> {
                        Text(
                            text = "徽章类道具只能对自己使用（uid ${selfUid ?: "未登录"}）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    ItemUseLogic.needsReplyTarget(type) -> {
                        OutlinedTextField(
                            value = tid,
                            onValueChange = { input ->
                                tid = input.filter { it.isDigit() }
                                error = null
                            },
                            singleLine = true,
                            label = { Text("主题 ID") },
                            placeholder = { Text("例如 47523310") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = pid,
                            onValueChange = { input ->
                                pid = input.filter { it.isDigit() }
                                error = null
                            },
                            singleLine = true,
                            label = { Text("回复 ID（可选）") },
                            placeholder = { Text("留空表示只对主题使用") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1 to "支持", 0 to "中立", -1 to "反对").forEach { (value, label) ->
                                FilterChip(
                                    selected = recommend == value,
                                    onClick = { recommend = value },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Text(
                            text = "请求参数：主题 ID、回复 ID、立场，以制表符拼接。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> Text(
                        text = "该道具暂无使用入口。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (willConsume) {
                    Text(
                        text = "该道具使用后会消耗 1 个，操作不可撤销。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val resolved = ItemUseLogic.resolveArg(
                        type = type,
                        selfUid = selfUid,
                        uidInput = uid,
                        tidInput = tid,
                        pidInput = pid,
                        recommend = recommend,
                    )
                    if (resolved.error != null) {
                        error = resolved.error
                    } else {
                        error = null
                        resolved.arg?.let(onConfirm)
                    }
                },
                enabled = enabled && ItemUseLogic.canUse(type),
            ) { Text(confirmLabel) }
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}