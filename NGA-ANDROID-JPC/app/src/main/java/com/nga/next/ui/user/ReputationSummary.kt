package com.nga.next.ui.user

/**
 * 用户中心「声望」分区与「金钱」行的展示判定 / 文案纯函数（B′ 声望改版、C′ 金钱行省略）。
 *
 * 从 [ProfileHeaderCard] 抽出便于单测：
 * - 声望行文案：`名称：数值`，有非空描述时追加 `（描述）`（中文全角括号）；
 * - 声望标题：`声望（N）`，N <= 0 时不渲染；
 * - 金钱行：金币 / 银币 / 铜币三者都为 0 时整行省略，任一非 0（含负数）照常展示。
 */

/**
 * 声望分区标题文案。
 *
 * @param count 声望条数；count <= 0 返回 null（标题与整段都不渲染），否则 `声望（$count）`。
 */
internal fun reputationHeader(count: Int): String? =
    if (count > 0) "声望（$count）" else null

/**
 * 单条声望行文案：`名称：数值`（中文冒号）；[description] 非空白时追加 `（描述）`（中文全角括号）。
 *
 * @param name 声望种类名（`UserReputation.name`）
 * @param value 声望数值（`UserReputation.value`，可能为负数，如 `-310`）
 * @param description 声望备注（`UserReputation.description`）；null 或空白串都视为没有描述
 */
internal fun reputationLine(name: String, value: Long, description: String?): String {
    val base = "$name：$value"
    val remark = description?.takeIf { it.isNotBlank() }
    return if (remark != null) "$base（$remark）" else base
}

/**
 * 金钱行是否渲染：金币、银币、铜币三者都为 0 时隐藏整行；任一非 0（含负数）照常展示。
 */
internal fun shouldShowMoney(gold: Long, silver: Long, copper: Long): Boolean =
    gold != 0L || silver != 0L || copper != 0L
