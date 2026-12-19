package com.nga.next.data

/**
 * 主题标题里的 `[***]` 话题标签统一剥离（画像分析导出与所有链接型 BBCode 输出 / 复制共用）。
 *
 * 官方话题标签（`[有剧透]` / `[攻略]` 这类中括号段）可能出现在标题任意位置；这类 `[***]`
 * 若原样放进会渲染成链接的 BBCode 标签内部（`[tid=…]` / `[pid=…]` / `[url=…]` / `[uid=…]`），
 * 会被 BBCode 解析器当成标签，导致链接文案渲染异常。
 *
 * 不限制位置：标题中所有 1~24 字的 `[...]` 段一律剔除，残留的连续空白合并为一个空格。
 * 剥完为空时本函数返回空串，由调用方退化兜底（主题标题退化为「主题」）。
 */
object SubjectTags {

    private val TAG_ANYWHERE = Regex("""\[[^\[\]]{1,24}\]""")
    private val MULTI_SPACE = Regex("""[ \t\u3000]{2,}""")

    fun strip(text: String): String {
        val raw = text.trim()
        if (raw.isEmpty()) return ""
        return raw.replace(TAG_ANYWHERE, "").replace(MULTI_SPACE, " ").trim()
    }
}