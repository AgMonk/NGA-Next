package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultFavoriteRepository
import com.nga.next.viewmodel.UserFavorUiState
import com.nga.next.viewmodel.UserFavorViewModel
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 用户收藏夹（8.10，只读）：别人的公开夹列表 ↔ 夹内主题分页。
 *
 * 语义与自己的收藏夹（[FavoriteScreen]）刻意区分：这里**没有**长按菜单、取消收藏、改夹入口，
 * 因为服务端的 `topic_favor_v2` 写操作只对自己的夹生效。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserFavorScreen(
    container: AppContainer,
    uid: Long,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
) {
    val vm: UserFavorViewModel = viewModel(
        key = "user-favor-$uid",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                UserFavorViewModel(DefaultFavoriteRepository(container.favoriteApi)) as T
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(uid) { vm.load(uid) }

    // 夹内先回夹列表，再交给上一级
    val inFolder = state is UserFavorUiState.Topics
    BackHandler(enabled = inFolder) { vm.backToFolders() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (inFolder) "TA 的收藏夹" else "TA 的收藏夹") },
                navigationIcon = {
                    TextButton(onClick = { if (inFolder) vm.backToFolders() else onBack() }) {
                        Text("返回")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        if (inFolder) {
                            (state as? UserFavorUiState.Topics)?.let { vm.openFolder(it.folder, it.page) }
                        } else {
                            vm.load(uid, force = true)
                        }
                    }) { Text("刷新") }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            UserFavorUiState.Loading -> Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            is UserFavorUiState.Error -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                if (s.needLogin) {
                    Text(
                        "登录后可查看公开收藏夹",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            is UserFavorUiState.Folders -> LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                if (s.loading) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
                    }
                }
                s.error?.let { err ->
                    item {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                if (!s.loading && s.items.isEmpty() && s.error == null) {
                    item {
                        Text(
                            "该用户没有公开收藏夹",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(s.items, key = { it.id }) { folder ->
                    FolderRow(folder) { vm.openFolder(folder) }
                    HorizontalDivider()
                }
            }

            is UserFavorUiState.Topics -> LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                item {
                    Text(
                        text = s.folder.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                if (s.loading) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
                    }
                }
                s.error?.let { err ->
                    item {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                if (!s.loading && s.items.isEmpty() && s.error == null) {
                    item {
                        Text("这个夹是空的", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(24.dp))
                    }
                }
                items(s.items, key = { "${it.tid}-${it.hitPid ?: 0}" }) { topic ->
                    TopicRow(topic) { onOpenTopic(topic.tid) }
                    HorizontalDivider()
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("第 ${s.page} 页", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            enabled = s.hasPrev,
                            onClick = {
                                vm.openFolder(s.folder, s.page - 1)
                                scope.launch { listState.scrollToItem(0) }
                            },
                        ) { Text("上一页") }
                        OutlinedButton(
                            enabled = s.hasNext,
                            onClick = {
                                vm.openFolder(s.folder, s.page + 1)
                                scope.launch { listState.scrollToItem(0) }
                            },
                        ) { Text("下一页") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(folder: FavoriteFolder, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = folder.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append("${folder.length} 条收藏")
                if (folder.isPublic) append(" · 公开")
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private val FAVOR_DATE = DateTimeFormatter.ofPattern("MM-dd")

@Composable
private fun TopicRow(topic: TopicSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = topic.displaySubject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append(topic.displayAuthor.ifBlank { "未知" })
                if (topic.postdate > 0) {
                    append("  ")
                    append(
                        Instant.ofEpochSecond(topic.postdate)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .format(FAVOR_DATE),
                    )
                }
                if (topic.replies > 0) {
                    append("  ")
                    append("${topic.replies} 回复")
                }
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}