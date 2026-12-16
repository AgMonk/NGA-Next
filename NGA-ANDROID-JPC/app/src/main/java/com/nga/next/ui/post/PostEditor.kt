package com.nga.next.ui.post

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.nga.bbscode.BbsNode
import com.nga.bbscode.parse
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
import kotlinx.coroutines.launch

/**
 * 发帖 / 回复 / 编辑共用编辑器（纯 UI 组件 + 纯函数；**不发起请求、不持有 ViewModel**）。
 *
 * 对齐旧 App `activity/PostActivity.kt` 的编辑器骨架：标题输入、正文多行输入、正文下方一排
 * 工具图标（表情 / BBS 代码 / 附件 / 分类），点开是 `ScrollableTabRow` + `HorizontalPager`
 * 底部面板，可收起；收起后面板不占布局，稿纸内容不被遮挡。
 *
 * 三处复用：
 * - **PostScreen（新主题）**：`showTitle = true`，`categorySlot` 传分类下拉；
 * - **ReplyScreen（回复 / 引用）**：`showTitle = false`，`content` 带引用前缀；
 * - **EditScreen（编辑）**：`showTitle = true`，`categorySlot = null`。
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
    /** 分类下拉槽位（宿主渲染；null = 不显示分类槽位，也不挂分类工具页）。 */
    categorySlot: @Composable (() -> Unit)? = null,
    /** 正文下方附件管理区槽位（宿主挂 `AttachmentSection` 等）。 */
    attachmentSlot: @Composable (() -> Unit)? = null,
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
    /** 顶栏右侧动作槽位（发送 / 发帖选项按钮由宿主接线，组件不自带）。 */
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    // ---- 标题（受控：外部值变化回填）----
    var titleField by remember { mutableStateOf(title) }
    LaunchedEffect(title) {
        if (title != titleField) titleField = title
    }

    // ---- 正文（受控：外部值变化回填，光标落到末尾）----
    var contentField by remember { mutableStateOf(TextFieldValue(content)) }
    LaunchedEffect(content) {
        if (content != contentField.text) {
            contentField = TextFieldValue(content, TextRange(content.length))
        }
    }

    // 附件插入：必须在组件内部改 contentField 再回调，不能让宿主改 content 字符串——
    // 否则上面的 LaunchedEffect(content) 回填会把光标推到末尾，插入位置直接丢失。
    // 消费后宿主把 pendingInsert 置回 null，此时 content 与 contentField.text 一致，不会再触发回填重置光标。
    LaunchedEffect(pendingInsert) {
        pendingInsert?.let { snippet ->
            contentField = insertSnippetAtSelection(contentField, snippet)
            onContentChange(contentField.text)
            onPendingInsertConsumed()
        }
    }

    // ---- 底部面板 tab：表情 / 代码常驻；附件、分类按槽位有无挂出 ----
    // 顺序对齐旧 App `bottomToolFragments`：表情 → 代码 → 图片附件 → 分类。
    val items = postToolBarItems(
        attachmentAvailable = attachmentSlot != null || attachmentPanelSlot != null,
        categoryAvailable = categorySlot != null || categoryPanelSlot != null,
    )
    val pagerState = rememberPagerState(pageCount = { items.size })

    fun updateContent(next: TextFieldValue) {
        contentField = next
        onContentChange(next.text)
    }

    fun insertText(insert: String) {
        val (newText, caret) = insertAtCursor(contentField.text, contentField.selection.end, insert)
        updateContent(TextFieldValue(newText, TextRange(caret)))
    }

    fun applyPanelEntry(entry: BbCodePanelEntry) {
        val edit = applyPanelEntry(
            text = contentField.text,
            selectionStart = contentField.selection.start,
            selectionEnd = contentField.selection.end,
            entry = entry,
        )
        updateContent(
            TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd)),
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 顶栏动作区（发送 / 选项由宿主放进来）
        actions?.let { slot ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                content = slot,
            )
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

        categorySlot?.invoke()

        // ---- 正文 / 预览区 ----
        // 面板展开时不能再用 weight：面板抢走剩余高度后 weight 子项会被压成 0（真机踩到正文框整体消失），
        // 改为固定高度 + 面板限高，保证「输入区 + 工具面板」同时可见。
        val bodyModifier = if (panelVisible) {
            Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 220.dp)
        } else {
            Modifier.fillMaxWidth().weight(1f).heightIn(min = 200.dp)
        }
        if (preview) {
            val previewNodes: List<BbsNode> = remember(contentField.text) {
                parse(contentField.text).children
            }
            BbCodeContent(
                nodes = previewNodes,
                context = BbCodeContext.None,
                modifier = bodyModifier,
            )
            previewSlot?.invoke()
        } else {
            OutlinedTextField(
                value = contentField,
                onValueChange = ::updateContent,
                label = { Text(contentLabel) },
                enabled = enabled,
                modifier = bodyModifier,
            )
        }

        attachmentSlot?.invoke()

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
                text = postLengthHint(contentField.text),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { onPreviewChange(!preview) }) {
                Text(if (preview) "编辑" else "预览")
            }
        }

        // ---- 工具条一排图标 ----
        val scope = rememberCoroutineScope()
        // 旧 App 展开 / 收起面板都会收起输入法（InputMethodUtils.hide），这里同源隐藏软键盘。
        val keyboard = LocalSoftwareKeyboardController.current
        // ---- 工具条一排图标：左为工具按钮，右为旧 App `iv_down` 收起按钮 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val active = panelVisible && pagerState.currentPage == index
                IconButton(onClick = {
                    // 对齐旧 App：点按即展开并切到该页；重复点当前页不收起，收起只走右侧箭头。
                    keyboard?.hide()
                    onPanelVisibleChange(true)
                    scope.launch { pagerState.animateScrollToPage(index) }
                }) {
                    Icon(
                        imageVector = toolIcon(item.id),
                        contentDescription = item.label,
                        tint = if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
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
            ScrollableTabRow(selectedTabIndex = pagerState.currentPage) {
                items.forEachIndexed { index, item ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(item.label) },
                        icon = { Icon(toolIcon(item.id), contentDescription = null) },
                    )
                }
            }
            HorizontalPager(
                state = pagerState,
                // 旧 App ViewPager2 固定 300dp
                modifier = Modifier.heightIn(max = 300.dp),
            ) { page ->
                when (items[page].id) {
                    PostToolId.Emoji -> EmojiToolPage(onPick = ::insertText)
                    PostToolId.Code -> BbsCodePanel(onPick = ::applyPanelEntry)
                    PostToolId.Attachment -> attachmentPanelSlot?.invoke()
                        ?: PanelPlaceholder("附件请在下方附件区上传后引用")
                    PostToolId.Category -> categoryPanelSlot?.invoke()
                        ?: PanelPlaceholder("本版面不支持选择分类")
                }
            }
        }
    }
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

