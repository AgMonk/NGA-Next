package com.nga.next.ui.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nga.next.ui.me.MeLoginHint
import com.nga.next.viewmodel.ItemInventoryViewModel
import com.nga.next.viewmodel.ItemUseLogic
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.itemTypeLabel

/**
 * 道具背包页（B2.9 浏览 + 使用）。
 *
 * 四态：首屏转圈 / 未登录 / 错误+重试 / 内容（含空列表）。条目按状态位拆成「可用」
 * 与「不可用」两段；条目点击弹出详情，详情内仅提供「使用」。
 *
 * 写操作仅支持使用库存道具；写操作进行中防重复提交，
 * 成功后 VM 重拉背包，失败 / 成功回执走底部 Snackbar。
 */
@Composable
fun ItemInventoryScreen(
    vm: ItemInventoryViewModel,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
    /** 当前登录用户 uid：使用弹窗里徽章固定对自己 / 「填自己」用。 */
    selfUid: Long? = null,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var detail by remember { mutableStateOf<InventoryItem?>(null) }
    var dialog by remember { mutableStateOf<InventoryDialog?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
            when {
                state.loading -> ItemCenterLoading()

                state.needLogin -> MeLoginHint(
                    onNeedLogin = onNeedLogin,
                    detail = "登录账号后，即可查看自己的道具背包。",
                )

                state.error != null -> ItemErrorPanel(
                    message = state.error.orEmpty(),
                    onRetry = vm::refresh,
                )

                state.items.isEmpty() -> ItemEmptyHint("背包是空的")

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.available.isNotEmpty()) {
                        item { ItemSectionHeader("可用（${state.available.size}）") }
                        items(state.available, key = { it.id }) { item ->
                            InventoryCard(item = item, onClick = { detail = item })
                        }
                    }
                    if (state.unavailable.isNotEmpty()) {
                        item { ItemSectionHeader("不可用（${state.unavailable.size}）") }
                        items(state.unavailable, key = { it.id }) { item ->
                            InventoryCard(item = item, onClick = { detail = item })
                        }
                    }
                    if (state.morePage) {
                        item { ItemLoadMoreRow(onClick = vm::loadMore) }
                    }
                }
            }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    detail?.let { item ->
        InventoryDetailDialog(
            item = item,
            busy = state.busy,
            onUse = { dialog = InventoryDialog.UseInput(item) },
            onDismiss = { detail = null },
        )
    }

    when (val current = dialog) {
        is InventoryDialog.UseInput -> ItemUseArgDialog(
            title = "使用道具",
            itemName = current.item.displayName,
            type = current.item.type,
            typeLabel = itemTypeLabel(current.item.type),
            description = current.item.meta?.description.orEmpty(),
            willConsume = ItemUseLogic.willConsume(current.item.bit),
            selfUid = selfUid,
            enabled = !state.busy,
            confirmLabel = "使用",
            onConfirm = { arg ->
                vm.use(current.item.id, arg)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

/** 背包条目操作弹窗：详情 + 使用入口。 */
@Composable
private fun InventoryDetailDialog(
    item: InventoryItem,
    busy: Boolean,
    onUse: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = itemTypeLabel(item.type),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "持有 ×${item.count}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.stateFlags.isNotEmpty()) {
                    Text(
                        text = item.stateFlags.joinToString("、"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!item.meta?.description.isNullOrBlank()) {
                    Text(
                        text = item.meta?.description.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (!item.meta?.permission.isNullOrBlank()) {
                    Text(
                        text = "购买需要：${item.meta?.permission}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ItemUseLogic.canUse(item.type)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onUse, enabled = !busy && item.available) { Text("使用") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        },
    )
}

/** 背包卡片行：图标 + 名称 / 数量 / 大类 / 状态标记 / 说明；点击弹出详情与使用入口。 */
@Composable
private fun InventoryCard(item: InventoryItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemIcon(iconPath = item.meta?.iconPath, fallback = item.displayName)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${item.displayName} ×${item.count}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = itemTypeLabel(item.type),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.stateFlags.isNotEmpty()) {
                    Text(
                        text = item.stateFlags.joinToString("、"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!item.meta?.description.isNullOrBlank()) {
                    Text(
                        text = item.meta?.description.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!item.meta?.permission.isNullOrBlank()) {
                    Text(
                        text = "购买需要：${item.meta?.permission}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 背包条目操作弹窗状态。 */
private sealed interface InventoryDialog {
    /** 使用：按大类填写目标参数（act=use）。 */
    data class UseInput(val item: InventoryItem) : InventoryDialog
}

/** 展示名：元信息名称缺失时回退大类文案。 */
private val InventoryItem.displayName: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: itemTypeLabel(type)
