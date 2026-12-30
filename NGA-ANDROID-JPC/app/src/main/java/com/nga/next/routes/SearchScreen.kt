package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.data.SearchHistoryKind
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.forum.TopicHitReplyBlock
import com.nga.next.ui.forum.TopicRow
import com.nga.next.viewmodel.PeopleMode
import com.nga.next.viewmodel.SearchContent
import com.nga.next.viewmodel.SearchScopeKind
import com.nga.next.viewmodel.SearchScopeOption
import com.nga.next.viewmodel.SearchUiState
import com.nga.next.viewmodel.SearchViewModel
import com.nga.next.viewmodel.TopicSearchForm
import com.nga.next.viewmodel.TopicSearchScope
import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.ForumSearchItem
import com.nga.webapi.model.SubForum
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.launch

/**
 * 搜索页（11.1–11.6）：搜贴 / 搜版面 / 搜人 三标签。
 *
 * - 搜贴：关键词 + 命中内容三档（标题/标题+正文/回复）+ 范围选择对齐 web-vite：
 *   **范围必选**，多选版面 fid（最多 5 个）与单选合集 stid 互斥；候选来自当前版面/合集 +
 *   子版面/子合集（主题列表页带入）或收藏版面/合集（全局入口），并支持「添加版面」搜索添加；
 * - 搜版面：`ForumApi.search` 结果点击跳转；合集条目走 stid，普通版面走 fid；
 * - 搜人：UID / 用户名显式选择（不做形态判断，web-vite 同口径；用户名允许纯数字）。
 * - 三条标签各自展示历史搜索关键词（同一张 `search_history` 表按 type 隔离），点击回填并复用。
 *
 * 无结果（HTTP 410 + 2048）是合法终态：显示官方文案，不是错误。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /** 搜贴「回复」档命中回复块「跳转到该回复」：带命中回复 pid 打开主题（不传退回打开主题首页）。 */
    onOpenTopicAtPid: (Long, Long) -> Unit = { tid, _ -> onOpenTopic(tid) },
    // 三元组：fid（普通版面标识）、stid（合集才非空，普通版面传 null）、name（顶栏 titleHint 显示名）
    onOpenForum: (Long, Long?, String) -> Unit = { _, _, _ -> },
    onOpenUser: (Long) -> Unit = {},
    /** 初始标签：0=搜贴 1=搜版面 2=搜人（「找人」入口直达搜人）。 */
    initialTab: Int = 0,
    /** 入口请求序号：每次重新进入递增，用来重置标签与范围（同路由 key 下 rememberSaveable 会恢复旧值）。 */
    requestId: Long = 0L,
    /** 主题列表页带入的当前版面 / 合集范围（普通版面 fid 非 0；合集 stid 非空）。 */
    initialScopeFid: Long = 0L,
    initialScopeStid: Long? = null,
    initialScopeName: String? = null,
    /** 主题列表页已经拿到的子版面 / 子合集，直接作为范围候选。 */
    initialSubForums: List<SubForum> = emptyList(),
) {
    // key 带当前账号与请求序号：登录态/切号后、或每次新入口进入都是新 VM（旧结果不属于本次入口）
    val activeUid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    val vm: SearchViewModel = viewModel(key = "search-${activeUid ?: 0}-$requestId") {
        SearchViewModel(
            repo = DefaultSearchRepository(SearchApi(container.ngaClient)),
            history = container.searchHistoryRepository,
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val topicForm by vm.topicForm.collectAsStateWithLifecycle()
    // 搜贴回复档的命中回复块复用 `ui/forum/TopicHitReplyBlock`（与「TA 的回复」/楼层收藏同一实现）
    val bbCodeContext = remember(onOpenTopic, onOpenUser) {
        BbCodeContext(onOpenTopic = onOpenTopic, onOpenUser = onOpenUser)
    }

    val pickerRepo = remember(container) { DefaultSearchRepository(SearchApi(container.ngaClient)) }
    val historyRepo = container.searchHistoryRepository
    val uiScope = rememberCoroutineScope()
    val topicHistory by historyRepo.observe(SearchHistoryKind.TOPIC).collectAsStateWithLifecycle(initialValue = emptyList())
    val forumHistory by historyRepo.observe(SearchHistoryKind.FORUM).collectAsStateWithLifecycle(initialValue = emptyList())
    val userHistory by historyRepo.observe(SearchHistoryKind.USER).collectAsStateWithLifecycle(initialValue = emptyList())

    var tab by rememberSaveable(requestId) { mutableStateOf(initialTab.coerceIn(0, 2)) }
    // 搜索条件区显隐：执行搜索请求时自动收起，顶栏过滤按钮可随时展开/收起全部条件。
    var filtersVisible by rememberSaveable(requestId) { mutableStateOf(true) }
    // 搜版面 / 搜人的输入与选项提升到页面层，供顶栏搜索按钮与输入框回车共用同一触发逻辑。
    var forumKeyword by rememberSaveable(requestId) { mutableStateOf("") }
    var peopleInput by rememberSaveable(requestId) { mutableStateOf("") }
    var peopleMode by rememberSaveable(requestId) { mutableStateOf(PeopleMode.UID) }
    val focusManager = LocalFocusManager.current

    val seedOptions = remember(requestId, initialScopeFid, initialScopeStid, initialScopeName, initialSubForums) {
        buildScopeOptions(
            fid = initialScopeFid,
            stid = initialScopeStid,
            name = initialScopeName,
            subForums = initialSubForums,
        )
    }
    val initialScope = remember(requestId, initialScopeFid, initialScopeStid) {
        when {
            initialScopeStid != null -> TopicSearchScope.collection(initialScopeStid)
            initialScopeFid != 0L -> TopicSearchScope.forum(initialScopeFid)
            else -> TopicSearchScope()
        }
    }

    // 搜贴表单（关键词 / 命中档 / 范围 / 候选）由 VM 持有（[com.nga.next.viewmodel.TopicSearchForm]）：
    // 点进搜索结果再返回时 requestId 不变、还是同一个 VM，用户选的搜索参数不丢；
    // 新入口 requestId 递增 → 新 VM → seedTopicForm 按入口默认值重新播种。
    LaunchedEffect(requestId, activeUid) {
        vm.seedTopicForm(initialScope, seedOptions)
    }
    // 全局入口（首页/通用菜单进入，没有带入当前版面）时，把当前账号收藏的版面/合集列为备选范围
    LaunchedEffect(requestId, activeUid) {
        if (seedOptions.isNotEmpty()) return@LaunchedEffect
        val favOptions = loadFavorScopeOptions(container)
        if (favOptions.isNotEmpty()) vm.addTopicScopeOptions(favOptions)
    }

    // 搜人命中后直接进入用户中心，不展示结果卡片；先消费 Person 状态避免返回时重复跳转。
    LaunchedEffect(state) {
        val person = state as? SearchUiState.Person ?: return@LaunchedEffect
        vm.consumePersonResult()
        onOpenUser(person.uid)
    }

    fun hideConditionsAndKeyboard() {
        filtersVisible = false
        focusManager.clearFocus()
    }

    fun executeTopicSearch(keywordOverride: String? = null) {
        val kw = keywordOverride ?: topicForm.keyword
        val scope = topicForm.scope
        if (kw.isBlank() || !scope.isValid) return
        hideConditionsAndKeyboard()
        vm.searchTopics(
            keyword = kw,
            content = topicForm.content,
            fids = scope.fids,
            stid = scope.stid,
        )
    }

    fun executeForumSearch(keywordOverride: String? = null) {
        val kw = keywordOverride ?: forumKeyword
        if (kw.isBlank()) return
        hideConditionsAndKeyboard()
        vm.searchForums(kw)
    }

    fun executePeopleSearch(inputOverride: String? = null, modeOverride: PeopleMode? = null) {
        val text = inputOverride ?: peopleInput
        if (text.isBlank()) return
        hideConditionsAndKeyboard()
        vm.findPeople(modeOverride ?: peopleMode, text)
    }

    val searchEnabled = when (tab) {
        0 -> topicForm.keyword.isNotBlank() && topicForm.scope.isValid
        1 -> forumKeyword.isNotBlank()
        else -> peopleInput.isNotBlank()
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "搜索",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { filtersVisible = !filtersVisible }) {
                        Icon(
                            NgaIcons.FilterList,
                            contentDescription = if (filtersVisible) "隐藏搜索条件" else "显示搜索条件",
                        )
                    }
                    IconButton(
                        onClick = {
                            when (tab) {
                                0 -> executeTopicSearch()
                                1 -> executeForumSearch()
                                else -> executePeopleSearch()
                            }
                        },
                        enabled = searchEnabled,
                    ) {
                        Icon(NgaIcons.Search, contentDescription = "搜索")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("搜贴", "搜版面", "搜人").forEachIndexed { index, label ->
                    FilterChip(
                        selected = tab == index,
                        onClick = {
                            tab = index
                            filtersVisible = true
                        },
                        label = { Text(label) },
                    )
                }
            }

            when (tab) {
                0 -> TopicSearchTab(
                    state = state,
                    vm = vm,
                    form = topicForm,
                    filtersVisible = filtersVisible,
                    onSubmit = { keywordOverride -> executeTopicSearch(keywordOverride) },
                    onPickerSearch = { kw -> pickerRepo.forums(kw) },
                    history = topicHistory,
                    onDeleteHistory = { uiScope.launch { historyRepo.delete(SearchHistoryKind.TOPIC, it) } },
                    onClearHistory = { uiScope.launch { historyRepo.clear(SearchHistoryKind.TOPIC) } },
                    onOpenTopic = onOpenTopic,
                    onOpenTopicAtPid = onOpenTopicAtPid,
                    onOpenForum = onOpenForum,
                    bbCodeContext = bbCodeContext,
                )

                1 -> ForumSearchTab(
                    state = state,
                    vm = vm,
                    keyword = forumKeyword,
                    onKeywordChange = { forumKeyword = it },
                    filtersVisible = filtersVisible,
                    onSubmit = { keywordOverride -> executeForumSearch(keywordOverride) },
                    history = forumHistory,
                    onDeleteHistory = { uiScope.launch { historyRepo.delete(SearchHistoryKind.FORUM, it) } },
                    onClearHistory = { uiScope.launch { historyRepo.clear(SearchHistoryKind.FORUM) } },
                    onOpenForum = onOpenForum,
                )

                else -> PeopleTab(
                    state = state,
                    input = peopleInput,
                    onInputChange = { peopleInput = it },
                    mode = peopleMode,
                    onModeChange = { peopleMode = it },
                    filtersVisible = filtersVisible,
                    onSubmit = { inputOverride, modeOverride ->
                        executePeopleSearch(inputOverride, modeOverride)
                    },
                    history = userHistory,
                    onDeleteHistory = { uiScope.launch { historyRepo.delete(SearchHistoryKind.USER, it) } },
                    onClearHistory = { uiScope.launch { historyRepo.clear(SearchHistoryKind.USER) } },
                )
            }
        }
    }
}

