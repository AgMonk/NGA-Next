/*
 * HTML 实体反转义（纯 Kotlin，无 Android / JSoup 依赖）。
 *
 * 与 `NGA-WEB-VITE/src/utils/html.ts` 的实体口径对齐：覆盖命名实体、十进制数字实体
 * `&#NNN;`、十六进制实体 `&#xNN;`、`&nbsp;`。解码结果是纯函数，可脱离 UI 单测。
 */
package com.nga.bbscode

/**
 * 把文本里的 HTML 实体还原成字符。
 *
 * 覆盖：
 * - 命名实体：`&lt;` `&gt;` `&quot;` `&apos;` `&nbsp;` 及常见标点 / 符号；
 * - 十进制数字实体 `&#NNN;`；
 * - 十六进制实体 `&#xNN;`（大小写均可）；
 * - 服务端二次转义残留：`&amp;#10;`、`&amp;amp;#10;` 这类 amp + 数字实体嵌套会逐轮解到不动点。
 *
 * **不做命名实体的二次反转义**：`&amp;lt;` 只还原一层，结果保留 `&lt;`，不会继续变成 `<`。
 * 不认识的实体原样保留；越界 / 非法码位（0、> 0x10FFFF、代理区）同样原样保留，不抛异常。
 */
fun decodeHtmlEntities(text: String): String {
    if (text.indexOf('&') < 0) return text

    // 第一轮：命名实体只按原始文本解一层。`&amp;` 不在这一轮解——否则会把 amp 暴露出来的
    // `&lt;` 二次还原成 `<`，违反「只还原一层」口径。
    var current = NAMED_ENTITY_RE.replace(text) { m ->
        NAMED_ENTITIES[m.groupValues[1].lowercase()]?.let { cp -> codepointChars(cp) } ?: m.value
    }

    // amp + 数字实体：服务端二次转义（`&amp;#10;`、`&amp;amp;#10;`）需要逐轮解到不动点，
    // 上限 4 轮兜住异常输入；循环里只碰 amp 与数字实体，不再解命名实体。
    repeat(DECODE_ROUNDS) {
        val before = current
        current = current.replace("&amp;", "&")
        current = NUMERIC_ENTITY_RE.replace(current) { m ->
            val cp = m.groupValues[1].ifEmpty { null }
                ?.let { it.toIntOrNull(16) }
                ?: m.groupValues[2].toIntOrNull()
            cp?.let { validCodepoint(it)?.let { c -> codepointChars(c) } } ?: m.value
        }
        if (current == before) return current
    }
    return current
}

/** 码位合法性校验：保留合法 Unicode 码位，非法实体原样保留。 */
private fun validCodepoint(cp: Int): Int? = when {
    cp <= 0 || cp > 0x10FFFF -> null
    cp in 0xD800..0xDFFF -> null
    else -> cp
}

/** 码位 → 字符（BMP 单字符，超出 BMP 出代理对）。 */
private fun codepointChars(cp: Int): String = String(Character.toChars(cp))

private const val DECODE_ROUNDS = 4

private val NAMED_ENTITY_RE = Regex("""&([a-zA-Z][a-zA-Z0-9]{1,31});""")

private val NUMERIC_ENTITY_RE = Regex("""&#(?:[xX]([0-9a-fA-F]+)|(\d+));""")

/**
 * 常见命名实体表（对齐 web-vite `NAMED_ENTITIES`）。`&amp;` 不在表里：它由上面的循环单独处理。
 * 值为 Unicode 码位，便于统一走代理对分支。
 */
private val NAMED_ENTITIES: Map<String, Int> = mapOf(
    "lt" to '<'.code,
    "gt" to '>'.code,
    "quot" to '"'.code,
    "apos" to '\''.code,
    "nbsp" to 0x00A0,
    "copy" to 0x00A9,
    "reg" to 0x00AE,
    "trade" to 0x2122,
    "deg" to 0x00B0,
    "times" to 0x00D7,
    "divide" to 0x00F7,
    "middot" to 0x00B7,
    "laquo" to 0x00AB,
    "raquo" to 0x00BB,
    "bull" to 0x2022,
    "hellip" to 0x2026,
    "mdash" to 0x2014,
    "ndash" to 0x2013,
    "lsquo" to 0x2018,
    "rsquo" to 0x2019,
    "ldquo" to 0x201C,
    "rdquo" to 0x201D,
    "rarr" to 0x2192,
    "larr" to 0x2190,
    "uarr" to 0x2191,
    "darr" to 0x2193,
    "dagger" to 0x2020,
    "sect" to 0x00A7,
    "para" to 0x00B6,
    "micro" to 0x00B5,
    "acute" to 0x00B4,
    "cedil" to 0x00B8,
    "uml" to 0x00A8,
    "circ" to 0x02C6,
    "tilde" to 0x02DC,
    // 全角/半角空格与零宽字符：老帖版头常用 `&emsp;&emsp;` 做缩进占位，必须解成实际空格
    "ensp" to 0x2002,
    "emsp" to 0x2003,
    "thinsp" to 0x2009,
    "zwnj" to 0x200C,
    "zwj" to 0x200D,
    "lrm" to 0x200E,
    "rlm" to 0x200F,
    "shy" to 0x00AD,
    "brvbar" to 0x00A6,
    "plusmn" to 0x00B1,
    "sup2" to 0x00B2,
    "sup3" to 0x00B3,
    "frac12" to 0x00BD,
    "iexcl" to 0x00A1,
    "cent" to 0x00A2,
    "pound" to 0x00A3,
    "yen" to 0x00A5,
    "euro" to 0x20AC,
)
