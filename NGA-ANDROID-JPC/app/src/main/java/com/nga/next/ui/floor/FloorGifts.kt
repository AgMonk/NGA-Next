package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nga.next.ui.image.NgaImageUrl
import com.nga.webapi.model.PostGift

/** 一行最多展示的礼物数量（官方只渲染前 5 个）。 */
private const val MAX_GIFTS = 5

/**
 * 礼物数量文案：`count >= 2` 显示 `×N`；`count <= 1`（含 0 / 负数，与归一后的 1 同档）
 * 返回 null——只显示图标，不出现「×1」（口径对齐 NGA-WEB-VITE `TopicReplyItem.vue` 的
 * `v-if="g.count > 1"`，2026-12-15 拍板）。
 */
internal fun giftCountText(count: Int): String? =
    if (count >= 2) "×$count" else null

/** 参与渲染的礼物：截前 [MAX_GIFTS] 条；空列表原样返回空。 */
internal fun giftLayoutOf(gifts: List<PostGift>): List<PostGift> = gifts.take(MAX_GIFTS)

/**
 * 楼层礼物（帖子道具）行：图标 + 数量，插在帖子信息下方。
 *
 * 契约来源：官方 `read.js` `commonui.atItems._INFO` 与 web-vite
 * `components/TopicReplyItem.vue` 的 `.gift-row`（flex 居中、item 间隔 6px、图标 32px）；
 * 本端图标按 20dp 渲染，数量用 `labelSmall` + `onSurfaceVariant`；数量为 1 时省略「×1」，
 * 只留图标。名称 / 图标目录在 [PostGift] / `GiftCatalog`，地址统一走 [NgaImageUrl.direct]
 * 转 `/static/res/...` 直连。
 *
 * 空列表时**不产生任何布局**（不占占位）；超过 [MAX_GIFTS] 条只取前 5 条。
 *
 * @param gifts 归一后的礼物列表（`TopicPost.gifts`）
 * @param modifier 外层修饰符
 */
@Composable
fun FloorGifts(gifts: List<PostGift>, modifier: Modifier = Modifier) {
    val items = giftLayoutOf(gifts)
    if (items.isEmpty()) return

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, gift ->
            if (index > 0) Spacer(Modifier.width(6.dp))
            AsyncImage(
                model = NgaImageUrl.direct("/static/res/ngabbs/nga_classic/items/${gift.iconFile}"),
                contentDescription = gift.name,
                modifier = Modifier.size(20.dp),
            )
            // 数量为 1（或非法归一）时只显示图标，不渲染数量文案与间隔
            giftCountText(gift.count)?.let { countText ->
                Spacer(Modifier.width(2.dp))
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
