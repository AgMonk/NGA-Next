package com.nga.next.ui.floor

import com.nga.next.mmkv.ForumReputationRef
import com.nga.webapi.model.parseReputationEntries

/** 声望明细弹窗的一行（纯展示数据）；[forums] 为该种类关联的版面入口。 */
data class ReputationDetailRow(
    val kind: Int,
    val label: String,
    val valueText: String,
    val forums: List<ForumReputationRef> = emptyList(),
)

/**
 * 解析逗号串并映射种类名称：
 * - 本地缓存/基线有名称显示「名称（ID）」；
 * - 负 kind 的 uid 派生个人声望名由 [derivedNames] 提供（`用户xxx(uid)的声望`），拼成「用户xxx(uid)的声望（ID）」；
 * - 其余缺失显示「声望种类 #ID」；`***` 显示「未公开」。
 */
internal fun reputationDetailRows(
    raw: String?,
    names: Map<Int, String>,
    derivedNames: Map<Int, String> = emptyMap(),
    forumsByKind: (Int) -> List<ForumReputationRef> = { emptyList() },
): List<ReputationDetailRow> =
    parseReputationEntries(raw.orEmpty()).map { entry ->
        ReputationDetailRow(
            kind = entry.kind,
            label = reputationKindLabel(entry.kind, names[entry.kind], derivedNames[entry.kind]),
            valueText = if (entry.value == "***") "未公开" else entry.value,
            forums = forumsByKind(entry.kind),
        )
    }

/** 行标签：已缓存名称显示 `名称（ID）`，uid 派生名显示 `派生名（ID）`，缺失回退 `声望种类 #ID`。 */
internal fun reputationKindLabel(kind: Int, name: String?, derivedName: String? = null): String {
    val trimmed = name?.trim().orEmpty()
    if (trimmed.isNotEmpty()) return "$trimmed（$kind）"
    val derived = derivedName?.trim().orEmpty()
    if (derived.isNotEmpty()) return "$derived（$kind）"
    return "声望种类 #$kind"
}

/** 弹窗标题：`用户名 的声望`。 */
internal fun reputationDialogTitle(username: String): String = "$username 的声望"
