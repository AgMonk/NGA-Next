package com.nga.next.ui.floor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.ReportState

/**
 * 5.13 举报弹窗（对齐 web-vite 的 `ReportDialog.vue`）。
 *
 * 理由来自服务端预定义（`log_post&__act=get_report_predef`，制表符分隔）；
 * 取不到时（游客 / 接口异常）回退 [DEFAULT_REPORT_REASONS]——**举报仍然可以提交**，
 * 手写理由也允许，所以「理由表空」绝不能变成「不能举报」。
 *
 * 理由**可多选**（再点一次取消），与补充说明一起拼成一段自由文本
 * 「理由；理由；说明」提交，连接符与官方 `join('；')` 一致，见 [reportInfoOf]。
 *
 * 提交由宿主持有（[com.nga.next.viewmodel.TopicReadViewModel.submitReport]），成功后
 * 服务端回执（`操作成功`）原样展示：**重复举报不会去重**，会再开一单，回执是唯一凭据。
 */
@Composable
fun ReportDialog(
    state: ReportState,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember(state.tid, state.pid) { mutableStateOf<List<String>>(emptyList()) }
    var detail by remember(state.tid, state.pid) { mutableStateOf("") }
    val reasons = state.reasons.ifEmpty { DEFAULT_REPORT_REASONS }
    val info = reportInfoOf(picked, detail)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.pid > 0) "举报该楼层" else "举报本帖") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    state.receipt != null -> Text(
                        text = "已提交：${state.receipt}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    state.loading -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }

                    else -> {
                        Column(
                            modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()),
                        ) {
                            reasons.forEach { reason ->
                                val selected = reason in picked
                                Text(
                                    text = (if (selected) "☑ " else "☐ ") + reason,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { picked = if (selected) picked - reason else picked + reason }
                                        .heightIn(min = 32.dp)
                                        .padding(vertical = 6.dp),
                                )
                            }
                        }
                        OutlinedTextField(
                            value = detail,
                            onValueChange = { detail = it },
                            label = { Text("补充说明（可空）") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        state.error?.let {
                            Text(
                                text = it,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        // 行为说明：把「多选理由 + 说明怎么拼、什么算没填」讲清楚，
                        // 免得用户以为选中理由后输入框会被忽略（或反过来）。
                        Text(
                            text = "理由可多选（再点一次取消），补充说明可留空。" +
                                "提交时会把选中的理由和说明按点选顺序拼成一段文本（用「；」连接）发给版主，" +
                                "只选理由或只写说明都能提交；两者都空时「提交」不可点。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (state.receipt != null) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            } else {
                TextButton(
                    onClick = { onSubmit(info) },
                    enabled = info.isNotBlank() && !state.submitting && !state.loading,
                ) { Text(if (state.submitting) "提交中…" else "提交") }
            }
        },
        dismissButton = if (state.receipt != null) {
            null
        } else {
            { TextButton(onClick = onDismiss) { Text("取消") } }
        },
    )
}

/**
 * 预定义理由取不到时的兜底词表。
 *
 * 取自 `TopicReadApi.md` §14 的实测 `common` 分类（7 条），与官方前端一致；
 * 服务端换词表时这里只是「旧一点」，不会阻断举报。
 */
internal val DEFAULT_REPORT_REASONS = listOf(
    "不友善的发言",
    "政治敏感内容",
    "违规广告",
    "无关/无意义的内容",
    "敏感/不合适的内容",
    "误导性的标题/内容",
    "未证实的内容",
)

/**
 * 举报内容拼装：`info` 是**一整段自由文本**，口径对齐官方前端
 * `ReportDialog.vue` 的 `info = [...picked, extra].join('；')`。
 *
 * 顺序：先按点选顺序排选中的理由，补充说明放最后；空白项直接丢掉，
 * 两者都空时返回空串（提交按钮据此置灰）。
 *
 * 例：选「违规广告」「政治敏感内容」并写「同一链接刷了三遍」→
 * `违规广告；政治敏感内容；同一链接刷了三遍`。
 */
internal fun reportInfoOf(reasons: List<String>, detail: String): String {
    val parts = reasons.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val tail = detail.trim()
    if (tail.isNotEmpty()) parts += tail
    return parts.joinToString("；")
}
