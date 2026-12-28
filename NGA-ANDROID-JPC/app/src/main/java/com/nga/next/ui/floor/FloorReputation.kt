package com.nga.next.ui.floor

/**
 * 楼层作者栏「本版声望」文案（7.1）。
 *
 * 口径对齐 nga-kot `ReplyListAdapter.kt:179` 的 `level = reputationLevel ?: "声望"` 与
 * `item_reply.xml` 的「等级 / 数值」两段：
 *
 * - 版面配置了自定义等级（`__F.custom_level`，按 `value >= rank` 命中最高一档）→「等级名 数值」，
 *   例如「圈内人 1500」；
 * - 没配置等级 →「声望：数值」（**中文冒号**）；
 * - **不展示版面声望种类名**：`__REPUTATIONS[kind]["0"]` 是「用户XXX(uid)的声望」这种带人名的串，
 *   直接拼出来会露出别人的名字（用户明确不要这一项）；
 * - 拿不到该用户在本版的声望（`value == null`，例如游客视角整表为空）→ 不显示。
 *
 * @param value 该用户在本版面的声望值（`reputationOf`，可能是 0 或负数）
 * @param levelName 版面自定义等级名（`levelNameOf`，没有配置时为 null）
 */
internal fun floorReputationText(value: Int?, levelName: String?): String? = when {
    value == null -> null
    !levelName.isNullOrBlank() -> "$levelName $value"
    else -> "声望：$value"
}

/**
 * 这条声望文案是否是「本版自定义等级」形态（`等级名 数值`）。
 *
 * 楼层头排版要用它决定换行：自定义等级名长短不一（「圈内人」「四海八荒·观海者」…），
 * 和「威望 / 发帖 / 属地」挤一行时会把后面的字段顶到看不见；这类文案独占一行。
 * 而 `声望：数值` 是固定短词，留在信息行里更省空间。
 */
internal fun floorReputationIsCustom(levelName: String?): Boolean = !levelName.isNullOrBlank()