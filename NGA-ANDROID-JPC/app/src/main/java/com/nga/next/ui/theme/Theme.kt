package com.nga.next.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * 全局主题：按 [NgaThemeOption] 所选的色板（或系统动态配色）产出 Material3 `ColorScheme`。
 *
 * 深浅口径（10）：
 * - 暗黑（dark）档：恒深色；
 * - 动态配色（dynamic）：深浅跟随系统；
 * - 官方浅色三档：默认恒浅色，开启「跟随系统深色模式」后随系统深浅切换。
 *
 * 映射口径（四套逐字段相同，见 [schemeOf]）：
 * `primary=border0, onPrimary=inverttxt1, primaryContainer=bg3, onPrimaryContainer=txt,
 * secondary=border5, onSecondary=inverttxt1, tertiary=link, onTertiary=inverttxt1,
 * background=bg0, onBackground=txt, surface=bg1, onSurface=txt,
 * surfaceVariant=bg2, onSurfaceVariant=txt2, outline=border1, outlineVariant=border3,
 * error=border6, onError=inverttxt1, scrim=gbg0`。
 */

/**
 * 推算当前是否走深色方案（纯函数，便于 JVM 单测覆盖分支）。
 *
 * @param option 当前配色选项
 * @param followSystemDark 官方浅色档是否跟随系统深色（动态配色不受此开关影响）
 * @param systemDark 系统当前是否处于深色模式
 */
internal fun themeDark(option: NgaThemeOption, followSystemDark: Boolean, systemDark: Boolean): Boolean = when {
    option == NgaThemeOption.DARK -> true
    option.dynamic -> systemDark
    followSystemDark -> systemDark
    else -> false
}

/** 把一套官方色板映射成 Material3 `ColorScheme`；[dark] 决定套浅色还是深色函数。 */
internal fun schemeOf(option: NgaThemeOption, dark: Boolean = option == NgaThemeOption.DARK) =
    with(option.palette) {
        if (dark) {
            darkColorScheme(
                primary = border0,
                onPrimary = inverttxt1,
                primaryContainer = bg3,
                onPrimaryContainer = txt,
                secondary = border5,
                onSecondary = inverttxt1,
                tertiary = link,
                onTertiary = inverttxt1,
                background = bg0,
                onBackground = txt,
                surface = bg1,
                onSurface = txt,
                surfaceVariant = bg2,
                onSurfaceVariant = txt2,
                outline = border1,
                outlineVariant = border3,
                error = border6,
                onError = inverttxt1,
                scrim = gbg0,
            )
        } else {
            lightColorScheme(
                primary = border0,
                onPrimary = inverttxt1,
                primaryContainer = bg3,
                onPrimaryContainer = txt,
                secondary = border5,
                onSecondary = inverttxt1,
                tertiary = link,
                onTertiary = inverttxt1,
                background = bg0,
                onBackground = txt,
                surface = bg1,
                onSurface = txt,
                surfaceVariant = bg2,
                onSurfaceVariant = txt2,
                outline = border1,
                outlineVariant = border3,
                error = border6,
                onError = inverttxt1,
                scrim = gbg0,
            )
        }
    }

/**
 * 根主题容器。
 *
 * @param themeKey 主题 key（`teal` / `default` / `purple` / `dark` / `dynamic`）；默认读 [ThemeState.key]。
 *   函数体内再次读取 [ThemeState] 的可观察状态：`select()` 改值后本节点随快照失效重组，
 *   整棵子树即时换色，无需重启 Activity；入参仅为外部显式指定保留。
 * @param content 子树
 */
@Composable
fun NgaTheme(
    themeKey: String = ThemeState.key,
    content: @Composable () -> Unit,
) {
    val stateKey = ThemeState.key
    val option = NgaThemeOption.of(themeKey.takeIf { it.isNotBlank() } ?: stateKey)
    val systemDark = isSystemInDarkTheme()
    val dark = themeDark(option, ThemeState.followSystemDark, systemDark)
    val context = LocalContext.current

    val scheme = when {
        // 动态配色：Android 12（API 31）及以上取系统 Material You 色板；低版本回落官方色板，不崩。
        option.dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> schemeOf(option, dark)
    }
    MaterialTheme(
        colorScheme = scheme,
        content = content,
    )
}
