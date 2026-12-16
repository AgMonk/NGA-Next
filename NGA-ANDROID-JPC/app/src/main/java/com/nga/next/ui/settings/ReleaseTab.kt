package com.nga.next.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nga.next.app.AppContainer

/**
 * 设置页「版本升级」分页（B7.4）。
 *
 * 旧实现只是一张静态构建信息卡 + 禁用的「检查更新（待接入）」占位按钮——因为当时
 * Release 查询接口没落。现在正文统一由 [AppReleaseContent] 出（加载中 / 已是最新 /
 * 有新版本 / 失败可重试），卡片、更新说明与打开发布页都在那边，这里只做壳。
 *
 * 保留本文件是为了让 `SettingsScreen` 的 tab 2 语义（「这一格是版本升级」）仍然显式可读，
 * 而不是直接在 pager 里调一个跨包 composable。
 */
@Composable
fun ReleaseTab(container: AppContainer, modifier: Modifier = Modifier) {
    AppReleaseContent(container = container, modifier = modifier)
}