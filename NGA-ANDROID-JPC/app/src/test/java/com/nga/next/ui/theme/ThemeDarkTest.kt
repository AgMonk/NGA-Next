package com.nga.next.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [themeDark] 深浅方案判定纯函数校验：不启 Compose 运行时、不读 MMKV。
 *
 * 口径：暗黑档恒深色；动态配色跟随系统；官方浅色档只在开启「跟随系统深色」后跟随系统。
 */
class ThemeDarkTest {

    @Test
    fun `dark option is always dark regardless of system and follow flag`() {
        assertTrue(themeDark(NgaThemeOption.DARK, followSystemDark = false, systemDark = false))
        assertTrue(themeDark(NgaThemeOption.DARK, followSystemDark = true, systemDark = false))
        assertTrue(themeDark(NgaThemeOption.DARK, followSystemDark = false, systemDark = true))
    }

    @Test
    fun `dynamic option follows system and ignores follow flag`() {
        assertTrue(themeDark(NgaThemeOption.DYNAMIC, followSystemDark = false, systemDark = true))
        assertFalse(themeDark(NgaThemeOption.DYNAMIC, followSystemDark = true, systemDark = false))
    }

    @Test
    fun `light official palette follows system only when follow flag enabled`() {
        assertTrue(themeDark(NgaThemeOption.TEAL, followSystemDark = true, systemDark = true))
        assertFalse(themeDark(NgaThemeOption.TEAL, followSystemDark = true, systemDark = false))
        assertFalse(themeDark(NgaThemeOption.TEAL, followSystemDark = false, systemDark = true))
        assertFalse(themeDark(NgaThemeOption.CLASSIC, followSystemDark = false, systemDark = true))
        assertFalse(themeDark(NgaThemeOption.PURPLE, followSystemDark = false, systemDark = true))
    }
}
