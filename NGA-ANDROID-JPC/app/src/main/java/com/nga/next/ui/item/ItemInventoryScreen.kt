package com.nga.next.ui.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
 * 道具背包页（B2.9，只读浏览）。
 *
 * 四态：首屏转圈 / 未登录 / 错误+重试 / 内容（含空列表）。条目按状态位拆成「可用」
 * 与「不可用」两段；条目点击弹出详情。**使用 / 赠送按钮禁用并注明「暂不支持」**，
 * 本页不发起任何写请求。
 */
@Composable
fun ItemInventoryScreen(
    vm: ItemInventoryViewModel,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<InventoryItem?>(null) }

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
            modifier = modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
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

    detail?.let { item ->
        ItemDetailDialog(
            title = item.displayName,
            typeLabel = itemTypeLabel(item.type),
            description = item.meta?.description.orEmpty(),
            permission = item.meta?.permission,
            priceText = null,
            countText = "持有 ×${item.count}",
            actionLabel = "使用 / 赠送",
            onDismiss = { detail = null },
        )
    }
}

/** 背包卡片行：图标 + 名称 / 数量 / 大类 / 状态标记 / 说明，右侧禁用操作按钮。 */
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DisabledActionButton(label = "使用")
            DisabledActionButton(label = "赠送")
        }
    }
}

/** 展示名：元信息名称缺失时回退大类文案。 */
private val InventoryItem.displayName: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: itemTypeLabel(type)
