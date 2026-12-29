package com.nga.next.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nga.next.app.AppContainer

/**
 * 设置页「更新」分页（B7.4，原「版本升级」改名）。
 *
 * 保留本文件是为了让 `SettingsScreen` 的 tab 2 语义（「这一格是更新」）仍然显式可读，
 * 而不是直接在 pager 里调一个跨包 composable。
 *
 * 正文统一由 [AppReleaseContent] 出（正式版 / 开发版通道切换 + 顶部代理下拉）；
 * 「启动时检查新版本」开关已移到「设置-行为」分页（[BehaviorTab]）。
 */
@Composable
fun ReleaseTab(
    container: AppContainer,
    modifier: Modifier = Modifier,
    onOpenProxyConfig: () -> Unit = {},
) {
    AppReleaseContent(
        container = container,
        modifier = modifier.fillMaxWidth(),
        onOpenProxyConfig = onOpenProxyConfig,
    )
}