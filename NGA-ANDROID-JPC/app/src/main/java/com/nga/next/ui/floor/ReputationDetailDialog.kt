package com.nga.next.ui.floor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.mmkv.ForumReputationRef
import com.nga.webapi.model.parseReputationEntries
import com.nga.webapi.model.uidDerivedReputationName
import com.nga.webapi.model.uidDerivedReputationUid

/** 明细表体最大高度：超出后内部滚动，避免弹窗被撑高。 */
private val REPUTATION_ROWS_MAX_HEIGHT = 300.dp

/**
 * 用户全部声望明细弹窗。
 *
 * 入参 [reputation] 是 `__U[uid].reputation` 原始逗号串，[names] 是本地缓存的种类 id → 名称；
 * 负 kind 的 uid 派生个人声望名不入库：打开弹窗时通过 [resolveUsername] 按 uid 查用户名，
 * 拼成 `用户{username}({uid})的声望（kind）`。行为与 web-vite `ReputationDetailDialog.vue` 一致：
 * 标题「用户名 的声望」、每行「种类名（ID）/ 声望种类 #ID」+ 数值（`***` 显示「未公开」）、无有效条目显示空态。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReputationDetailDialog(
    username: String,
    reputation: String,
    names: Map<Int, String>,
    onDismiss: () -> Unit,
    resolveUsername: suspend (Long) -> String? = { null },
    forumsByKind: (Int) -> List<ForumReputationRef> = { emptyList() },
    onOpenForum: (Long) -> Unit = {},
) {
    var derivedNames by remember(reputation) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(reputation, names) {
        val pending = parseReputationEntries(reputation)
            .map { it.kind }
            .distinct()
            .filter { names[it].isNullOrBlank() && uidDerivedReputationUid(it) != null }
        if (pending.isEmpty()) return@LaunchedEffect
        val resolved = mutableMapOf<Int, String>()
        val usernameByUid = mutableMapOf<Long, String?>()
        pending.forEach { kind ->
            val uid = uidDerivedReputationUid(kind) ?: return@forEach
            if (!usernameByUid.containsKey(uid)) {
                val fetched = runCatching { resolveUsername(uid) }.getOrNull()
                usernameByUid[uid] = normalizeResolvedUsername(uid, fetched)
            }
            val name = uidDerivedReputationName(kind, usernameByUid[uid].orEmpty())
            if (name != null) resolved[kind] = name
        }
        derivedNames = resolved
    }
    val rows = remember(reputation, names, derivedNames, forumsByKind) {
        reputationDetailRows(reputation, names, derivedNames, forumsByKind)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(reputationDialogTitle(username)) },
        text = {
            if (rows.isEmpty()) {
                Text(
                    text = "暂无声望数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = REPUTATION_ROWS_MAX_HEIGHT)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    rows.forEachIndexed { index, row ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = row.label,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = row.valueText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (row.forums.isNotEmpty()) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 18.dp, end = 2.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "相关版面：",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    row.forums.forEach { forum ->
                                        Text(
                                            text = forum.name,
                                            modifier = Modifier
                                                .clickable {
                                                    onDismiss()
                                                    onOpenForum(forum.fid)
                                                }
                                                .padding(vertical = 2.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            if (index < rows.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 过滤空白与 `UID` 占位名（查不到用户时的兜底文案）。 */
private fun normalizeResolvedUsername(uid: Long, raw: String?): String? {
    val name = raw?.trim().orEmpty()
    if (name.isEmpty()) return null
    if (name.equals("UID:$uid", ignoreCase = true) || name.equals("UID$uid", ignoreCase = true)) return null
    if (name.startsWith("UID:")) return null
    return name
}
