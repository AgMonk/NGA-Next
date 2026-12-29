package com.nga.next.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nga.next.mmkv.SettingsStore
import com.nga.next.worker.NoticeNotifyWorker

/**
 * 「行为」分页：主题行点按 / 长按的翻页行为 + 智能发帖优化 + 提醒消息设置。
 *
 * 分组口径对齐 web-vite `SettingsView` 的「行为」标签：交互行为归这里；
 * 纯外观项（配色 / 头像形状 / 签名）与显示渲染项（IP 属地开关 / 正文渲染引擎）见 [AppearanceTab]。
 *
 * MMKV 的读写都是普通 `var`，**不是 Compose 状态**：开关 / 单选用「本地 state 立即反映 + 同时写 MMKV」，
 * 重进页面时从 MMKV 取初值（口径同旧全局配置页）。
 *
 * 提醒消息的清空方式（对齐 web-vite `noticeClearMode`）：本页只做模式选择（只清本地 / 清空远程），
 * 不直接执行清空；实际清空动作在提醒页点「清空」时按这里选中的模式执行。
 */
@Composable
fun BehaviorTab() {
    var clickMode by remember { mutableStateOf(SettingsStore.topicClickPageMode) }
    var longPressMode by remember { mutableStateOf(SettingsStore.topicLongPressMode) }
    var noticeNotify by remember { mutableStateOf(SettingsStore.noticeNotifyEnabled) }
    var noticeClearMode by remember { mutableStateOf(SettingsStore.noticeClearMode) }
    var smartPostPrefill by remember { mutableStateOf(SettingsStore.smartPostPrefillOptimize) }
    var smartPostSubmit by remember { mutableStateOf(SettingsStore.smartPostSubmitOptimize) }
    var checkReleaseOnStartup by remember { mutableStateOf(SettingsStore.checkReleaseOnStartup) }
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionHeader(SettingsGrouping.GROUP_BEHAVIOR_OPEN)
        SettingsRadioCard(
            title = "点按主题时",
            description = "点按列表里的主题行，进入正文后打开哪一页。",
            options = listOf(
                SettingsOption(SettingsStore.TOPIC_CLICK_FIRST, "总是打开第一页"),
                SettingsOption(SettingsStore.TOPIC_CLICK_LAST_READ, "上次看到的页数"),
            ),
            selected = clickMode,
            onSelect = {
                clickMode = it
                SettingsStore.topicClickPageMode = it
            },
        )
        SettingsRadioCard(
            title = "长按主题时",
            description = "长按列表里的主题行，直达最后一页，或弹窗手动选择要打开的页数。",
            options = listOf(
                SettingsOption(SettingsStore.TOPIC_LONG_PRESS_LAST, "打开最后一页"),
                SettingsOption(SettingsStore.TOPIC_LONG_PRESS_CHOOSE, "弹窗选择要打开的页数"),
            ),
            selected = longPressMode,
            onSelect = {
                longPressMode = it
                SettingsStore.topicLongPressMode = it
            },
        )
        SettingsSwitchRow(
            title = "启动时检查新版本",
            description = "冷启动后最多每 24 小时查一次 GitHub 正式版 Release；失败静默，不下载、不安装。当前为开发版时不推送正式版更新提醒；可在「设置 → 更新」页切换到开发版通道手动下载。",
            checked = checkReleaseOnStartup,
            onCheckedChange = {
                checkReleaseOnStartup = it
                SettingsStore.checkReleaseOnStartup = it
            },
        )

        // A16 域名切换：实测等效候选域名单选（默认项即默认域名）。
        DomainSwitchSection()

        SettingsSectionHeader(SettingsGrouping.GROUP_BEHAVIOR_POST)
        SettingsSwitchRow(
            title = "发帖预填优化",
            description = "打开回复 / 引用 / 编辑时自动处理预填正文：引用内容超 250 字折叠、被截断的折叠内容替换为删除线提示、改写回复模板；默认关闭。",
            checked = smartPostPrefill,
            onCheckedChange = {
                smartPostPrefill = it
                SettingsStore.smartPostPrefillOptimize = it
            },
        )
        SettingsSwitchRow(
            title = "超长正文自动加引用框",
            description = "发帖或回复的正文超过 250 字（去掉回复模板与引用框后仍超）时，发送前自动用引用框包住正文；默认关闭。",
            checked = smartPostSubmit,
            onCheckedChange = {
                smartPostSubmit = it
                SettingsStore.smartPostSubmitOptimize = it
            },
        )

        SettingsSectionHeader("提醒消息")
        SettingsSwitchRow(
            title = "新提醒系统通知",
            description = "发现新未读提醒时推送一条系统通知；已有提醒通知时用最新消息覆盖旧内容。",
            checked = noticeNotify,
            onCheckedChange = {
                noticeNotify = it
                SettingsStore.noticeNotifyEnabled = it
                NoticeNotifyWorker.sync(context)
            },
        )
        SettingsRadioCard(
            title = "清空提醒消息",
            description = "在提醒页点击「清空」时采用的方式。只清本地：仅在本机隐藏旧提醒，服务端数据保留；清空远程：同时清空服务端提醒，不可恢复。",
            options = listOf(
                SettingsOption(SettingsStore.NOTICE_CLEAR_LOCAL, "只清本地"),
                SettingsOption(SettingsStore.NOTICE_CLEAR_REMOTE, "清空远程"),
            ),
            selected = noticeClearMode,
            onSelect = {
                noticeClearMode = it
                SettingsStore.noticeClearMode = it
            },
        )
    }
}