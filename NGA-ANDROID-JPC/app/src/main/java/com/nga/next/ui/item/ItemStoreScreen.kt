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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.nga.next.viewmodel.ItemStoreViewModel
import com.nga.webapi.model.ItemType
import com.nga.webapi.model.StoreItem
import com.nga.webapi.model.itemTypeLabel

/**
 * 道具商店页（B2.8，只读浏览）。
 *
 * 四态：首屏转圈 / 未登录 / 错误+重试 / 内容（含空列表）。大类筛选切换重拉第 1 页，
 * 「加载更多」续拉下一页。条目点击弹出详情；**购买 / 购买并使用按钮禁用并注明「暂不支持」**，
 * 本页不发起任何写请求。
 */
@Composable
fun ItemStoreScreen(
    vm: ItemStoreViewModel,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
    /** 13.6 创建道具入口：非空时在筛选行尾显示「创建道具」按钮（弹窗由 MeScreen 托管）。 */
    onOpenCreate: (() -> Unit)? = null,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<StoreItem?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            STORE_FILTERS.forEach { (type, label) ->
                FilterChip(
                    selected = state.selectedType == type,
                    onClick = { vm.selectType(type) },
                    label = { Text(label) },
                )
            }
            if (onOpenCreate != null) {
                TextButton(onClick = onOpenCreate) { Text("创建道具") }
            }
        }

        when {
            state.loading -> ItemCenterLoading()

            state.needLogin -> MeLoginHint(
                onNeedLogin = onNeedLogin,
                detail = "登录账号后，即可浏览道具商店。",
            )

            state.error != null -> ItemErrorPanel(
                message = state.error.orEmpty(),
                onRetry = vm::refresh,
            )

            state.items.isEmpty() -> ItemEmptyHint("商店暂无道具")

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    StoreItemCard(item = item, onClick = { detail = item })
                }
                if (state.morePage) {
                    item { ItemLoadMoreRow(onClick = vm::loadMore) }
                }
            }
        }
    }

    detail?.let { item ->
        ItemDetailDialog(
            title = item.displayName,
            typeLabel = itemTypeLabel(item.type),
            description = item.meta?.description.orEmpty(),
            permission = item.meta?.permission,
            priceText = item.priceText,
            countText = "库存 ${item.count}",
            actionLabel = storeActionLabel(item.type),
            onDismiss = { detail = null },
        )
    }
}

/** 商店大类筛选项：0 = 全部。 */
private val STORE_FILTERS = listOf(
    0 to "全部",
    ItemType.ACTIVATION_CODE to "激活码",
    ItemType.MEDAL to "徽章",
    ItemType.TO_USER to "对人",
    ItemType.TO_REPLY to "对贴",
)

/** 卡片行：图标 + 名称 / 大类 / 价格 / 库存 / 说明，右侧禁用操作按钮。 */
@Composable
private fun StoreItemCard(item: StoreItem, onClick: () -> Unit) {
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
                        text = item.displayName,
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
                Text(
                    text = item.priceText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "库存 ${item.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
            DisabledActionButton(label = storeActionLabel(item.type))
        }
    }
}

/**
 * 商店条目操作名（对齐 web-vite `storeAction`）：对人 / 对贴只能「购买并使用」，
 * 激活码 / 徽章为「购买」。本轮两者都禁用 +「暂不支持」，仅作文案展示。
 */
private fun storeActionLabel(type: Int): String =
    if (type == ItemType.TO_USER || type == ItemType.TO_REPLY) "购买并使用" else "购买"

/** 展示名：元信息名称缺失时回退大类文案。 */
private val StoreItem.displayName: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: itemTypeLabel(type)
