package com.nga.next.viewmodel

/**
 * 需求 2：`[pid]` 链式速览独立页面的纯逻辑（不碰 Compose / 网络，可直接 JVM 单测）。
 */

/**
 * 页面顶栏标题：`<主题标题> 内的讨论`；主题标题为空白时回退 `主题 <tid>`。
 *
 * 与正文页占位标题口径一致（`routes/TopicTitleLogic.kt`）：空白串也算缺失，不把标题印成空白。
 */
internal fun peekScreenTitle(topicTitle: String, tid: Long): String =
    topicTitle.ifBlank { "主题 $tid" } + " 内的讨论"
