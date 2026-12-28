package com.nga.next.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * NGA 官方四套界面色板（纯数据，不依赖 Compose 运行时）。
 *
 * 来源：web-vite `src/styles/themes.ts` 的 `OFFICIAL_PALETTES`，官方 `js_color*.js` 实测值（2026-12-09 抓取）；
 * token 名与十六进制值逐字搬运，未自行调色。
 *
 * 官方「界面色调」共 4 档（官方 JS `common.js` 设置面板）：
 * | 官方标签 | 样式文件 | 色板 JS |
 * |---|---|---|
 * | 青（绿） | css_default1.css | js_color1.js |
 * | 默认（黄） | css_default.css | js_color.js |
 * | 紫 | css_default2.css | js_color2.js |
 * | 黑 | css_default3.css | js_color3.js |
 *
 * 本结构只保留实际映射到 Material3 `ColorScheme` 的 token 子集，其余官方 token（quote / uitxt / shaw 等系列）未纳入。
 */
data class NgaPalette(
    /** 页面底色 */
    val bg0: Color,
    /** 面板/卡片底 */
    val bg1: Color,
    /** 表头/悬浮底 */
    val bg2: Color,
    /** 更亮层 */
    val bg3: Color,
    /** 最深层 */
    val bg4: Color,
    /** 深色主题下的分层底（浅色主题下用作灰色阶） */
    val gbg0: Color,
    val gbg1: Color,
    val gbg2: Color,
    val gbg3: Color,
    /** 主边框 / 强调色 */
    val border0: Color,
    /** 主边框悬停 */
    val border0_h: Color,
    /** 次边框 */
    val border1: Color,
    /** 弱边框 */
    val border2: Color,
    /** 更弱边框 */
    val border3: Color,
    /** 链接色 */
    val link: Color,
    /** 链接悬停 */
    val link_h: Color,
    /** 次级链接色 */
    val link2: Color,
    /** 主文本色 */
    val txt: Color,
    /** 次文本色 */
    val txt2: Color,
    /** 橙色（官方 border5） */
    val border5: Color,
    /** 红色（官方 border6） */
    val border6: Color,
    /** 深色主题的反色文本 */
    val inverttxt1: Color,
    val inverttxt2: Color,
)

/** 十六进制（`#rrggbb`）转 Compose `Color`；纯 JVM 可算，不依赖 android.graphics.Color。 */
private fun color(hex: String): Color {
    val rgb = hex.removePrefix("#").toLong(16)
    return Color(0xFF000000 or rgb)
}

/**
 * 官方「青」——绿（nga.178.com 默认配色，社区俗称绿色版）；**默认选中**。
 * 对应 themes.ts `OFFICIAL_PALETTES.teal`。
 */
private val TealPalette = NgaPalette(
    bg0 = color("#f5faf9"),
    bg1 = color("#f0f7f5"),
    bg2 = color("#ecf5f3"),
    bg3 = color("#e6f1ee"),
    bg4 = color("#e1efeb"),
    gbg0 = color("#202425"),
    gbg1 = color("#3a3e3f"),
    gbg2 = color("#565a5b"),
    gbg3 = color("#d4d8d9"),
    border0 = color("#274349"),
    border0_h = color("#79a2a0"),
    border1 = color("#5d8790"),
    border2 = color("#afc6cf"),
    border3 = color("#c8d7de"),
    link = color("#1a3959"),
    link_h = color("#2c5787"),
    link2 = color("#708295"),
    txt = color("#10273f"),
    txt2 = color("#58697b"),
    border5 = color("#ff9c00"),
    border6 = color("#f5541e"),
    inverttxt1 = color("#f5faf9"),
    inverttxt2 = color("#bbb"),
)

/**
 * 官方「默认」——经典黄。
 * 对应 themes.ts `OFFICIAL_PALETTES.default`。
 */
private val ClassicPalette = NgaPalette(
    bg0 = color("#fffcee"),
    bg1 = color("#fff8e7"),
    bg2 = color("#fff6df"),
    bg3 = color("#fff3d5"),
    bg4 = color("#fff0cd"),
    gbg0 = color("#27231c"),
    gbg1 = color("#423d35"),
    gbg2 = color("#5f5951"),
    gbg3 = color("#dfd6cb"),
    border0 = color("#591804"),
    border0_h = color("#bc735e"),
    border1 = color("#a98466"),
    border2 = color("#e6c3a8"),
    border3 = color("#eacfbb"),
    link = color("#1a3959"),
    link_h = color("#2c5787"),
    link2 = color("#708295"),
    txt = color("#10273f"),
    txt2 = color("#58697b"),
    border5 = color("#ff9c00"),
    border6 = color("#f5541e"),
    inverttxt1 = color("#fffcee"),
    inverttxt2 = color("#bbb"),
)

