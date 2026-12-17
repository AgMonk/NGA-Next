package com.nga.next.ui.item

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nga.next.ui.image.NgaImageUrl

/** 图标尺寸（dp）：与商店卡片主图一致。 */
private val ITEM_ICON_SIZE = 44.dp

/** 首屏转圈：四态之一的 loading。 */
@Composable
internal fun ItemCenterLoading() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { CircularProgressIndicator() }
}

/** 错误态：服务端文案 + 重试按钮。 */
@Composable
internal fun ItemErrorPanel(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

/** 空列表态文案。 */
@Composable
internal fun ItemEmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

/** 分组标题（可用 / 不可用两段）。 */
@Composable
internal fun ItemSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

/** 加载更多行：商店 / 背包续页入口。 */
@Composable
internal fun ItemLoadMoreRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        TextButton(onClick = onClick) { Text("加载更多") }
    }
}

/**
 * 道具图标：相对静态资源路径经 [NgaImageUrl.direct] 还原直连；地址不可用或加载失败时
 * 用名称前两个字符兜底，不留裂图占位。
 */
@Composable
internal fun ItemIcon(iconPath: String?, fallback: String?) {
    val url = remember(iconPath) { NgaImageUrl.direct(iconPath) }
    if (url != null) {
        AsyncImage(
            model = url,
            contentDescription = fallback,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(ITEM_ICON_SIZE)
                .clip(RoundedCornerShape(6.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(ITEM_ICON_SIZE)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fallback?.take(2) ?: "?",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 只读浏览下的禁用操作按钮。
 *
 * 硬约束：购买 / 使用 / 购买并使用 / 赠送本轮不实现。按钮必须**禁用并注明「暂不支持」**，
 * 不做那种点了没反应也没字的灰色死按钮；这里不挂任何点击动作，也不会触发请求。
 */
@Composable
internal fun DisabledActionButton(label: String) {
    TextButton(onClick = {}, enabled = false) { Text(label) }
    Text(
        text = "暂不支持",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 道具详情弹窗（商店条目共用）。
 *
 * 只展示名称、大类、说明、购买权限、标价 / 持有数量；写操作按钮禁用并标注「暂不支持」，
 * 不提供任何会扣银币或改变道具状态的入口。
 */
@Composable
internal fun ItemDetailDialog(
    title: String,
    typeLabel: String,
    description: String,
    permission: String?,
    priceText: String?,
    countText: String?,
    actionLabel: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    countText?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (description.isNotBlank()) {
                    Text(text = description, style = MaterialTheme.typography.bodyMedium)
                }
                if (!permission.isNullOrBlank()) {
                    Text(
                        text = "购买需要：$permission",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                priceText?.let {
                    Text(text = it, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = "「$actionLabel」暂不支持：本端仅提供只读浏览，未接入购买 / 使用等写操作。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {}, enabled = false) { Text(actionLabel) }
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

// ------------------------------------------------------------ 13.4 写操作弹窗

/**
 * 二次确认弹窗：堆叠合并、解锁库存这类无参数动作的确认入口。
 *
 * @param enabled 写操作进行中禁用确认，防重复提交
 */
@Composable
internal fun ItemConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled) { Text(confirmLabel) }
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 数字输入弹窗：拆分数量 / 出售价格这类单参数动作。
 *
 * 仅允许数字；解析失败或空串回落 [fallback]，并钳到 ≥ [min]。
 *
 * @param enabled 写操作进行中禁用确认
 */
@Composable
internal fun ItemNumberInputDialog(
    title: String,
    hint: String,
    initial: String,
    min: Int,
    fallback: Int,
    enabled: Boolean,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(title) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hint, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        text = input.filter { it.isDigit() }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(text.trim().toIntOrNull()?.coerceAtLeast(min) ?: fallback)
                },
                enabled = enabled,
            ) { Text("确认") }
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 挂售弹窗：价格 + `use_repu` 开关（§9）。
 *
 * @param useRepuInit 开关初值
 * @param enabled 写操作进行中禁用确认
 */
@Composable
internal fun ItemStoreSellDialog(
    title: String,
    initialPrice: String,
    useRepuInit: Boolean,
    enabled: Boolean,
    onConfirm: (price: Int, useRepu: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var price by remember(title) { mutableStateOf(initialPrice) }
    var useRepu by remember(title) { mutableStateOf(useRepuInit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = price,
                    onValueChange = { input -> price = input.filter { it.isDigit() } },
                    singleLine = true,
                    label = { Text("挂售价格（留空按 0）") },
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "使用声望（use_repu）",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(checked = useRepu, onCheckedChange = { useRepu = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(price.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0, useRepu)
                },
                enabled = enabled,
            ) { Text("确认挂售") }
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 兑换码弹窗：`code` + 可选 `arg`（§8 `codeUse`）。
 *
 * @param enabled 写操作进行中禁用确认
 */
@Composable
internal fun ItemCodeDialog(
    enabled: Boolean,
    onConfirm: (code: String, arg: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var arg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("使用兑换码", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    singleLine = true,
                    label = { Text("兑换码") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = arg,
                    onValueChange = { arg = it },
                    singleLine = true,
                    label = { Text("可选参数（arg）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(code.trim(), arg.takeIf { it.isNotBlank() }) },
                enabled = enabled,
            ) { Text("兑换") }
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
