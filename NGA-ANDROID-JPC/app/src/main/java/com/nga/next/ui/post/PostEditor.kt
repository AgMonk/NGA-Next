package com.nga.next.ui.post

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.unit.dp
import com.nga.bbscode.BbsNode
import com.nga.next.app.NgaApp
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.data.EMOJI_GROUP_FREQUENT
import com.nga.next.data.EMOJI_GROUP_RECENT
import com.nga.next.data.EMOJI_KIND_IMG
import com.nga.next.data.EMOJI_KIND_SMILE
import com.nga.next.data.EmojiHistoryEntry
import com.nga.next.data.EmojiHistoryRepository
import com.nga.next.data.remote.ThirdPartyEmoteItem
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.Smiles
// 15.7 第三方表情包（远端索引 + 分类 JSON，失败静默回退官方表情）
import com.nga.next.data.remote.RemoteAssets
// 只读消费设置页表情包隐藏开关（MMKV）；本面板不回写。
import com.nga.next.mmkv.SettingsStore
import com.nga.next.mmkv.hiddenEmojiGroupKeysOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 发帖 / 回复 / 编辑共用编辑器（纯 UI 组件 + 纯函数；**不发起请求、不持有 ViewModel**）。
 *
 * 对齐旧 App `activity/PostActivity.kt` 的编辑器骨架：标题输入、正文多行输入、正文下方一排
 * **icon + 文字**工具按钮（表情 / 代码 / 附件 / 话题标签），这排按钮本身就是面板的 tab
 * （旧 App 单个 `TabLayout` 挂 `ViewPager2`，不再另起第二条 tab 栏），点开下方 `HorizontalPager`
 * 面板，右端箭头收起；收起后面板不占布局，稿纸内容不被遮挡。
 *
 * 三处复用：
 * - **PostScreen（新主题）**：`showTitle = true`，`categoryPanelSlot` 传底部分类面板；
 * - **ReplyScreen（回复 / 引用）**：`showTitle = false`，`content` 带引用前缀；
 * - **EditScreen（编辑）**：`showTitle = true`，无分类面板。
 *
 * 受控口径：[title] / [content] 是外部受控值——外部值变化时经 [LaunchedEffect] 回填内部草稿，
 * 保证 prepare 晚到、草稿回填能盖进输入框；内部每次改动经 [onTitleChange] / [onContentChange]
 * 上传宿主，组件自身不持久化草稿。
 *
 * 预览：[preview] 为 true 时正文区直接复用 [BbCodeContent] 渲染，不另写渲染器。
 *
 * 最终函数签名见 [PostEditor]。
 */


