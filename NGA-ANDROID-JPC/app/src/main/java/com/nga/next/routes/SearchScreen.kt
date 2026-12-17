package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.viewmodel.PeopleMode
import com.nga.next.viewmodel.SearchContent
import com.nga.next.viewmodel.SearchScope
import com.nga.next.viewmodel.SearchUiState
import com.nga.next.viewmodel.SearchViewModel
import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.TopicSummary

/**
 * 搜索页（11.1–11.6）：搜贴 / 搜版面 / 搜人 三标签。
 *
 * - 搜贴：关键词 + 命中内容三档（标题/标题+正文/回复）+ 范围三档（全站/版面 fid/合集 stid，互斥）；
 *   回复档每行带命中回复 pid 与 BBCode 摘要；
 * - 搜版面：`ForumApi.search` 结果点击跳转；合集条目走 stid，普通版面走 fid，name 用于顶栏 titleHint；
 * - 搜人：UID / 用户名**显式选择**（不做形态判断，web-vite 同口径；用户名允许纯数字）。
 *   UID 纯数字直接用不反查；用户名走 ucp get 反查（需登录态）。
 *
 * 无结果（HTTP 410 + 2048）是合法终态：显示官方文案，不是错误。
 * 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    // 三元组：fid（普通版面标识）、stid（合集才非空，普通版面传 null）、name（顶栏 titleHint 显示名）
    onOpenForum: (Long, Long?, String) -> Unit = { _, _, _ -> },
    onOpenUser: (Long) -> Unit = {},
    /** 初始标签：0=搜贴 1=搜版面 2=搜人（「找人」入口直达搜人）。 */
    initialTab: Int = 0,
    /** 入口请求序号：每次重新进入递增，用来重置 [tab]（同路由 key 下 rememberSaveable 会恢复旧值）。 */
    requestId: Long = 0L,
) {
    // key 带当前账号：登录态/切号后重新进入就是新 VM（旧 VM 的搜索结果属于上一个身份）
    val activeUid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    val vm: SearchViewModel = viewModel(key = "search-${activeUid ?: 0}") {
        SearchViewModel(DefaultSearchRepository(SearchApi(container.ngaClient)))
    }
    val state by vm.uiState.collectAsStateWithLifecycle()

    var tab by rememberSaveable(requestId) { mutableStateOf(initialTab.coerceIn(0, 2)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("搜索") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("搜贴", "搜版面", "搜人").forEachIndexed { index, label ->
                    FilterChip(
                        selected = tab == index,
                        onClick = { tab = index },
                        label = { Text(label) },
                    )
                }
            }

            when (tab) {
                0 -> TopicSearchTab(state, vm, onOpenTopic)
                1 -> ForumSearchTab(state, vm, onOpenForum)
                else -> PeopleTab(state, vm, onOpenUser)
            }
        }
    }
}

private fun vm(searchReset: Boolean) = Unit // 占位：切标签时清结果态由 VM 内 Idle 处理

// ==================== 搜贴 ====================

