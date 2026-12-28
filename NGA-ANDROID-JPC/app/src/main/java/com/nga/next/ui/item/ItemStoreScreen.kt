package com.nga.next.ui.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import com.nga.next.viewmodel.ItemStoreViewModel
import com.nga.next.viewmodel.ItemUseLogic
import com.nga.webapi.model.ItemType
import com.nga.webapi.model.StoreItem
import com.nga.webapi.model.itemTypeLabel

/**
 * 道具商店页（B2.8 浏览 + 13.2 购买 / 购买并使用）。
 *
 * 四态：首屏转圈 / 未登录 / 错误+重试 / 内容（含空列表）。大类筛选切换重拉第 1 页，
 * 「加载更多」续拉下一页。条目详情与卡片操作按钮：
 * - 激活码：填数量「购买」；
 * - 徽章：确认购买 1 个；
 * - 对人 / 对贴：弹窗填写目标后「购买并使用」。
 */
@Composable
fun ItemStoreScreen(
    vm: ItemStoreViewModel,
    onNeedLogin: () -> Unit,
    modifier: Modifier = Modifier,
    /** 当前登录用户 uid：使用 / 购买并使用弹窗里「徽章固定对自己」与「填自己」用。 */
    selfUid: Long? = null,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var detail by remember { mutableStateOf<StoreItem?>(null) }
    var dialog by remember { mutableStateOf<StoreDialog?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    fun openAction(item: StoreItem) {
        dialog = when (ItemUseLogic.storeAction(item.type)) {
            ItemUseLogic.StoreAction.BUY_AND_USE -> StoreDialog.BuyAndUse(item)
            ItemUseLogic.StoreAction.BUY ->
                if (item.type == ItemType.ACTIVATION_CODE) StoreDialog.BuyCount(item)
                else StoreDialog.BuyConfirm(item)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                    StoreItemCard(
                        item = item,
                        busy = state.busy,
                        onClick = { detail = item },
                        onAction = { openAction(item) },
                    )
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
        ItemDetailDialog(
            title = item.displayName,
            typeLabel = itemTypeLabel(item.type),
            description = item.meta?.description.orEmpty(),
            permission = item.meta?.permission,
            priceText = item.priceText,
            countText = "库存 ${item.count}",
            actionLabel = ItemUseLogic.storeActionLabel(item.type),
            actionEnabled = !state.busy,
            onAction = {
                detail = null
                openAction(item)
            },
            onDismiss = { detail = null },
        )
    }

    when (val current = dialog) {
        is StoreDialog.BuyConfirm -> ItemConfirmDialog(
            title = "购买道具",
            text = "以 ${current.item.priceText} 购买 1 个「${current.item.displayName}」？",
            confirmLabel = "购买",
            enabled = !state.busy,
            onConfirm = {
                vm.buy(current.item.id, 1)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        is StoreDialog.BuyCount -> ItemNumberInputDialog(
            title = "购买道具",
            hint = "「${current.item.displayName}」单价 ${current.item.priceText}，在售库存 ${current.item.count}；购买数量：",
            initial = "1",
            min = 1,
            fallback = 1,
            enabled = !state.busy,
            onConfirm = { count ->
                vm.buy(current.item.id, count)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        is StoreDialog.BuyAndUse -> ItemUseArgDialog(
            title = "购买并使用道具",
            itemName = current.item.displayName,
            type = current.item.type,
            typeLabel = itemTypeLabel(current.item.type),
            description = current.item.meta?.description.orEmpty(),
            willConsume = ItemUseLogic.willConsume(current.item.bit),
            selfUid = selfUid,
            enabled = !state.busy,
            confirmLabel = "购买并使用",
            onConfirm = { arg ->
                vm.buyAndUse(current.item.id, arg)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

/** 商店条目操作弹窗状态。 */
private sealed interface StoreDialog {
    data class BuyConfirm(val item: StoreItem) : StoreDialog
    data class BuyCount(val item: StoreItem) : StoreDialog
    data class BuyAndUse(val item: StoreItem) : StoreDialog
}

/** 商店大类筛选项：0 = 全部。 */
private val STORE_FILTERS = listOf(
    0 to "全部",
    ItemType.ACTIVATION_CODE to "激活码",
    ItemType.MEDAL to "徽章",
    ItemType.TO_USER to "对人",
    ItemType.TO_REPLY to "对贴",
)

/** 卡片行：图标 + 名称 / 大类 / 价格 / 库存 / 说明，右侧操作按钮（购买 / 购买并使用）。 */
@Composable
private fun StoreItemCard(
    item: StoreItem,
    busy: Boolean,
    onClick: () -> Unit,
    onAction: () -> Unit,
) {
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
            TextButton(onClick = onAction, enabled = !busy) {
                Text(ItemUseLogic.storeActionLabel(item.type))
            }
        }
    }
}

/** 展示名：元信息名称缺失时回退大类文案。 */
private val StoreItem.displayName: String
    get() = meta?.name?.takeIf { it.isNotBlank() } ?: itemTypeLabel(type)
