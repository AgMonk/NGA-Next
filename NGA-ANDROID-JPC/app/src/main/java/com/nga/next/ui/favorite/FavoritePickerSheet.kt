package com.nga.next.ui.favorite

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.data.FavoriteRepository
import com.nga.next.viewmodel.userMessage
import com.nga.webapi.model.FavoriteFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 收藏选夹（10.3 / 10.9）：把主题或单条楼层收进指定收藏夹，或随收藏新建夹。
 *
 * 只做「选夹 → add」这一件事，加载/提交/提示都在 [FavoritePickerState] 里，
 * 这样主题页（顶栏收藏、楼层菜单收藏）与列表页（行内 ★）共用同一套逻辑，
 * 不用在界面里各写一遍 try/catch。
 *
 * 契约要点（`FavorApi.md` #3）：
 * - `folder` 必须是真实夹 ID；`-1` 是「随收藏新建夹」，服务端自动命名「未命名的收藏夹#NNN」；
 * - `pid = 0` 收藏主楼，非 0 收藏该楼层（去重键是 `(tid, pid)`，同 tid 收主楼后再收楼层会是两行）；
 * - 重复收藏同一 (tid, pid) 服务端回「已经收藏了这个帖子, 操作成功」，按成功处理。
 */
class FavoritePickerState internal constructor(
    private val repository: FavoriteRepository,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
    /** 收藏成功回调（tid, 服务端文案）：列表页拿它做本地乐观标记。 */
    private val onAdded: ((Long, String) -> Unit)? = null,
) {
    var visible by mutableStateOf(false)
        private set
    var title by mutableStateOf("收藏到")
        private set
    var folders by mutableStateOf<List<FavoriteFolder>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private var tid: Long = 0
    private var pid: Long = 0

    /** 打开选夹；`pid = 0` 收藏主楼，非 0 收藏该楼层。 */
    fun open(tid: Long, pid: Long = 0, title: String = "收藏到") {
        this.tid = tid
        this.pid = pid
        this.title = title
        visible = true
        loadFolders()
    }

    fun dismiss() {
        visible = false
    }

    fun loadFolders() {
        folders = null
        error = null
        scope.launch {
            runCatching { repository.folders(1) }
                .onSuccess { folders = it.folders }
                .onFailure { error = it.userMessage("收藏夹加载失败") }
        }
    }

    fun pick(folder: FavoriteFolder) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { repository.add(folder.id, tid, pid) }
                .onSuccess { msg ->
                    visible = false
                    onMessage(msg)
                    onAdded?.invoke(tid, msg)
                }
                .onFailure { error = it.userMessage("收藏失败") }
            busy = false
        }
    }

    /** 「新建收藏夹」= `folder=-1`，服务端自动命名并落进新夹。 */
    fun createNew() {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { repository.add(-1, tid, pid) }
                .onSuccess {
                    visible = false
                    onMessage("已新建收藏夹并收藏")
                    onAdded?.invoke(tid, "已新建收藏夹并收藏")
                }
                .onFailure { error = it.userMessage("新建收藏夹失败") }
            busy = false
        }
    }
}

@Composable
fun rememberFavoritePicker(
    repository: FavoriteRepository,
    onMessage: (String) -> Unit,
    onAdded: ((Long, String) -> Unit)? = null,
): FavoritePickerState {
    val scope = rememberCoroutineScope()
    return remember(repository) { FavoritePickerState(repository, scope, onMessage, onAdded) }
}

/** 选夹对话框：夹列表 + 「新建收藏夹」。未登录时 `repository.folders` 会 403，走 [FavoritePickerState.error] 提示。 */
@Composable
fun FavoritePickerDialog(state: FavoritePickerState) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = { state.dismiss() },
        title = { Text(state.title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                when {
                    state.busy -> Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator()
                    }

                    state.error != null -> Column {
                        Text(
                            text = state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { state.loadFolders() }) { Text("重试") }
                    }

                    state.folders == null -> Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    state.folders.orEmpty().isEmpty() -> Text(
                        text = "还没有收藏夹，直接新建一个吧",
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    else -> LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(state.folders.orEmpty(), key = { it.id }) { folder ->
                            FolderRow(folder = folder, onClick = { state.pick(folder) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { state.createNew() }, enabled = !state.busy) {
                Text("新建收藏夹")
            }
        },
        dismissButton = {
            TextButton(onClick = { state.dismiss() }) { Text("取消") }
        },
    )
}

@Composable
private fun FolderRow(folder: FavoriteFolder, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = folder.name.ifBlank { "未命名的收藏夹" },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${folder.length} 条",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (folder.isDefault) {
                Text(
                    text = "默认",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        HorizontalDivider()
    }
}