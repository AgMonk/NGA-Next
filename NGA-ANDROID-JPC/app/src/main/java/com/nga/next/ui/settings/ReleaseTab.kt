package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.BuildConfig

/**
 * 「版本升级」分页（对齐 nga-kot `AppReleaseFragment`）。
 *
 * 本项目暂未落地 Release 查询接口：旧 App 由 `AppReleaseProvider` 打 Gitee releases API
 * （`gitee.com/api/v5/repos/.../releases`）拉版本列表，这里先展示构建信息与「检查更新」入口，
 * 接口接入后再把版本列表/更新说明/下载入口补上。
 */
@Composable
fun ReleaseTab() {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoRow(label = "应用包名", value = BuildConfig.APPLICATION_ID)
                InfoRow(label = "版本名", value = BuildConfig.VERSION_NAME)
                InfoRow(label = "版本号", value = BuildConfig.VERSION_CODE.toString())
                InfoRow(label = "构建类型", value = BuildConfig.BUILD_TYPE)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "检查更新", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "版本更新查询接口尚未接入。旧 App 走 Gitee releases API，本项目暂未落对应查询接口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    // TODO: 接入 release 查询后，在这里触发检查更新并展示最新版本号 / 更新说明 / 下载入口。
                    onClick = {},
                    enabled = false,
                ) { Text("检查更新（待接入）") }
                Text(
                    text = "TODO: 对齐 nga-kot `AppReleaseProvider`，按 page/per_page/direction 拉取发布记录，" +
                        "替换掉当前的静态构建信息卡。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 一行「标签 + 值」的版本信息。 */
@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
