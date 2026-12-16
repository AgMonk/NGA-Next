package com.nga.next.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `NgaPalette` / `NgaThemeOption` 纯数据层校验。
 *
 * 只断言枚举与色值常量：不加载 MMKV、不启 Compose 运行时，避免 JVM 单测在本地初始化异常。
 * 对照 web-vite `src/styles/themes.ts` 的 `OFFICIAL_PALETTES` 与 `THEMES`。
 */
class NgaPaletteTest {

    /** 每套必含 token 对应的非空颜色取值（`Color` 不可空，这里排除 `Color.Unspecified`）。 */
    private fun requiredTokens(p: NgaPalette): List<Color> = listOf(
        p.bg0, p.bg1, p.bg2, p.bg3, p.bg4,
        p.gbg0, p.gbg1, p.gbg2, p.gbg3,
        p.border0, p.border0_h, p.border1, p.border2, p.border3,
        p.link, p.link_h, p.link2,
        p.txt, p.txt2,
        p.border5, p.border6,
        p.inverttxt1, p.inverttxt2,
    )

    @Test
    fun `five options exist with exact keys in order`() {
        assertEquals(5, NgaThemeOption.entries.size)
        assertEquals(
            listOf("teal", "default", "purple", "dark", "dynamic"),
            NgaThemeOption.entries.map { it.key },
        )
    }

    @Test
    fun `option order matches green classic yellow purple dark dynamic`() {
        assertEquals(
            listOf("绿色", "经典黄", "淡紫", "暗黑", "动态配色"),
            NgaThemeOption.entries.map { it.label },
        )
    }

    @Test
    fun `dynamic option is flagged and resolvable by key`() {
        assertEquals(NgaThemeOption.DYNAMIC, NgaThemeOption.of("dynamic"))
        assertTrue(NgaThemeOption.DYNAMIC.dynamic)
        assertFalse(NgaThemeOption.TEAL.dynamic)
        assertFalse(NgaThemeOption.DARK.dynamic)
    }

    @Test
    fun `default option is teal and unknown or empty key falls back to teal`() {
        assertEquals(NgaThemeOption.TEAL, NgaThemeOption.DEFAULT)
        assertEquals("teal", NgaThemeOption.DEFAULT.key)
        assertEquals(NgaThemeOption.TEAL, NgaThemeOption.of(null))
        assertEquals(NgaThemeOption.TEAL, NgaThemeOption.of(""))
        assertEquals(NgaThemeOption.TEAL, NgaThemeOption.of("   "))
        assertEquals(NgaThemeOption.TEAL, NgaThemeOption.of("nope"))
    }

    @Test
    fun `every palette has all required tokens populated`() {
        NgaThemeOption.entries.forEach { option ->
            requiredTokens(option.palette).forEach { color ->
                assertFalse(
                    "${option.key} 存在未赋值色",
                    color == Color.Unspecified,
                )
            }
        }
    }

    @Test
    fun `official file traces match web-vite themes`() {
        assertEquals("css_default1.css", NgaThemeOption.TEAL.cssFile)
        assertEquals("js_color1.js", NgaThemeOption.TEAL.colorFile)
        assertEquals("css_default.css", NgaThemeOption.CLASSIC.cssFile)
        assertEquals("js_color.js", NgaThemeOption.CLASSIC.colorFile)
        assertEquals("css_default2.css", NgaThemeOption.PURPLE.cssFile)
        assertEquals("js_color2.js", NgaThemeOption.PURPLE.colorFile)
        assertEquals("css_default3.css", NgaThemeOption.DARK.cssFile)
        assertEquals("js_color3.js", NgaThemeOption.DARK.colorFile)
    }
}