@Composable
private fun TopicSearchTab(state: SearchUiState, vm: SearchViewModel, onOpenTopic: (Long) -> Unit) {
    var keyword by rememberSaveable { mutableStateOf("") }
    var fidText by rememberSaveable { mutableStateOf("") }
    var stidText by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf(SearchScope.ALL) }
    var content by rememberSaveable { mutableStateOf(SearchContent.TITLE) }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            label = { Text("关键词") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            SearchContent.entries.forEach { c ->
                FilterChip(selected = content == c, onClick = { content = c }, label = { Text(c.label) })
            }
        }
        // 11.2：范围三档互斥（全站 / 单版面 fid / 合集 stid），不再靠"留空"猜语义
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchScope.entries.forEach { s ->
                FilterChip(selected = scope == s, onClick = { scope = s }, label = { Text(s.label) })
            }
        }
        when (scope) {
            SearchScope.FORUM -> OutlinedTextField(
                value = fidText,
                onValueChange = { fidText = it },
                label = { Text("版面 fid") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            SearchScope.COLLECTION -> OutlinedTextField(
                value = stidText,
                onValueChange = { stidText = it },
                label = { Text("合集 stid") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            SearchScope.ALL -> Unit
        }
        Button(
            onClick = {
                vm.searchTopics(
                    keyword = keyword,
                    content = content,
                    fid = if (scope == SearchScope.FORUM) fidText.toLongOrNull() else null,
                    stid = if (scope == SearchScope.COLLECTION) stidText.toLongOrNull() else null,
                )
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) { Text("搜索") }

        SearchStateBlock(state, onOpenTopic = onOpenTopic) { s ->
            if (s is SearchUiState.Topics) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(s.items, key = { "${it.tid}-${it.hitPid ?: 0}" }) { topic ->
                        TopicHitRow(topic, content = s.content, onClick = { onOpenTopic(topic.tid) })
                        HorizontalDivider()
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = { vm.prevPage() }, enabled = s.hasPrev) { Text("上一页") }
                            Text("第 ${s.page} 页", modifier = Modifier.padding(horizontal = 12.dp))
                            OutlinedButton(onClick = { vm.nextPage() }, enabled = s.hasNext) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicHitRow(topic: TopicSummary, content: SearchContent, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = topic.displaySubject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = topic.displayAuthor.ifBlank { "未知" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "回复 ${topic.replies}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 回复搜索：命中回复摘要（BBCode 原文，去标签展示前 2 行）
        if (content == SearchContent.REPLY && topic.hitPid != null) {
            Text(
                text = "命中回复 #${topic.hitPid}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = topic.hitContent
                    ?.replace(Regex("\\[[^\\]]+]"), "")
                    ?.replace(Regex("<br\\s*/?>"), " ")
                    ?.take(120) ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ==================== 搜版面 ====================

// 三元组：fid（普通版面标识）、stid（合集才非空，普通版面传 null）、name（顶栏 titleHint 显示名）
@Composable
private fun ForumSearchTab(state: SearchUiState, vm: SearchViewModel, onOpenForum: (Long, Long?, String) -> Unit) {
    var keyword by rememberSaveable { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            label = { Text("版面名关键词") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { vm.searchForums(keyword) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) { Text("搜索") }

        SearchStateBlock(state, onOpenTopic = {}) { s ->
            if (s is SearchUiState.Forums) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(s.items, key = { "${it.fid}-${it.stid}" }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // 合集条目传 stid（非空），普通版面传 null；fid 始终带出，name 用于顶栏 titleHint
                                    onOpenForum(item.fid, item.stid.takeIf { it != 0L }, item.name)
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                text = item.name.ifBlank { "(未命名)" },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = buildString {
                                    if (item.stid != 0L) append("合集 · ")
                                    append("fid=${item.fid}")
                                    if (item.relevance > 0) append(" · 相关度 ${"%.2f".format(item.relevance)}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }
                    // 旧 APP 式显式翻页（11.5）：page 契约未复测，以返回 0 行判到底
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = { vm.prevForumsPage() }, enabled = s.hasPrev) { Text("上一页") }
                            Text("第 ${s.page} 页", modifier = Modifier.padding(horizontal = 12.dp))
                            OutlinedButton(onClick = { vm.nextForumsPage() }, enabled = s.hasNext) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }
}

// ==================== 搜人 ====================

@Composable
private fun PeopleTab(state: SearchUiState, vm: SearchViewModel, onOpenUser: (Long) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(PeopleMode.UID) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = mode == PeopleMode.UID, onClick = { mode = PeopleMode.UID }, label = { Text("按 UID") })
            FilterChip(selected = mode == PeopleMode.USERNAME, onClick = { mode = PeopleMode.USERNAME }, label = { Text("按用户名") })
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text(if (mode == PeopleMode.UID) "UID（纯数字）" else "用户名") },
            singleLine = true,
            keyboardOptions = if (mode == PeopleMode.UID) {
                KeyboardOptions(keyboardType = KeyboardType.Number)
            } else {
                KeyboardOptions.Default
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { vm.findPeople(mode, input) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) { Text("查找") }

        SearchStateBlock(state, onOpenTopic = {}) { s ->
            if (s is SearchUiState.Person) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenUser(s.uid) }
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "UID ${s.uid}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "点击进入用户中心",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

// ==================== 通用状态块 ====================

@Composable
private fun SearchStateBlock(
    state: SearchUiState,
    onOpenTopic: (Long) -> Unit,
    content: @Composable (SearchUiState) -> Unit,
) {
    when (state) {
        SearchUiState.Loading -> Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { CircularProgressIndicator() }

        is SearchUiState.NoResult -> Text(
            text = state.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )

        is SearchUiState.Error -> Text(
            text = if (state.needLogin) "${state.message}（请先登录后搜索）" else state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )

        SearchUiState.Idle -> Text(
            text = "输入关键词开始搜索",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )

        else -> content(state)
    }
}
