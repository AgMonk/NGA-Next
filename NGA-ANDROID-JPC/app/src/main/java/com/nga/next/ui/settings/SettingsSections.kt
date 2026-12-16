package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 设置页各分页共用的小组件。
 *
 * 抽在这里的理由：全局配置 / 账号管理 / 增强功能三页都要画「标题 + 说明 + 开关（或待接入标记）」，
 * 若每页各写一份 Card + Row，间距、字号、说明文案颜色会慢慢走样；统一成下面几个原语。
 */

/** 分组标题：对齐 nga-kot 全局配置页里 `header_title` 的小标题行（组内首行的淡色标题）。 */
@Composable
fun SettingsSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

/**
 * 一行「标题 + 说明 + 开关」的设置卡片行。
 *
 * 开关即时写 MMKV（由调用方在 [onCheckedChange] 里落盘）；正文类开关多为「下次进入页面生效」，
 * 具体生效口径写在 [description] 里，避免用户以为页内会热切。
 */
@Composable
fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

/** 单选档位：落盘 key + 展示文案 + 可选副文案。 */
data class SettingsOption(
    val key: String,
    val label: String,
    val hint: String? = null,
)

/**
 * 一张「标题 + 说明 + 一组单选档位」的设置卡片。
 *
 * 选中即落盘（由调用方在 [onSelect] 里写 MMKV）；档位本身是普通 `String` key，
 * 归一化与默认兜底由存储层 / 纯函数保证，本组件不判未知值。
 */
@Composable
fun SettingsRadioCard(
    title: String,
    description: String,
    options: List<SettingsOption>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            options.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option.key == selected) { onSelect(option.key) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option.key == selected, onClick = { onSelect(option.key) })
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                        option.hint?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 一条「待接入」增强功能入口：标题 + 说明 + 右侧禁用的「配置」按钮与「待接入」标记。
 *
 * 为什么不把入口按钮做成可用：对应配置页（回复历史 / 额外屏蔽 / 表情包）在本项目还没落地，
 * 点了只会空跳；按既有约定（见 `NgaCommonMenuButton`）未接入的能力不删入口、只标缺口，
 * 方便下一轮排期对照 nga-kot 功能清单补齐。
 */
@Composable
fun PendingEntryRow(
    title: String,
    description: String,
    todo: String,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "待接入",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {}, enabled = false) { Text("配置") }
            }
            Text(
                text = todo,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
