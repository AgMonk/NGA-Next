package com.nga.next.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * 全局主题：按 [NgaThemeOption] 所选的官方色板产出 Material3 `ColorScheme`。
 *
 * 决策记录：四套即四套，**不再跟随系统深色开关**。
 * 旧实现用 `isSystemInDarkTheme()` 在系统深浅之间切两套色；现已删掉——「暗黑」是四套里唯一的深色方案，
 * 等价于系统深色。这样避免出现「选了经典黄但系统深色又变一套」的第五种配色，四套观感一致、可预测。
 *
 * 映射口径（四套逐字段相同，见 [schemeOf]）：
 * `primary=border0, onPrimary=inverttxt1, primaryContainer=bg3, onPrimaryContainer=txt,
 * secondary=border5, onSecondary=inverttxt1, tertiary=link, onTertiary=inverttxt1,
 * background=bg0, onBackground=txt, surface=bg1, onSurface=txt,
 * surfaceVariant=bg2, onSurfaceVariant=txt2, outline=border1, outlineVariant=border3,
 * error=border6, onError=inverttxt1, scrim=gbg0`。
 *
 * 前三套（teal / default / purple）走 `lightColorScheme`，暗黑（dark）走 `darkColorScheme`。
 */

/** 把一套官方色板映射成 Material3 `ColorScheme`；深浅两套函数逐字段相同。 */
internal fun schemeOf(option: NgaThemeOption) = with(option.palette) {
    val base = if (option == NgaThemeOption.DARK) {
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
    base
}

/**
 * 根主题容器。
 *
 * @param themeKey 主题 key（`teal` / `default` / `purple` / `dark`）；默认读 [ThemeState.key]。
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
    MaterialTheme(
        colorScheme = schemeOf(option),
        content = content,
    )
}