/** 主题列表页带入的当前版面/合集 + 子版面/子合集 → 范围候选（去重）。 */
private fun buildScopeOptions(
    fid: Long,
    stid: Long?,
    name: String?,
    subForums: List<SubForum>,
): List<SearchScopeOption> {
    val out = mutableListOf<SearchScopeOption>()
    if (stid != null) {
        out += SearchScopeOption(stid, name?.takeIf { it.isNotBlank() } ?: "合集 $stid", SearchScopeKind.SET)
    } else if (fid != 0L) {
        out += SearchScopeOption(fid, name?.takeIf { it.isNotBlank() } ?: "版面 $fid", SearchScopeKind.FORUM)
    }
    for (sub in subForums) {
        val kind = if (sub.isCollection) SearchScopeKind.SET else SearchScopeKind.FORUM
        if (out.none { it.id == sub.id && it.kind == kind }) {
            out += SearchScopeOption(sub.id, sub.name, kind)
        }
    }
    return out
}

/** 当前账号收藏的版面/合集 → 候选范围（未登录或失败返回空，不打断搜索页）。 */
private suspend fun loadFavorScopeOptions(container: AppContainer): List<SearchScopeOption> {
    if (container.accountRepository.cachedUid == null) return emptyList()
    val groups = runCatching { container.forumApi.favorList() }.getOrNull() ?: return emptyList()
    val out = mutableListOf<SearchScopeOption>()
    for (group in groups) {
        for (f in group.forums) {
            val isSet = f.stid > 0L || f.isCollection
            val id = if (isSet) f.stid else f.fid
            if (id == 0L) continue
            val kind = if (isSet) SearchScopeKind.SET else SearchScopeKind.FORUM
            if (out.any { it.id == id && it.kind == kind }) continue
            val label = f.name.takeIf { it.isNotBlank() } ?: "${if (isSet) "合集" else "版面"} $id"
            out += SearchScopeOption(id, label, kind)
        }
    }
    return out
}

