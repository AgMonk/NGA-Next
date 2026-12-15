/*
 * `[lessernuke]` 处罚遮罩的分级语义（官方 `bbscode.js:1389-1415` 的 `lesserNuke`）。
 *
 * 官方写法是 `[lessernuke1]` / `[lessernuke2]` / `[lessernuke3]`（也可不写数字）：
 *   - 无数字 / 1 → crimson「用户因此帖中的发言被处罚」（`isNukePost` 默认按 1 处理）
 *   - 2         → sienna「用户在主题中被处罚」
 *   - 3         → crimson「被锁定账号发布的内容无法查看」
 * 内容一律先隐藏，正文那句「点击查看」才展开（`name='lessernukeblk'` 的那批 div 一起显示）。
 *
 * 解析层把数字放在 `params["value"]`（`[lessernuke2]`）或 `params["value"]` 去 `=` 后
 * （`[lessernuke=2]`），这里统一收口，两个渲染引擎共用同一份判定。
 */

package com.nga.bbscode

/** 处罚块级别与文案（两引擎共用的唯一事实源）。 */
data class NukeLevel(
    /** 官方 1/2/3；非法或缺省时归 1。 */
    val level: Int,
    /** 提示文案（官方原话）。 */
    val text: String,
    /** 是否用 crimson（官方锁定/发言处罚）；false = sienna（主题内处罚）。 */
    val crimson: Boolean,
) {
    companion object {
        private val FALLBACK = NukeLevel(1, "用户因此帖中的发言被处罚", crimson = true)

        fun of(rawValue: String?): NukeLevel {
            val level = rawValue?.trim()?.removePrefix("=")?.toIntOrNull() ?: 1
            return when (level) {
                2 -> NukeLevel(2, "用户在主题中被处罚", crimson = false)
                3 -> NukeLevel(3, "被锁定账号发布的内容无法查看", crimson = true)
                else -> FALLBACK
            }
        }

        fun of(tag: TagNode): NukeLevel = of(tag.params["value"] ?: tag.rawParams)
    }
}
