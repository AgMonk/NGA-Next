package com.nga.next.ui.floor

import com.nga.webapi.model.parseReputationEntries

/** 声望明细弹窗的一行（纯展示数据）。 */
data class ReputationDetailRow(
    val kind: Int,
    val label: String,
    val valueText: String,
)

/** 解析逗号串并映射种类名称：缓存缺失显示「声望种类 #ID」，`***` 显示「未公开」。 */
internal fun reputationDetailRows(raw: String?, names: Map<Int, String>): List<ReputationDetailRow> =
    parseReputationEntries(raw.orEmpty()).map { entry ->
        ReputationDetailRow(
            kind = entry.kind,
            label = reputationKindLabel(entry.kind, names[entry.kind]),
            valueText = if (entry.value == "***") "未公开" else entry.value,
        )
    }

/** 行标签：已缓存名称显示 `名称（ID）`，缺失回退 `声望种类 #ID`。 */
internal fun reputationKindLabel(kind: Int, name: String?): String {
    val trimmed = name?.trim().orEmpty()
    return if (trimmed.isNotEmpty()) "$trimmed（$kind）" else "声望种类 #$kind"
}

/** 弹窗标题：`用户名 的声望`。 */
internal fun reputationDialogTitle(username: String): String = "$username 的声望"