// ==================== 搜贴 ====================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopicSearchTab(
    state: SearchUiState,
    vm: SearchViewModel,
    form: TopicSearchForm,
    filtersVisible: Boolean,
    onSubmit: (String?) -> Unit,
    onPickerSearch: suspend (String) -> List<ForumSearchItem>,
    history: List<String>,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenTopic: (Long) -> Unit,
    onOpenTopicAtPid: (Long, Long) -> Unit,
    onOpenForum: (Long, Long?, String) -> Unit,
    bbCodeContext: BbCodeContext,
) {
    // 表单状态全部在 VM 的 topicForm 里（不是 remember）：点进搜索结果再返回时参数不丢。
    val keyword = form.keyword
    val content = form.content
    val scope = form.scope
    val options = form.options
    var scopeHint by remember { mutableStateOf<String?>(null) }
    var pickerVisible by remember { mutableStateOf(false) }

    // 搜贴结果行复用主题列表的 TopicRow（点击目标同主题列表：入口行/镜像行走 topicEntryTargetOf）
    val openRow: (TopicSummary) -> Unit = { topic ->
        when (val target = topicEntryTargetOf(topic)) {
            is TopicEntryTarget.Collection -> onOpenForum(target.fid, target.stid, target.name.orEmpty())
            is TopicEntryTarget.Forum -> onOpenForum(target.fid, null, target.name.orEmpty())
            is TopicEntryTarget.Topic -> onOpenTopic(target.tid)
        }
    }

    fun pickOption(opt: SearchScopeOption) {
        vm.addTopicScopeOptions(listOf(opt))
        scopeHint = null
        when (opt.kind) {
            SearchScopeKind.SET -> {
                vm.setTopicScope(if (scope.stid == opt.id) TopicSearchScope() else TopicSearchScope(stid = opt.id))
            }

            SearchScopeKind.FORUM -> {
                if (scope.stid != null) return
                if (scope.fids.contains(opt.id)) {
                    vm.setTopicScope(scope.copy(fids = scope.fids - opt.id))
                } else if (scope.fids.size >= TopicSearchScope.MAX_FIDS) {
                    scopeHint = "最多选择 ${TopicSearchScope.MAX_FIDS} 个版面"
                } else {
                    vm.setTopicScope(scope.copy(fids = scope.fids + opt.id))
                }
            }
        }
    }

    // 整页共用一个 LazyColumn：搜索控件和结果列表都在同一滚动容器里，
    // 避免旧实现的 verticalScroll + 内层 LazyColumn 嵌套导致
    // "Vertically scrollable component was measured with an infinity maximum height constraints" 崩。
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (filtersVisible) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { vm.setTopicKeyword(it) },
                    label = { Text("关键词") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit(null) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                SearchHistorySection(
                    history = history,
                    onPick = { word ->
                        vm.setTopicKeyword(word)
                        onSubmit(word)
                    },
                    onDelete = onDeleteHistory,
                    onClear = onClearHistory,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    SearchContent.entries.forEach { c ->
                        FilterChip(
                            selected = content == c,
                            onClick = { vm.setTopicContent(c) },
                            label = { Text(c.label) },
                        )
                    }
                }

                Text(
                    text = "搜索范围",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
                if (options.isEmpty()) {
                    Text(
                        text = "尚未选择范围，可用下方「添加版面」搜索并添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                } else {
                    Column {
                        options.forEach { opt ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val checked = when (opt.kind) {
                                    SearchScopeKind.SET -> scope.stid == opt.id
                                    SearchScopeKind.FORUM -> scope.fids.contains(opt.id)
                                }
                                val enabled = !(opt.kind == SearchScopeKind.FORUM && scope.stid != null)
                                Checkbox(
                                    checked = checked,
                                    enabled = enabled,
                                    onCheckedChange = { c ->
                                        when (opt.kind) {
                                            SearchScopeKind.SET -> {
                                                vm.setTopicScope(
                                                    if (c) TopicSearchScope(stid = opt.id) else TopicSearchScope(),
                                                )
                                            }

                                            SearchScopeKind.FORUM -> {
                                                if (scope.stid != null) return@Checkbox
                                                if (c) {
                                                    if (scope.fids.size >= TopicSearchScope.MAX_FIDS) {
                                                        scopeHint = "最多选择 ${TopicSearchScope.MAX_FIDS} 个版面"
                                                    } else if (!scope.fids.contains(opt.id)) {
                                                        vm.setTopicScope(scope.copy(fids = scope.fids + opt.id))
                                                        scopeHint = null
                                                    }
                                                } else {
                                                    vm.setTopicScope(scope.copy(fids = scope.fids - opt.id))
                                                    scopeHint = null
                                                }
                                            }
                                        }
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = opt.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = if (opt.kind == SearchScopeKind.SET) {
                                            "合集 · stid ${opt.id}"
                                        } else {
                                            "版面 · fid ${opt.id}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    OutlinedButton(
                        onClick = { pickerVisible = true },
                        enabled = scope.stid == null && scope.fids.size < TopicSearchScope.MAX_FIDS,
                    ) { Text("添加版面") }
                    Text(
                        text = if (scope.stid != null) {
                            "已选合集 1 个（独占）"
                        } else {
                            "已选 ${scope.fids.size} 个版面（最多 ${TopicSearchScope.MAX_FIDS}）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val hint = scopeHint
                if (hint != null) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (!scope.isValid) {
                    Text(
                        text = "请至少选择一个搜索版面或合集",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                }
            }
        }

        val currentState = state
        if (currentState is SearchUiState.Topics) {
            itemsIndexed(currentState.items, key = { _, it -> "${it.tid}-${it.hitPid ?: 0}" }) { index, topic ->
                // 命中回复块（__P）仅回复档展示；与「TA 的回复」/楼层收藏共用 TopicHitReplyBlock
                val footer: (@Composable () -> Unit)? =
                    if (currentState.content == SearchContent.REPLY && topic.hitPid != null) {
                        {
                            TopicHitReplyBlock(
                                topic = topic,
                                onOpenReply = { pid -> onOpenTopicAtPid(topic.tid, pid) },
                                bbCodeContext = bbCodeContext,
                            )
                        }
                    } else {
                        null
                    }
                TopicRow(
                    topic = topic,
                    zebra = index % 2 == 1,
                    onClick = { openRow(topic) },
                    footer = footer,
                )
                HorizontalDivider()
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { vm.prevPage() }, enabled = currentState.hasPrev) { Text("上一页") }
                    Text("第 ${currentState.page} 页", modifier = Modifier.padding(horizontal = 12.dp))
                    OutlinedButton(onClick = { vm.nextPage() }, enabled = currentState.hasNext) { Text("下一页") }
                }
            }
        } else {
            item {
                SearchStateBlock(currentState, onOpenTopic = onOpenTopic) {}
            }
        }
    }

    if (pickerVisible) {
        AddScopeDialog(
            onDismiss = { pickerVisible = false },
            onSearch = onPickerSearch,
            isPicked = { item ->
                val kind = if (item.isCollection) SearchScopeKind.SET else SearchScopeKind.FORUM
                val id = if (item.isCollection) item.stid else item.fid
                options.any { it.id == id && it.kind == kind } &&
                    (if (kind == SearchScopeKind.SET) scope.stid == id else scope.fids.contains(id))
            },
            onPick = { item ->
                val opt = if (item.isCollection) {
                    SearchScopeOption(item.stid, item.name.ifBlank { "合集 ${item.stid}" }, SearchScopeKind.SET)
                } else {
                    SearchScopeOption(item.fid, item.name.ifBlank { "版面 ${item.fid}" }, SearchScopeKind.FORUM)
                }
                if (opt.id != 0L) pickOption(opt)
            },
        )
    }
}

/** 「添加版面」弹窗：复用搜版面接口，点击结果加入/取消范围（不执行主搜索）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddScopeDialog(
    onDismiss: () -> Unit,
    onSearch: suspend (String) -> List<ForumSearchItem>,
    isPicked: (ForumSearchItem) -> Boolean,
    onPick: (ForumSearchItem) -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ForumSearchItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun runSearch() {
        val kw = keyword.trim()
        if (kw.isEmpty() || loading) return
        loading = true
        searched = true
        error = null
        scope.launch {
            runCatching { onSearch(kw) }
                .onSuccess { results = it }
                .onFailure { error = it.message ?: "版面搜索失败" }
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加搜索版面/合集") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("输入版面名关键词") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { runSearch() }, enabled = keyword.isNotBlank() && !loading) {
                        Text("搜索")
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                when {
                    loading -> CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                    searched && results.isEmpty() -> Text(
                        text = "无匹配版面",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    else -> LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(results, key = { "${it.stid}-${it.fid}-${it.name}" }) { f ->
                            val picked = isPicked(f)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(f) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = f.name.ifBlank { "(未命名)" },
                                    modifier = Modifier.weight(1f),
                                    color = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (f.isCollection) "合集 · stid ${f.stid}" else "fid ${f.fid}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

// ==================== 搜版面 ====================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForumSearchTab(
    state: SearchUiState,
    vm: SearchViewModel,
    keyword: String,
    onKeywordChange: (String) -> Unit,
    filtersVisible: Boolean,
    onSubmit: (String?) -> Unit,
    history: List<String>,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenForum: (Long, Long?, String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (filtersVisible) {
            OutlinedTextField(
                value = keyword,
                onValueChange = onKeywordChange,
                label = { Text("版面名关键词") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(null) }),
                modifier = Modifier.fillMaxWidth(),
            )
            SearchHistorySection(
                history = history,
                onPick = { word ->
                    onKeywordChange(word)
                    onSubmit(word)
                },
                onDelete = onDeleteHistory,
                onClear = onClearHistory,
            )
        }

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeopleTab(
    state: SearchUiState,
    input: String,
    onInputChange: (String) -> Unit,
    mode: PeopleMode,
    onModeChange: (PeopleMode) -> Unit,
    filtersVisible: Boolean,
    onSubmit: (String?, PeopleMode?) -> Unit,
    history: List<String>,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (filtersVisible) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                FilterChip(selected = mode == PeopleMode.UID, onClick = { onModeChange(PeopleMode.UID) }, label = { Text("按 UID") })
                FilterChip(selected = mode == PeopleMode.USERNAME, onClick = { onModeChange(PeopleMode.USERNAME) }, label = { Text("按用户名") })
            }
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                label = { Text(if (mode == PeopleMode.UID) "UID（纯数字）" else "用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (mode == PeopleMode.UID) KeyboardType.Number else KeyboardType.Text,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(null, null) }),
                modifier = Modifier.fillMaxWidth(),
            )
            SearchHistorySection(
                history = history,
                onPick = { word ->
                    // 复用历史时：UID 档点到非纯数字关键词则切到用户名档，避免明显不匹配的报错
                    val nextMode = if (mode == PeopleMode.UID && word.toLongOrNull() == null) {
                        PeopleMode.USERNAME
                    } else {
                        mode
                    }
                    onModeChange(nextMode)
                    onInputChange(word)
                    onSubmit(word, nextMode)
                },
                onDelete = onDeleteHistory,
                onClear = onClearHistory,
            )
        }

        // 搜人命中后由 SearchScreen 直接跳用户中心，这里不再展示结果卡片。
        SearchStateBlock(state, onOpenTopic = {}) { _ -> }
    }
}

// ==================== 搜索历史 ====================

@Composable
private fun SearchHistorySection(
    history: List<String>,
    onPick: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) return
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "历史搜索",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear) { Text("清空") }
        }
        // 历史关键词：点击回填并复用；右侧 × 删除单条
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(history, key = { it }) { word ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SuggestionChip(
                        onClick = { onPick(word) },
                        label = { Text(word) },
                    )
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .clickable { onDelete(word) },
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