@Composable
fun PostEditor(
    /** 标题外部值（受控）；[showTitle] 为 false 时忽略。 */
    title: String,
    /** 标题改动回调（上传宿主）。 */
    onTitleChange: (String) -> Unit,
    /** 正文外部值（受控；外部变化会回填覆盖内部草稿）。 */
    content: String,
    /** 正文改动回调（上传宿主，只传纯文本，光标由组件内部维护）。 */
    onContentChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 是否显示标题输入框：回复页传 false。 */
    showTitle: Boolean = true,
    /** 标题输入框占位/标签文案。 */
    titleLabel: String = "标题",
    /** 正文输入框标签文案。 */
    contentLabel: String = "正文（支持 BBCode）",
    /**
     * 待插入正文的 BBCode 片段（宿主从附件区挂进来）。非 null 时由组件内部在当前光标处插入，
     * 再回调 [onContentChange]；null 不动作。
     */
    pendingInsert: String? = null,
    /** 待插入片段消费完回调（宿主据此把 [pendingInsert] 置回 null，避免重复插入）。 */
    onPendingInsertConsumed: () -> Unit = {},
    /** 预览态附加内容槽位（宿主在 BBCode 渲染结果之外补充；null 不渲染）。 */
    previewSlot: @Composable (() -> Unit)? = null,
    /** 底部面板「附件」页内容（旧 App 附件选择面板等价物；null 显示占位提示）。 */
    attachmentPanelSlot: @Composable (() -> Unit)? = null,
    /** 底部面板「分类」页内容（旧 App `PostTopicKeyFragment` 等价物；null 显示占位提示）。 */
    categoryPanelSlot: @Composable (() -> Unit)? = null,
    /** 计费提示（红字，单行；如「匿名 50 银币」）。 */
    chargeHint: String? = null,
    /** 警告文案列表（红字，逐条展示）。 */
    warnings: List<String> = emptyList(),
    /** 预览态：true 时正文区用 [BbCodeContent] 渲染正文。 */
    preview: Boolean = false,
    /** 预览态切换回调。 */
    onPreviewChange: (Boolean) -> Unit = {},
    /** 底部面板展开态（受控；收起不占布局，稿纸不被遮挡）。 */
    panelVisible: Boolean = false,
    /** 面板展开态切换回调。 */
    onPanelVisibleChange: (Boolean) -> Unit = {},
    /** 输入框是否可用（提交中 / prepare 中传 false）。 */
    enabled: Boolean = true,
    /** 进入页面时是否自动聚焦正文框、把光标放到末尾并拉起输入法（回复页开启）。 */
    requestBodyFocus: Boolean = false,
    /** 底部工具栏第一级 tab 是否显示文字标题（回复页只留图标）。 */
    showToolTabLabels: Boolean = true,
    /** 底部工具面板是否允许左右滑动切换页（回复页禁止滑动，只能点 tab 切换）。 */
    toolPagerSwipeEnabled: Boolean = true,
    /** 当前是否已应用草稿；true 时顶部展示「已应用草稿」与「撤销应用」入口。 */
    draftApplied: Boolean = false,
    /** 点击「撤销应用」：宿主恢复为请求结果并从数据库删除草稿。 */
    onUndoDraft: (() -> Unit)? = null,
) {
    // ---- 标题（受控：外部值变化回填）----
    var titleField by remember { mutableStateOf(title) }
    LaunchedEffect(title) {
        if (title != titleField) titleField = title
    }

    // ---- 正文（受控：外部值变化回填，光标落到末尾）----
    val contentField = rememberTextFieldState(initialText = content)
    val bodyScrollState = rememberScrollState()
    LaunchedEffect(content) {
        if (content != contentField.text.toString()) {
            contentField.setTextAndPlaceCursorAtEnd(content)
        }
    }
    // 用户输入 / 粘贴等对 TextFieldState 的改动统一回调给宿主。
    // 跳过 snapshotFlow 的初始值：外部预填正在通过 LaunchedEffect(content) 回填时，
    // 初始空值会把宿主刚填好的正文反向覆盖为空（编辑页表现为正文框空白）。
    LaunchedEffect(contentField) {
        snapshotFlow { contentField.text.toString() }
            .drop(1)
            .collect { onContentChange(it) }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val bodyFocusRequester = remember { FocusRequester() }
    var initialBodyFocusDone by remember { mutableStateOf(false) }
    // 回复页进入时：等 prepare 完成（enabled 变 true）后聚焦正文框；光标移到末尾、拉起输入法，
    // 并把正文框滚动到底部。只执行一次，之后用户手动移动光标/切换预览不被重置。
    LaunchedEffect(requestBodyFocus, enabled, preview) {
        if (requestBodyFocus && enabled && !preview && !initialBodyFocusDone) {
            initialBodyFocusDone = true
            contentField.edit { selection = TextRange(length) }
            runCatching { bodyFocusRequester.requestFocus() }.getOrNull()
            keyboard?.show()
            // 输入法弹出会改变可用高度，等几帧布局稳定后把正文滚到最底
            repeat(3) {
                withFrameNanos { }
                delay(100)
                bodyScrollState.animateScrollTo(bodyScrollState.maxValue)
            }
        }
    }

    fun contentValue(): TextFieldValue =
        TextFieldValue(contentField.text.toString(), contentField.selection)

    fun replaceContent(next: TextFieldValue) {
        contentField.edit {
            replace(0, length, next.text)
            selection = next.selection
        }
        onContentChange(next.text)
    }

    // 附件插入：必须在组件内部改 contentField 再回调，不能让宿主改 content 字符串——
    // 否则上面的 LaunchedEffect(content) 回填会把光标推到末尾，插入位置直接丢失。
    // 消费后宿主把 pendingInsert 置回 null，此时 content 与 contentField.text 一致，不会再触发回填重置光标。
    LaunchedEffect(pendingInsert) {
        pendingInsert?.let { snippet ->
            replaceContent(insertSnippetAtSelection(contentValue(), snippet))
            onPendingInsertConsumed()
        }
    }

    // ---- 底部面板 tab：表情 / 代码常驻；附件、分类按槽位有无挂出 ----
    // 顺序对齐旧 App `bottomToolFragments`：表情 → 代码 → 图片附件 → 分类。
    val items = postToolBarItems(
        attachmentAvailable = attachmentPanelSlot != null,
        categoryAvailable = categoryPanelSlot != null,
    )
    val pagerState = rememberPagerState(pageCount = { items.size })

    fun insertText(insert: String) {
        val cur = contentValue()
        val (newText, caret) = insertAtCursor(cur.text, cur.selection.end, insert)
        replaceContent(TextFieldValue(newText, TextRange(caret)))
    }

    fun applyPanelEntry(entry: BbCodePanelEntry) {
        val cur = contentValue()
        val edit = applyPanelEntry(
            text = cur.text,
            selectionStart = cur.selection.start,
            selectionEnd = cur.selection.end,
            entry = entry,
        )
        replaceContent(
            TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd)),
        )
    }

    // ---- 代码面板长按选择器（颜色 / 骰子）----
    var longPicker by remember { mutableStateOf<BbCodePanelEntry?>(null) }

    fun openLongPicker(entry: BbCodePanelEntry) {
        // 只有带长按动作的条目（颜色 / 骰子，对齐旧 App PostBbsCodeModel.longClick）才弹选择器
        if (entry.longAction == null) return
        longPicker = entry
    }

    fun applyColor(hex: String) {
        val cur = longPicker ?: return
        val placeholder = (cur.action as? BbCodePanelAction.Custom)?.placeholder ?: "文字"
        applyPanelEntry(
            BbCodePanelEntry(
                cur.label,
                BbCodePanelAction.Custom(colorColorTag(hex), "[/color]", placeholder),
                cur.longAction,
            ),
        )
        longPicker = null
    }

    fun applyDice(terms: List<DiceTerm>) {
        val snippet = diceSnippet(terms) ?: return
        applyPanelEntry(BbCodePanelEntry("骰子", BbCodePanelAction.Raw(snippet)))
        longPicker = null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            // 对齐旧 App activity_post.xml：标题 / 正文左右边距 8dp（此前 16dp 叠加宿主再 16dp，留白过大）
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (draftApplied && onUndoDraft != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已应用草稿",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUndoDraft) { Text("撤销应用") }
            }
        }
        if (showTitle) {
            OutlinedTextField(
                value = titleField,
                onValueChange = { titleField = it; onTitleChange(it) },
                label = { Text(titleLabel) },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---- 正文 / 预览区 ----
        // 面板展开时不能再用 weight：面板抢走剩余高度后 weight 子项会被压成 0（真机踩到正文框整体消失），
        // 改为固定高度 + 面板限高，保证「输入区 + 工具面板」同时可见。
        val bodyModifier = if (panelVisible) {
            Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 220.dp)
        } else {
            Modifier.fillMaxWidth().weight(1f).heightIn(min = 200.dp)
        }
        if (preview) {
            val md = markdownCompatEnabled()
            val bodyText = contentField.text.toString()
            val previewNodes: List<BbsNode> = remember(bodyText, md) {
                parseBbCode(bodyText, md).children
            }
            BbCodeContent(
                nodes = previewNodes,
                context = BbCodeContext.None,
                modifier = bodyModifier,
            )
            previewSlot?.invoke()
        } else {
            OutlinedTextField(
                state = contentField,
                modifier = bodyModifier.focusRequester(bodyFocusRequester),
                enabled = enabled,
                label = { Text(contentLabel) },
                scrollState = bodyScrollState,
            )
        }

        // ---- 计费 / 警告红字区 ----
        chargeHint?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        warnings.forEach { warning ->
            if (warning.isNotBlank()) {
                Text(
                    text = warning,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // ---- 计数 + 预览切换 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = postLengthHint(contentField.text.toString()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { onPreviewChange(!preview) }) {
                Text(if (preview) "编辑" else "预览")
            }
        }

        // ---- 工具条一排按钮：icon + 文字，自身即面板 tab（对齐旧 App 单个 TabLayout，不再另起一条 tab 栏）----
        val scope = rememberCoroutineScope()
        // 旧 App 展开 / 收起面板都会收起输入法（InputMethodUtils.hide），这里同源隐藏软键盘。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val active = panelVisible && pagerState.currentPage == index
                val tint = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            // 对齐旧 App：点按即展开并切到该页；重复点当前页不收起，收起只走右侧箭头。
                            keyboard?.hide()
                            onPanelVisibleChange(true)
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = toolIcon(item.id),
                        contentDescription = item.label,
                        tint = tint,
                    )
                    if (showToolTabLabels) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }
            IconButton(onClick = {
                keyboard?.hide()
                onPanelVisibleChange(false)
            }) {
                Icon(
                    imageVector = PostToolCollapse,
                    contentDescription = "收起工具面板",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ---- 底部面板（可收起；收起不占布局）----
        if (panelVisible && items.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = toolPagerSwipeEnabled,
                // 旧 App ViewPager2 固定 300dp；用 weight 吃满剩余空间（收起时面板不占布局），
                // 再限高 300dp，避免总高超过屏幕时页面内容溢出/覆盖。
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 300.dp),
            ) { page ->
                when (items[page].id) {
                    PostToolId.Emoji -> EmojiToolPage(onPick = ::insertText)
                    PostToolId.Code -> BbsCodePanel(
                        onPick = ::applyPanelEntry,
                        onLongPick = ::openLongPicker,
                    )
                    PostToolId.Attachment -> attachmentPanelSlot?.invoke()
                        ?: PanelPlaceholder("附件请在下方附件区上传后引用")
                    PostToolId.Category -> categoryPanelSlot?.invoke()
                        ?: PanelPlaceholder("本版面不支持选择分类")
                }
            }
        }

        // 代码面板长按选择器弹窗（颜色 / 骰子）
        when (longPicker?.longAction) {
            BbsCodeLongAction.ColorPicker -> ColorPickerDialog(
                onPick = ::applyColor,
                onDismiss = { longPicker = null },
            )
            BbsCodeLongAction.DicePicker -> DicePickerDialog(
                onConfirm = ::applyDice,
                onDismiss = { longPicker = null },
            )
            null -> Unit
        }
    }
}

