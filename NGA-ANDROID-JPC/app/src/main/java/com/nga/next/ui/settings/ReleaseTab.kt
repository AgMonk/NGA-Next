package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.app.AppContainer
import com.nga.next.mmkv.SettingsStore

/**
 * 设置页「更新」分页（B7.4，原「版本升级」改名）。
 *
 * 保留本文件是为了让 `SettingsScreen` 的 tab 2 语义（「这一格是更新」）仍然显式可读，
 * 而不是直接在 pager 里调一个跨包 composable。
 *
 * 正文统一由 [AppReleaseContent] 出（正式版 / 开发版通道切换）；页尾挂「启动时检查新版本」开关（B1.9）：
 * 关掉后冷启动不发那一次 `releases/latest` 请求，与页内手动刷新互不影响（只检查正式版）。
 */
@Composable
fun ReleaseTab(container: AppContainer, modifier: Modifier = Modifier) {
    var checkOnStartup by remember { mutableStateOf(SettingsStore.checkReleaseOnStartup) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // weight(fill = false)：内容不满一屏时按自身高度贴顶（避免被 pager 垂直居中），
        // 正式版列表/长说明超出时则限制在剩余高度内滚动，保证页尾的启动检查开关仍可见。
        AppReleaseContent(container = container, modifier = Modifier.weight(1f, fill = false))
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "启动时检查新版本", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "冷启动后最多每 24 小时查一次 GitHub 正式版 Release；失败静默，不下载、不安装。当前为开发版时不推送正式版更新提醒；可在「更新」页切换到开发版通道手动下载。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = checkOnStartup,
                        onCheckedChange = {
                            checkOnStartup = it
                            SettingsStore.checkReleaseOnStartup = it
                        },
                    )
                }
            }
        }
    }
}
