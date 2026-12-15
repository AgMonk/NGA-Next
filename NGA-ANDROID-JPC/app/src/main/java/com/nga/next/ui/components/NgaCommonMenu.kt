package com.nga.next.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.util.Base64

/**
 * 旧 App `res/menu/common_menu.xml` 的 Compose 版（`MainActivity` 里挂在每个 tab 的 Toolbar 上）。
 *
 * 条目、顺序与文案逐条对齐 nga-kot：提醒 → 私信 → 主题历史 → 回复历史 → 举报记录 → 收藏夹 → 找人 → Base64转换器。
 * 差别两处：① nga-kot 的「提醒」是 `showAsAction="ifRoom"` 的独立图标，其余进溢出菜单，
 * 这里**全部进溢出菜单**，避免顶栏在 411dp 宽度下塞三个图标把标题挤成「社…」；
 * ② 渲染顺序按「能不能点」分组——页面级条目与已接入的通用条目在上，未接入的统一收进
 * 底部「以下入口待接入」分组，不再让六条灰项把可用入口顶出屏幕。
 *
 * **未接入的能力不删除、只禁用**：`onXxx = null` 时该项仍占位，分组内标「待接入」。
 * 理由——canonical 功能清单（nga-kot）里有的入口，界面上必须能看见缺口在哪，
 * 否则下一轮排期会以为这块没要求（对应 功能追踪表 第 20 章 `B*` 条目）。
 *
 * 扩展位：`showNotices = false` 隐藏菜单内「提醒」行（页面已把提醒提到顶栏时用）；
 * `trailing` 是调用方页面级菜单项，渲染在通用条目之前，`dismiss` 关闭下拉。
 */
@Composable
fun NgaCommonMenuButton(
    onNotices: (() -> Unit)? = null,
    onMessages: (() -> Unit)? = null,
    onTopicHistory: (() -> Unit)? = null,
    onReplyHistory: (() -> Unit)? = null,
    onReportHistory: (() -> Unit)? = null,
    onFavorites: (() -> Unit)? = null,
    onFindUser: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    showNotices: Boolean = true,
    trailing: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var showBase64 by remember { mutableStateOf(false) }

    IconButton(modifier = modifier, onClick = { expanded = true }) {
        Icon(NgaIcons.MoreVert, contentDescription = "更多")
    }

    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        // 排序：能用的入口全在前，未接入的收进底部分组。
        // 旧版把「私信/主题历史/回复历史/举报记录/收藏夹/找人」六条灰项排在最前，
        // 下拉一打开半屏都是「待接入」，真正的排序/精华区被挤到下面看不见（2026-12-15 真机验收）。
        val entries = listOf(
            CommonEntry("提醒", onNotices),
            CommonEntry("私信", onMessages),
            CommonEntry("主题历史", onTopicHistory),
            CommonEntry("回复历史", onReplyHistory),
            CommonEntry("举报记录", onReportHistory),
            CommonEntry("收藏夹", onFavorites),
            CommonEntry("找人", onFindUser),
        ).filter { showNotices || it.label != "提醒" }

        // 页面级条目（排序 / 精华区 / 复制 / 收藏版面）优先——它们都是当前页真正能点的。
        trailing?.invoke { expanded = false }

        entries.filter { it.handler != null }.forEach { entry ->
            // 图标一律不画：旧 App 走的是系统溢出菜单（无图标），混着画会让有图标/无图标两段
            // 文字缩进不齐（真机验收里「收藏夹待接入」还因此和「待接入」贴在一起）。
            DropdownMenuItem(
                text = { Text(entry.label) },
                onClick = {
                    expanded = false
                    entry.handler?.invoke()
                },
            )
        }

        // Base64 转换器是纯本地工具（旧 App `Base64ConverterActivity`），不依赖登录与网络，
        // 所以永远可用：它自己弹窗，不走外面回调。
        DropdownMenuItem(
            text = { Text("Base64转换器") },
            onClick = {
                expanded = false
                showBase64 = true
            },
        )

        val pending = entries.filter { it.handler == null }
        if (pending.isNotEmpty()) {
            HorizontalDivider()
            Text(
                text = "以下入口待接入",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
            )
            pending.forEach { entry ->
                // 未接入的能力不删除、只禁用：仍然占位，让缺口在界面上可见（见文件 KDoc）。
                DropdownMenuItem(
                    enabled = false,
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(entry.label)
                            Text(
                                text = "待接入",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {},
                )
            }
        }
    }

    if (showBase64) Base64ConverterDialog(onDismiss = { showBase64 = false })
}

/** 一条通用菜单项：`handler == null` 即「旧 App 有、本项目还没接」的占位条目。 */
private data class CommonEntry(
    val label: String,
    val handler: (() -> Unit)?,
)

/**
 * Base64 转换器（旧 App `Base64ConverterActivity` 的最小等价物）。
 *
 * 旧 App 只做「输入 → 编码/解码 → 一键复制」，这里保留同一件事，改成弹窗：
 * 工具类小功能为它单独开一个路由页不值得，弹窗还能保住调用方页面的滚动位置。
 * 解码失败按「不是合法的 Base64」提示，不抛异常（用户手输的场景占多数）。
 */
@Composable
private fun Base64ConverterDialog(onDismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun encode() {
        output = runCatching { Base64.getEncoder().encodeToString(input.toByteArray()) }
            .getOrElse { error = it.message; "" }
        error = null
    }

    fun decode() {
        val decoded = runCatching { String(Base64.getDecoder().decode(input.trim())) }
        decoded.onSuccess { output = it; error = null }
            .onFailure { output = ""; error = "不是合法的 Base64 文本" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Base64 转换器") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("原文 / 密文") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { encode() }) { Text("编码") }
                    TextButton(onClick = { decode() }) { Text("解码") }
                }
                OutlinedTextField(
                    value = output,
                    onValueChange = { output = it },
                    label = { Text("结果") },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = false,
                    keyboardActions = KeyboardActions(onDone = null),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = "结果框可直接长按复制；ImeAction 说明见 功能追踪表 B1.3。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = { input = ""; output = ""; error = null }) { Text("清空") }
        },
    )
}