/** 表情工具页：分组 chips + 单组表情网格（官方 `[s:]` 表情 + 15.7 第三方表情包）。 */
@Composable
private fun EmojiToolPage(onPick: (String) -> Unit) {
    // 只读读取设置页表情包开关（MMKV 逗号分隔 → 集合）；被关闭的分组在此过滤，本面板不回写。
    val hiddenKeys = remember { hiddenEmojiGroupKeysOf(SettingsStore.hiddenEmojiGroupKeys) }
    val groups = remember(hiddenKeys) {
        enabledSmileGroups(smileGroupsOf(Smiles.entries), hiddenKeys)
    }
    // 15.7：第三方表情包（远端索引 → 分类 JSON）。首次展开面板拉一次；
    // 开关关闭 / 拉取失败都返回空表，面板只剩官方分组，不弹错误、不白屏。
    val context = LocalContext.current
    var thirdParty by remember { mutableStateOf<List<ThirdPartyEmoteGroupView>>(emptyList()) }
    LaunchedEffect(Unit) {
        RemoteAssets.install(context)
        thirdParty = enabledThirdPartyGroups(
            thirdPartyEmoteGroupsOf(RemoteAssets.thirdPartyEmoteCategories()),
            hiddenKeys,
        )
    }
    var groupIndex by remember { mutableStateOf(0) }
    // 过滤后当前选中分组可能已不存在，夹回第一组，避免落到空网格。
    LaunchedEffect(groups.size, thirdParty.size) {
        if (groupIndex >= groups.size + thirdParty.size) groupIndex = 0
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            groups.forEachIndexed { index, group ->
                FilterChip(
                    selected = index == groupIndex,
                    onClick = { groupIndex = index },
                    label = { Text(group.label) },
                )
            }
            thirdParty.forEachIndexed { index, group ->
                val chipIndex = groups.size + index
                FilterChip(
                    selected = chipIndex == groupIndex,
                    onClick = { groupIndex = chipIndex },
                    label = { Text(group.label) },
                )
            }
        }
        if (groupIndex < groups.size) {
            val codes = groups.getOrNull(groupIndex)?.codes.orEmpty()
            EmojiGridPanel(codes = codes, onPick = onPick)
        } else {
            val items = thirdParty.getOrNull(groupIndex - groups.size)?.items.orEmpty()
            ThirdPartyEmojiGridPanel(items = items, onPick = onPick)
        }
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
