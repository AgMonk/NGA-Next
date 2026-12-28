package com.nga.next.data.remote

/**
 * 合并数据脚本 `combine`（`ResourceApi.md` §6；`scripts.json:13`；`data/combine.js`）。
 *
 * 脚本由一串 `var __X = 'literal';` 字符串常量、`__UFICON`/`__USICON`/`__UFIMGS`/`__USIMGS`
 * 资产表与 `__UFIMG` 函数组成。本模型只解析**字符串常量**；资产表扁平结构与函数体不做语义解析
 * （字段全集待确认，避免过度实现）。
 *
 * @param uiConBase `__UICON_BASE`：图标基础路径（官方样例 `/proxy/cache_attach/ficon`）
 * @param ufImgBase `__UFIMG_BASE`：头衔图基础路径（官方样例 `/proxy/cache_attach/ftitle`）
 * @param rawConstants 脚本里解析到的全部 `var __X = '...'` 字符串常量（键保留 `__` 前缀）
 */
data class CombineData(
    val uiConBase: String = "",
    val ufImgBase: String = "",
    val rawConstants: Map<String, String> = emptyMap(),
) {
    companion object {
        /** 静态资源主机：脚本内 `/proxy/...` 相对路径归一直连到该域（`scripts.json:13`）。 */
        const val ASSET_HOST = "https://img4.nga.cn"

        /**
         * 解析 combine 脚本文本。
         *
         * 容错口径：坏脚本 / 缺常量不抛异常；空串 / 空白 / null 返回 null。
         * 只认字符串字面量（单 / 双引号）；数字、标识符引用、数组、函数体一律跳过。
         */
        fun parse(script: String?): CombineData? {
            if (script.isNullOrBlank()) return null
            val constants = constantRegex.findAll(script).associate { match ->
                match.groupValues[1] to match.groupValues[3]
            }
            return CombineData(
                uiConBase = constants["__UICON_BASE"].orEmpty(),
                ufImgBase = constants["__UFIMG_BASE"].orEmpty(),
                rawConstants = constants,
            )
        }

        private val constantRegex = Regex(
            """var\s+(__[A-Za-z0-9_]+)\s*=\s*(['"])(.*?)\2""",
            RegexOption.DOT_MATCHES_ALL,
        )
    }
}

/**
 * 把脚本内的基础路径归一为绝对 URL：
 *  - `https://...` / `http://...` 原样保留（不升级协议，避免改变官方 CDN 行为）；
 *  - 协议相对 `//host/...` 补 `https:`；
 *  - 根相对 `/proxy/...` 拼 [CombineData.ASSET_HOST]；
 *  - 裸路径（无分隔符）按资源根下相对路径拼接；空白返回空串。
 */
fun resolveBaseUrl(base: String): String {
    val trimmed = base.trim()
    if (trimmed.isEmpty()) return ""
    return when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("/") -> CombineData.ASSET_HOST + trimmed
        else -> CombineData.ASSET_HOST + "/" + trimmed
    }
}