/** 颜色选择弹窗：色块网格，点选把 hex 交回宿主开标签。 */
@Composable
private fun ColorPickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择颜色") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BBS_COLOR_CHOICES.forEach { choice ->
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(Color(android.graphics.Color.parseColor(choice.hex)))
                            .clickable { onPick(choice.hex) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = choice.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 单行骰子输入（保留原始文本，预览/插入时按 web-vite 规则取整夹值）。 */
private data class DiceRowInput(val count: String = "1", val sides: String = "100")

/** 多骰子弹窗：最多 10 个骰子，单个数量 1..10、面数 2..100000，以 `+` 连接（对齐 web-vite）。 */
@Composable
private fun DicePickerDialog(
    onConfirm: (List<DiceTerm>) -> Unit,
    onDismiss: () -> Unit,
) {
    var rows by remember { mutableStateOf(listOf(DiceRowInput())) }
    val terms = rows.map { diceTermOf(it.count, it.sides) }
    val preview = diceSnippet(terms) ?: "[dice]1d100[/dice]"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加骰子") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rows.forEachIndexed { index, row ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    MaterialTheme.shapes.small,
                                )
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "骰子 ${index + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        rows = rows.filterIndexed { i, _ -> i != index }
                                            .ifEmpty { listOf(DiceRowInput()) }
                                    },
                                    enabled = rows.size > 1,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) { Text("移除") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = row.count,
                                    onValueChange = { value ->
                                        val digits = value.filter { it.isDigit() }.take(2)
                                        rows = rows.mapIndexed { i, item ->
                                            if (i == index) item.copy(count = digits) else item
                                        }
                                    },
                                    label = { Text("点数") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = row.sides,
                                    onValueChange = { value ->
                                        val digits = value.filter { it.isDigit() }.take(6)
                                        rows = rows.mapIndexed { i, item ->
                                            if (i == index) item.copy(sides = digits) else item
                                        }
                                    },
                                    label = { Text("面数") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = {
                        if (rows.size < DICE_ROWS_MAX) rows = rows + DiceRowInput()
                    },
                    enabled = rows.size < DICE_ROWS_MAX,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) { Text("添加骰子（${rows.size}/$DICE_ROWS_MAX）") }
                Text(
                    text = "多个骰子以 + 连接，例如 1d100+2d50（合计仍是一次投掷结果）。单个骰子数量不超过 $DICE_COUNT_MAX、面数不超过 $DICE_SIDES_MAX。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("BBCode 预览", style = MaterialTheme.typography.labelSmall)
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            MaterialTheme.shapes.small,
                        )
                        .padding(8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(terms) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 附件 / 分类页缺宿主槽位时的占位提示。 */
@Composable
private fun PanelPlaceholder(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
    )
}

/** 表情工具页：分组 chips + 单组表情网格（官方 `[s:]` 表情 + 15.7 第三方表情包 + 使用历史）。 */
@Composable
private fun EmojiToolPage(onPick: (String) -> Unit) {
    val context = LocalContext.current
    val app: NgaApp? = remember(context) { context.applicationContext as? NgaApp }
    val repo: EmojiHistoryRepository? = remember(app) { app?.container?.emojiHistoryRepository }
    val scope = rememberCoroutineScope()

    // 只读读取设置页表情包开关（MMKV 逗号分隔 → 集合）；被关闭的分组在此过滤，本面板不回写。
    val hiddenKeys = remember { hiddenEmojiGroupKeysOf(SettingsStore.hiddenEmojiGroupKeys) }
    val groups = remember(hiddenKeys) {
        enabledSmileGroups(smileGroupsOf(Smiles.entries), hiddenKeys)
    }
    // 15.7：第三方表情包（远端索引 → 分类 JSON）。首次展开面板拉一次；
    // 开关关闭 / 拉取失败都返回空表，面板只剩官方分组，不弹错误、不白屏。
    var thirdParty by remember { mutableStateOf<List<ThirdPartyEmoteGroupView>>(emptyList()) }
    LaunchedEffect(Unit) {
        RemoteAssets.install(context)
        thirdParty = enabledThirdPartyGroups(
            thirdPartyEmoteGroupsOf(RemoteAssets.thirdPartyEmoteCategories()),
            hiddenKeys,
        )
    }

    // 使用历史：最常 / 最近两组（对齐旧 App `PostEmojiFragment`：无论是否用过都常驻最前两位）；
    // 每次记录后递增 historyTick 重新读取，面板内点完表情立刻能在「最近使用」看到。
    var frequent by remember { mutableStateOf<List<EmojiHistoryEntry>>(emptyList()) }
    var recent by remember { mutableStateOf<List<EmojiHistoryEntry>>(emptyList()) }
    var historyTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(repo, historyTick) {
        repo ?: return@LaunchedEffect
        frequent = repo.frequent()
        recent = repo.recent()
    }

    // 分组引用顺序：历史两组（常驻）→ 官方分组 → 第三方分组。
    val refs = remember(frequent, recent, groups, thirdParty) {
        buildList {
            add(EmojiGroupRef.History(EMOJI_GROUP_FREQUENT, frequent))
            add(EmojiGroupRef.History(EMOJI_GROUP_RECENT, recent))
            groups.forEach { add(EmojiGroupRef.Smile(it)) }
            thirdParty.forEach { add(EmojiGroupRef.Third(it)) }
        }
    }
    var groupIndex by remember { mutableStateOf(0) }
    // 过滤后当前选中分组可能已不存在，夹回第一组，避免落到空网格。
    LaunchedEffect(refs.size) {
        if (groupIndex >= refs.size) groupIndex = 0
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            refs.forEachIndexed { index, ref ->
                FilterChip(
                    selected = index == groupIndex,
                    onClick = { groupIndex = index },
                    label = { Text(ref.title) },
                )
            }
        }
        when (val ref = refs.getOrNull(groupIndex)) {
            is EmojiGroupRef.History -> if (ref.entries.isEmpty()) {
                Text(
                    text = "暂无使用记录，点选任意表情后会记录在这里",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            } else {
                EmojiHistoryGridPanel(
                    entries = ref.entries,
                    onPick = { snippet -> onPick(snippet) },
                )
            }
            is EmojiGroupRef.Smile -> EmojiGridPanel(
                codes = ref.group.codes,
                onPick = { code ->
                    scope.launch {
                        val url = Smiles.urlOf(code.removePrefix("[s:").removeSuffix("]"))
                        repo?.record(EMOJI_KIND_SMILE, code, code, url ?: "")
                        historyTick += 1
                    }
                    onPick(code)
                },
            )
            is EmojiGroupRef.Third -> ThirdPartyEmojiGridPanel(
                items = ref.group.items,
                onPick = { item: ThirdPartyEmoteItem, snippet ->
                    scope.launch {
                        repo?.record(EMOJI_KIND_IMG, item.img, snippet, item.img)
                        historyTick += 1
                    }
                    onPick(snippet)
                },
            )
            null -> Unit
        }
    }
}

/** 面板内分组引用：历史 / 官方 / 第三方三类，统一由 chips 与网格分支消费。 */
private sealed interface EmojiGroupRef {
    val title: String

    data class History(override val title: String, val entries: List<EmojiHistoryEntry>) : EmojiGroupRef
    data class Smile(val group: SmileGroup) : EmojiGroupRef {
        override val title: String get() = group.label
    }
    data class Third(val group: ThirdPartyEmoteGroupView) : EmojiGroupRef {
        override val title: String get() = group.label
    }
}

// ----------------------------------------------------------------------------
// 私有图标：NgaIcons 未收录表情 / 代码 / 附件 / 分类，路径复制自旧 App 同名矢量图，
// 只在本文件内私有定义，不改共享图标文件。
// ----------------------------------------------------------------------------

private fun privateVector(name: String, pathData: String): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        addPath(
            // 矢量路径字符串 → 节点列表：`addPathNodes` 是 PathParser 的公开封装
            // （新版 Compose 的 `PathData(...)` 签名已改成 `PathBuilder.() -> Unit`，不能再传字符串）
            pathData = addPathNodes(pathData),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }.build()

/** 表情（旧 App `ic_emoji_24`）。 */
private val PostToolEmoji = privateVector(
    "PostToolEmoji",
    "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2z" +
        "M12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z" +
        "M15.5,11c0.83,0 1.5,-0.67 1.5,-1.5S16.33,8 15.5,8 14,8.67 14,9.5s0.67,1.5 1.5,1.5z" +
        "M8.5,11c0.83,0 1.5,-0.67 1.5,-1.5S9.33,8 8.5,8 7,8.67 7,9.5 7.67,11 8.5,11z" +
        "M12,17.5c2.33,0 4.31,-1.46 5.11,-3.5L6.89,14c0.8,2.04 2.78,3.5 5.11,3.5z",
)

/** 代码（旧 App `ic_code_24`）。 */
private val PostToolCode = privateVector(
    "PostToolCode",
    "M9.4,16.6L4.8,12l4.6,-4.6L8,6l-6,6 6,6 1.4,-1.4z" +
        "M14.6,16.6l4.6,-4.6 -4.6,-4.6L16,6l6,6 -6,6 -1.4,-1.4z",
)

/** 图片附件（旧 App `ic_image_24`：相册占位图，不是回形针）。 */
private val PostToolImage = privateVector(
    "PostToolImage",
    "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2z" +
        "M8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z",
)

/** 分类（旧 App `ic_topic_key_24`）。 */
private val PostToolCategory = privateVector(
    "PostToolCategory",
    "M20,10V8h-4V4h-2v4h-4V4H8v4H4v2h4v4H4v2h4v4h2v-4h4v4h2v-4h4v-2h-4v-4H20z" +
        "M14,14h-4v-4h4V14z",
)

/** 收起面板（旧 App `ic_keyboard_double_arrow_down_24`，工具条右侧 `iv_down`）。 */
private val PostToolCollapse = privateVector(
    "PostToolCollapse",
    "M18,6.41l-1.41,-1.41l-4.59,4.58l-4.59,-4.58l-1.41,1.41l6,6z" +
        "M18,13l-1.41,-1.41l-4.59,4.58l-4.59,-4.58l-1.41,1.41l6,6z",
)

/** 工具标识 → 私有矢量图标（顺序与 [PostToolId] 一致）。 */
private fun toolIcon(id: PostToolId): ImageVector = when (id) {
    PostToolId.Emoji -> PostToolEmoji
    PostToolId.Code -> PostToolCode
    PostToolId.Attachment -> PostToolImage
    PostToolId.Category -> PostToolCategory
}
