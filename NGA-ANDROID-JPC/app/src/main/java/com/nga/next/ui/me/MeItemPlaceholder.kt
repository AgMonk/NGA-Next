package com.nga.next.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 道具商店 / 道具背包两 tab 的统一「待接入」空态。
 *
 * TODO(道具)：`NGA-WEB-API/documents/ItemApi.md` 定义了 `func=item` 的商店列表 / 库存列表 /
 * 购买 / 使用 / 堆叠拆分等接口，但 `NGA-WEB-API` 模块里还没有对应的 `ItemApi` 实现；
 * 这里**不自造接口**，先把旧 App 的两个占位 tab 落位，等 `ItemApi` 补齐后再接列表与操作。
 */
@Composable
fun MeItemPlaceholder(
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = "道具接口尚未接入，暂时无法展示列表。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "依据：NGA-WEB-API/documents/ItemApi.md（store / inventory 等接口）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