/**
 * 官方「紫」——淡紫。
 * 对应 themes.ts `OFFICIAL_PALETTES.purple`。
 */
private val PurplePalette = NgaPalette(
    bg0 = color("#f9f3f4"),
    bg1 = color("#f7eff1"),
    bg2 = color("#f4e9ec"),
    bg3 = color("#f1e2e6"),
    bg4 = color("#efdde2"),
    gbg0 = color("#292223"),
    gbg1 = color("#453b3d"),
    gbg2 = color("#615759"),
    gbg3 = color("#e2d4d6"),
    border0 = color("#4a2731"),
    border0_h = color("#a27884"),
    border1 = color("#915c60"),
    border2 = color("#cfafae"),
    border3 = color("#dec8c7"),
    link = color("#4c333b"),
    link_h = color("#75515c"),
    link2 = color("#52474a"),
    txt = color("#75515c"),
    txt2 = color("#7b6d71"),
    border5 = color("#ff9c00"),
    border6 = color("#f5541e"),
    inverttxt1 = color("#f9f3f4"),
    inverttxt2 = color("#bbb"),
)

/**
 * 官方「黑」——暗黑（唯一深色方案，与前三套浅底相反，`inverttxt*` 反转）。
 * 对应 themes.ts `OFFICIAL_PALETTES.dark`。
 */
private val DarkPalette = NgaPalette(
    bg0 = color("#1a1a1a"),
    bg1 = color("#1d1d1d"),
    bg2 = color("#212121"),
    bg3 = color("#252422"),
    bg4 = color("#292826"),
    gbg0 = color("#bfbfbf"),
    gbg1 = color("#adadad"),
    gbg2 = color("#9a9a9a"),
    gbg3 = color("#404040"),
    border0 = color("#ba9d95"),
    border0_h = color("#91766f"),
    border1 = color("#80776f"),
    border2 = color("#504b46"),
    border3 = color("#45423f"),
    link = color("#acb2bd"),
    link_h = color("#959ba6"),
    link2 = color("#838386"),
    txt = color("#bdbec3"),
    txt2 = color("#8f8f92"),
    border5 = color("#b28556"),
    border6 = color("#a56059"),
    inverttxt1 = color("#1f1d1c"),
    inverttxt2 = color("#525252"),
)

/**
 * 可选主题定义。`key` 与 web-vite `THEMES` 逐字同字面，MMKV 里存这个 key：
 * `teal` / `default` / `purple` / `dark`。
 *
 * 展示顺序固定为：绿色 / 经典黄 / 淡紫 / 暗黑（与 themes.ts `THEMES` 数组一致）。
 */
enum class NgaThemeOption(
    /** 主题 key（对应 `OFFICIAL_PALETTES` 的键，落盘用） */
    val key: String,
    /** 中文名（选择器主文案） */
    val label: String,
    /** 官方标签原文 */
    val official: String,
    /** 官方样式文件名（可追溯） */
    val cssFile: String,
    /** 官方色板 JS 文件名 */
    val colorFile: String,
    val palette: NgaPalette,
    /** 是否为系统动态配色（Android 12+ Material You；低版本回落官方色板）。 */
    val dynamic: Boolean = false,
) {
    TEAL("teal", "绿色", "青", "css_default1.css", "js_color1.js", TealPalette),
    CLASSIC("default", "经典黄", "默认", "css_default.css", "js_color.js", ClassicPalette),
    PURPLE("purple", "淡紫", "紫", "css_default2.css", "js_color2.js", PurplePalette),
    DARK("dark", "暗黑", "黑", "css_default3.css", "js_color3.js", DarkPalette),
    /** 动态配色：Android 12+ 取系统取色板；低版本回落 [TEAL]。 */
    DYNAMIC("dynamic", "动态配色", "系统", "material_dynamic", "system", TealPalette, dynamic = true),
    ;

    companion object {
        /** 默认主题：官方「青」= 绿色款。 */
        val DEFAULT: NgaThemeOption = TEAL

        /** 反序列化入口：未知 / 空 / 空白一律回落 [DEFAULT]（teal）。 */
        fun of(key: String?): NgaThemeOption =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
