package com.nga.next.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.viewmodel.UserUiState

/**
 * 签名页（B5.3）。
 *
 * 读：`AccountApi.getSignature(uid)` 回的 BBCode 原文，用现有轻量渲染器 [BbCodeLite]
 * 原样展示（与楼层签名同一套渲染口径；图片/表情占位的已知取舍见 [BbCodeLite]）。
 *
 * 写：仅本人用户中心（[selfUid] 非空且等于资料 uid）显示「编辑签名」入口；看别人保持只读、
 * 未登录不出现按钮。[signatureOverride] 用于保存成功后先按回读原文刷新本地展示（服务端缓存
 * 滞后时仍如实展示旧值，提示条说明延迟）。
 */
@Composable
fun SignaturePanel(
    state: UserUiState.Ready,
    selfUid: Long? = null,
    signatureOverride: String? = null,
    onEdit: () -> Unit = {},
) {
    val raw = signatureOverride
        ?: state.signature?.takeIf { it.isNotBlank() }
        ?: state.user.sign.takeIf { it.isNotBlank() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 编辑入口（2.4）：本人可见，且放在**签名渲染区上方**（2026-12-15 用户口径：
        // 长签名会把底部按钮顶到几屏之外，入口必须一眼可见）；未登录 / 看别人不渲染
        if (selfUid != null && selfUid == state.user.uid) {
            item {
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("编辑签名")
                }
            }
        }

        when {
            raw != null -> item {
                Text(
                    text = BbCodeLite.render(raw),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            state.signature == null -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "签名加载中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "未设置签名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
