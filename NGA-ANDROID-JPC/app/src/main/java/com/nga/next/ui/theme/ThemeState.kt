package com.nga.next.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nga.next.mmkv.SettingsStore

/**
 * 当前界面配色的可观察状态。
 *
 * 读取：首次从 [SettingsStore.themeKey] 反序列化；写入：[select] 同时落 MMKV 与更新 Compose 状态。
 * 切换后快照状态失效，整棵 UI 随重组即时换色，不需要重启 Activity。
 */
object ThemeState {

    /** 当前生效的主题选项；private set 只允许走 [select]，保证 MMKV 与状态不漂移。 */
    var current: NgaThemeOption by mutableStateOf(NgaThemeOption.of(SettingsStore.themeKey))
        private set

    /** 当前主题的落盘 key（`teal` / `default` / `purple` / `dark` / `dynamic`），供 `NgaTheme` 默认参数读取。 */
    val key: String
        get() = current.key

    /** 非动态配色是否跟随系统深色模式；读 [SettingsStore.followSystemDarkTheme]，改写走 [updateFollowSystemDark]。 */
    var followSystemDark: Boolean by mutableStateOf(SettingsStore.followSystemDarkTheme)
        private set

    /** 选中新主题：写 MMKV，再更新可观察状态触发重组。 */
    fun select(option: NgaThemeOption) {
        SettingsStore.themeKey = option.key
        current = option
    }

    /** 写入「跟随系统深色模式」开关：落 MMKV 并更新可观察状态，整棵 UI 即时重算深浅方案。 */
    fun updateFollowSystemDark(enabled: Boolean) {
        SettingsStore.followSystemDarkTheme = enabled
        followSystemDark = enabled
    }
}
