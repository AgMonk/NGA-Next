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
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.itemTypeLabel

/**
 * 道具背包页（B2.9 只读浏览 + 13.4 写操作）。
 *
 * 四态：首屏转圈 / 未登录 / 错误+重试 / 内容（含空列表）。条目按状态位拆成「可用」
 * 与「不可用」两段；条目点击弹出详情，详情内提供 13.4 写操作入口：堆叠（同类合并）、
 * 拆分、出售、挂售、解锁库存；页面顶部提供兑换码入口。
 *
 * 购买 / 使用 / 赠送按钮不在本页（13.2 / 13.3 已裁决排除）。写操作进行中防重复提交，
 * 成功后 VM 重拉背包，失败 / 成功回执走底部 Snackbar。
 */
@Composable
fun ItemInventoryScreen(
    vm: ItemInventoryViewModel,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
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
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { dialog = InventoryDialog.CodeInput },
                    enabled = !state.busy,
                ) { Text("使用兑换码") }
            }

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
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    detail?.let { item ->
        InventoryDetailDialog(
            item = item,
            busy = state.busy,
            onStack = { dialog = InventoryDialog.StackConfirm(item) },
            onSplit = { dialog = InventoryDialog.SplitInput(item) },
            onSell = { dialog = InventoryDialog.SellInput(item) },
            onStoreSell = { dialog = InventoryDialog.StoreSellInput(item) },
            onUnlock = { dialog = InventoryDialog.UnlockConfirm(item) },
            onDismiss = { detail = null },
        )
    }

    when (val current = dialog) {
        is InventoryDialog.StackConfirm -> ItemConfirmDialog(
            title = "堆叠合并",
            text = "将背包内与「${current.item.displayName}」同类的道具全部合并为这一张（数量累加）；合并后原独立 ID 不可复原。",
            confirmLabel = "合并",
            enabled = !state.busy,
            onConfirm = {
                vm.stack(current.item.id)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        is InventoryDialog.SplitInput -> ItemNumberInputDialog(
            title = "拆分数目",
            hint = "从「${current.item.displayName}」拆出多少张独立道具（当前持有 ×${current.item.count}）",
            initial = "1",
            min = 1,
            fallback = 1,
            enabled = !state.busy,
            onConfirm = { count ->
                vm.split(current.item.id, count)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        is InventoryDialog.SellInput -> ItemNumberInputDialog(
            title = "出售道具",
            hint = "出售「${current.item.displayName}」的价格（留空按 0）",
            initial = "0",
            min = 0,
            fallback = 0,
            enabled = !state.busy,
            onConfirm = { price ->
                vm.sell(current.item.id, price)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        is InventoryDialog.StoreSellInput -> ItemStoreSellDialog(
            title = "挂售到商店",
            initialPrice = "0",
            useRepuInit = false,
            enabled = !state.busy,
            onConfirm = { price, useRepu ->
                vm.storeSell(current.item.id, price, useRepu)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        is InventoryDialog.UnlockConfirm -> ItemConfirmDialog(
            title = "解锁库存",
            text = "解锁「${current.item.displayName}」？被锁定的道具解锁后才可堆叠 / 拆分 / 出售。",
            confirmLabel = "解锁",
            enabled = !state.busy,
            onConfirm = {
                vm.unlock(uid = null)
                dialog = null
                detail = null
            },
            onDismiss = { dialog = null },
        )

        InventoryDialog.CodeInput -> ItemCodeDialog(
            enabled = !state.busy,
            onConfirm = { code, arg ->
                vm.codeUse(code, arg)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

/** 背包条目操作弹窗：详情 + 13.4 写操作入口。 */
@Composable
private fun InventoryDetailDialog(
    item: InventoryItem,
    busy: Boolean,
    onStack: () -> Unit,
    onSplit: () -> Unit,
    onSell: () -> Unit,
    onStoreSell: () -> Unit,
    onUnlock: () -> Unit,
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onStack, enabled = !busy) { Text("堆叠") }
                    TextButton(onClick = onSplit, enabled = !busy) { Text("拆分") }
                    TextButton(onClick = onSell, enabled = !busy) { Text("出售") }
                    TextButton(onClick = onStoreSell, enabled = !busy) { Text("挂售") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!item.available) {
                        TextButton(onClick = onUnlock, enabled = !busy) { Text("解锁库存") }
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        },
    )
}

/** 背包卡片行：图标 + 名称 / 数量 / 大类 / 状态标记 / 说明；点击弹出详情与写操作入口。 */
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
    /** 堆叠：同类合并（count=0）。 */
    data class StackConfirm(val item: InventoryItem) : InventoryDialog

    /** 拆分：输入拆出数量。 */
    data class SplitInput(val item: InventoryItem) : InventoryDialog

    /** 出售：输入价格（默许 0）。 */
    data class SellInput(val item: InventoryItem) : InventoryDialog

    /** 挂售：价格 + use_repu 开关。 */
    data class StoreSellInput(val item: InventoryItem) : InventoryDialog

    /** 解锁库存：二次确认。 */
    data class UnlockConfirm(val item: InventoryItem) : InventoryDialog

    /** 兑换码：code + 可选 arg。 */
    data object CodeInput : InventoryDialog
}

/** 展示名：元信息名称缺失时回退大类文案。 */
private val InventoryItem.displayName: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: itemTypeLabel(type)
