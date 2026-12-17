package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nga.next.mmkv.SettingsStore
import com.nga.next.network.NgaDomain

/**
 * A16 设置页「站点域名」分组：候选主域单选 + 一键恢复默认（不再显示「当前生效域名」卡片）。
 * 候选只列实测与主站等效的域名（`bbs.nga.cn` / `ngabbs.com`）；`g.nga.cn` 只 302 跳转、
 * `app.nga.cn` 是 App 落地页（站点接口 404），都不作为备选。
 *
 * - 选择即写 [SettingsStore.webDomain]；网络层由
 *   [com.nga.next.network.DomainRewriteInterceptor] 按当前域动态改写，**无需重建 NgaClient /
 *   重启 App**，切换后的新请求即走所选域名；
 * - 资源域（img / img4 / img8 / user-file 等）不受本次切换影响；
 * - 人工兜底：所选域名打不开时，用户可在本页手动切回其他候选，或点「恢复默认」回到 [NgaDomain.DEFAULT]。
 *
 * @param readCurrent 读当前域名（默认读 [SettingsStore.webDomain]，便于测试注入）。
 * @param write 写入选中域名（默认写 [SettingsStore.webDomain]，便于测试注入）。
 * @param modifier 外层布局修饰符。
 */
@Composable
fun DomainSwitchSection(
    readCurrent: () -> String = { SettingsStore.webDomain },
    write: (String) -> Unit = { SettingsStore.webDomain = it },
    modifier: Modifier = Modifier,
) {
    var current by remember { mutableStateOf(NgaDomain.normalize(readCurrent())) }

    SettingsRadioCard(
        title = "站点域名",
        description = "切换后 API 请求按所选域名动态改写；图片、附件、表情等资源域名不受影响。仅列出实测与主站等效的域名。",
        options = NgaDomain.CANDIDATES.map { host ->
            SettingsOption(
                key = host,
                label = host,
                hint = if (host == NgaDomain.DEFAULT) "默认域名" else null,
            )
        },
        selected = current,
        onSelect = { current = NgaDomain.select(it, write) },
        modifier = modifier,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { current = NgaDomain.resetDefault(write) }) {
            Text("恢复默认")
        }
    }
}
