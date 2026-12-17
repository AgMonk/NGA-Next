package com.nga.next.routes

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nga.next.app.AppContainer
import com.nga.next.data.remote.RemoteAssets
import com.nga.next.data.remote.ThirdPartyEmoteCategory
import com.nga.next.mmkv.SettingsStore
import com.nga.next.mmkv.hiddenEmojiGroupKeysOf
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.settings.EmojiGroupEntry
import com.nga.next.ui.settings.EmojiPackagePreview
import com.nga.next.ui.settings.EmojiPreviewDialog
import com.nga.next.ui.settings.disableAllEmojiGroups
import com.nga.next.ui.settings.emojiPackageEntries
import com.nga.next.ui.settings.emojiSourceLabel
import com.nga.next.ui.settings.enableAllEmojiGroups
import com.nga.next.ui.settings.enabledEmojiGroupCount
import com.nga.next.ui.settings.isEmojiGroupEnabled
import com.nga.next.ui.settings.officialEmojiGroupKey
import com.nga.next.ui.settings.officialEmojiGroups
import com.nga.next.ui.settings.thirdPartyEmoteGroups
import com.nga.next.ui.settings.thirdPartyEmoteGroupKey
import com.nga.next.ui.settings.toggleEmojiGroupHidden
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 表情包独立管理页（B7.5，对齐 nga-kot `EmojiConfigActivity`）。
 *
 * 从设置「增强 → 表情包」入口进入：顶栏返回 + 标题「表情包」；页内按包列出分组，
 * 每行分组显示名 / 条数 / 来源，右侧开关控制该分组在发帖面板是否启用（本地 MMKV 落盘，
 * 不写服务端）；顶部摘要行提供「全开 / 全关」一键切换全部分组；点按或长按分组打开表情网格预览弹窗（对齐旧 App 长按进 `EmojiGroupPreviewActivity`）。
 *
 * 数据口径：官方分组来自内置静态表 [officialEmojiGroups]；第三方分组来自既有仓库
 * [RemoteAssets.thirdPartyEmoteCategories()]，断网 / 未接时回退空表，不伪造远端分组。
 *
 * @param container 应用容器（与同级二级页同口径装配；本页暂未持有 VM）
 * @param onBack 返回上一屏
 */
@Composable
fun EmojiConfigScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    // 第三方分组初始为空：首屏只铺官方分组；远端索引 / 分类 JSON 在 IO 协程里异步拉取，
    // 回来后状态更新再补上第三方分组。拉取耗时或失败都不阻塞首屏、不弹错误（仓库回退空表）。
    var thirdPartyCategories by remember { mutableStateOf<List<ThirdPartyEmoteCategory>>(emptyList()) }
    LaunchedEffect(Unit) {
        thirdPartyCategories = withContext(Dispatchers.IO) {
            RemoteAssets.install(context)
            RemoteAssets.thirdPartyEmoteCategories()
        }
    }

    val official = remember { officialEmojiGroups() }
    val thirdParty = remember(thirdPartyCategories) { thirdPartyEmoteGroups(thirdPartyCategories) }
    val packages = emojiPackageEntries(official, thirdParty)

    val officialByKey = remember(official) { official.associateBy { officialEmojiGroupKey(it) } }
    val thirdPartyByKey = remember(thirdParty) { thirdParty.associateBy { thirdPartyEmoteGroupKey(it) } }

    var hiddenKeys by remember { mutableStateOf(hiddenEmojiGroupKeysOf(SettingsStore.hiddenEmojiGroupKeys)) }
    var previewed by remember { mutableStateOf<EmojiPackagePreview?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    val allGroupKeys = remember(packages) { packages.flatMap { pkg -> pkg.groups.map { it.key } } }
    // 所有开关变更统一走这里：同步内存态 + 写 MMKV（逗号分隔的隐藏集合）。
    fun persistHidden(next: Set<String>) {
        hiddenKeys = next
        SettingsStore.hiddenEmojiGroupKeys = next.joinToString(",")
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "表情包",
                onBack = onBack,
                actions = { TextButton(onClick = { showInfo = true }) { Text("说明") } },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (packages.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "当前没有可用表情包",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "已启用 ${enabledEmojiGroupCount(allGroupKeys, hiddenKeys)} / ${allGroupKeys.size} 个分组",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { persistHidden(enableAllEmojiGroups(allGroupKeys, hiddenKeys)) },
                        enabled = allGroupKeys.any { it in hiddenKeys },
                    ) { Text("全开") }
                    TextButton(
                        onClick = { persistHidden(disableAllEmojiGroups(allGroupKeys, hiddenKeys)) },
                        enabled = allGroupKeys.any { it !in hiddenKeys },
                    ) { Text("全关") }
                }
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    packages.forEach { pkg ->
                        item(key = "pkg-${pkg.label}") {
                            Text(
                                text = pkg.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(pkg.groups, key = { it.key }) { entry ->
                            EmojiGroupRow(
                                entry = entry,
                                enabled = isEmojiGroupEnabled(entry.key, hiddenKeys),
                                onToggle = { enabled ->
                                    persistHidden(toggleEmojiGroupHidden(entry.key, enabled, hiddenKeys))
                                },
                                onPreview = {
                                    previewed = officialByKey[entry.key]
                                        ?.let { EmojiPackagePreview.Official(it) }
                                        ?: thirdPartyByKey[entry.key]
                                            ?.let { EmojiPackagePreview.ThirdParty(it) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    previewed?.let { preview ->
        EmojiPreviewDialog(preview = preview, onDismiss = { previewed = null })
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("表情包") },
            text = { Text("勾选你希望在发帖界面使用的表情包，长按选项可预览表情包内容。") },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("关闭") } },
        )
    }
}

/**
 * 单条表情分组行：标题 + 来源 / 条数 + 启用开关；点按 / 长按打开预览弹窗。
 *
 * 开关即时写 MMKV（旧 App 对应勾选态落 `hiddenGenericEmojiGroup`）；行点击只做预览，
 * 不向正文插入表情码。
 */
@Composable
private fun EmojiGroupRow(
    entry: EmojiGroupEntry,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onPreview: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onPreview, onLongClick = onPreview)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = entry.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${emojiSourceLabel(entry.source)} · ${entry.itemCount} 个表情",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}
