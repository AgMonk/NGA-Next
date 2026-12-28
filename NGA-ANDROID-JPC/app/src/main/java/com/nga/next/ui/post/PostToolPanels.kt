package com.nga.next.ui.post

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nga.next.data.EMOJI_KIND_IMG
import com.nga.next.data.EmojiHistoryEntry
import com.nga.next.data.remote.ThirdPartyEmoteCategory
import com.nga.next.data.remote.ThirdPartyEmoteItem
import com.nga.next.ui.bbcode.Smiles
import com.nga.next.ui.image.NgaImageUrl
// 只读消费设置页表情包开关：键口径 / 启用判断在 ui/settings，本端只过滤分组，不回写 MMKV。
import com.nga.next.ui.settings.isEmojiGroupEnabled
import com.nga.next.ui.settings.officialEmojiGroupKey
import com.nga.next.ui.settings.thirdPartyEmoteGroupKey

// ============================================================================
// 纯函数：光标插入 / GBK 字节 / 字数提示（JVM 可单测，不碰 Compose 状态）
// ============================================================================

/**
 * 在 [cursor] 处插入 [insert]（纯函数）。
 *
 * 口径：
 * - [cursor] 越界一律夹到 `0..length`，不抛异常；
 * - 返回 `(新文本, 插入后光标位置)`，光标落在插入内容之后，方便接着打字。
 */
fun insertAtCursor(text: String, cursor: Int, insert: String): Pair<String, Int> {
    val c = cursor.coerceIn(0, text.length)
    val newText = text.substring(0, c) + insert + text.substring(c)
    return newText to c + insert.length
}

/** 单个字符的 GBK 字节数：ASCII（`0x00..0x7F`）记 1，其余（CJK 等）记 2。 */
fun gbkByteCountOfChar(ch: Char): Int = if (ch.code in 0..0x7F) 1 else 2

/** 字符码点的 GBK 字节数（Int 重载，口径同上）。 */
fun byteCountGbk(code: Int): Int = if (code in 0..0x7F) 1 else 2

/** 文本的 GBK 字节数（ASCII 1 字节，其余字符 2 字节；对齐服务端 GBK 校验口径）。 */
fun byteCountGbk(text: String): Int = text.sumOf { gbkByteCountOfChar(it) }

/** 底部计数文案：`已输入 N 字（GBK M 字节）`。 */
fun postLengthHint(text: String): String =
    "已输入 ${text.length} 字（GBK ${byteCountGbk(text)} 字节）"

/** 颜色选择项：展示名 + 插入值（hex）。 */
data class BbsColorChoice(val name: String, val hex: String)

/** 常用文字颜色（旧 App 走远端色板，本端内置 NGA 常用色；hex 直插 BBCode）。 */
val BBS_COLOR_CHOICES: List<BbsColorChoice> = listOf(
    BbsColorChoice("红", "#ff0000"),
    BbsColorChoice("橙", "#ff8c00"),
    BbsColorChoice("黄", "#ffd700"),
    BbsColorChoice("绿", "#008000"),
    BbsColorChoice("青", "#00ced1"),
    BbsColorChoice("蓝", "#1e90ff"),
    BbsColorChoice("紫", "#9932cc"),
    BbsColorChoice("粉", "#ff69b4"),
    BbsColorChoice("棕", "#8b4513"),
    BbsColorChoice("灰", "#808080"),
    BbsColorChoice("黑", "#000000"),
    BbsColorChoice("白", "#ffffff"),
)

/** 颜色开标签 `[color=<hex>]`。 */
fun colorColorTag(hex: String): String = "[color=$hex]"

/** 骰子片段 `[dice]${count}d${range}[/dice]`；count / range 需 >= 1，任一非法返回 null。 */
fun diceSnippet(count: Int, range: Int): String? =
    if (count >= 1 && range >= 1) "[dice]${count}d${range}[/dice]" else null

// ---- 多骰子配置（对齐 web-vite `BbsCodeToolDialogs.vue`）----
/** 单个骰子数量上限（官方 bbscode.js 正则限制）。 */
const val DICE_COUNT_MAX = 10
/** 单个骰子面数下限 / 上限。 */
const val DICE_SIDES_MIN = 2
const val DICE_SIDES_MAX = 100000
/** 一次可配置的最多骰子项数。 */
const val DICE_ROWS_MAX = 10

/** 一项骰子配置：`count` 个 `sides` 面。 */
data class DiceTerm(val count: Int, val sides: Int)

/** 输入框文本转骰子数值：取整并夹在区间内；空/非法回退到 min（与 web-vite clampInt 一致）。 */
fun diceClampInput(raw: String?, min: Int, max: Int): Int {
    val value = raw?.trim()?.toDoubleOrNull()
    val n = if (value == null || value.isNaN() || value.isInfinite()) {
        min
    } else {
        kotlin.math.round(value).toInt()
    }
    return n.coerceIn(min, max)
}

/** 单个骰子输入行 → 合法参数（数量 1..10，面数 2..100000）。 */
fun diceTermOf(countText: String?, sidesText: String?): DiceTerm = DiceTerm(
    count = diceClampInput(countText, 1, DICE_COUNT_MAX),
    sides = diceClampInput(sidesText, DICE_SIDES_MIN, DICE_SIDES_MAX),
)

/** 多个骰子以 `+` 连接：`[dice]1d100+2d50[/dice]`；空列表返回 null。 */
fun diceSnippet(terms: List<DiceTerm>): String? {
    if (terms.isEmpty()) return null
    return "[dice]${terms.joinToString("+") { "${it.count}d${it.sides}" }}[/dice]"
}

// ============================================================================
// BBS 代码面板：条目 → 包裹动作映射（纯数据 + 纯函数，可单测）
// ============================================================================

/** 面板条目动作：复用现成 [BbCodeWrap] 成对标签，或自定义成对标签，或整段裸串插入。 */
sealed interface BbCodePanelAction {
    /** 复用 [BbCodeToolbar] 已有的包裹定义。 */
    data class Wrap(val wrap: BbCodeWrap) : BbCodePanelAction

    /** 自定义成对标签（开标签可带参数，如 `[color=red]`）。 */
    data class Custom(
        val open: String,
        val close: String,
        val placeholder: String,
    ) : BbCodePanelAction

    /** 整段裸串插入（不包选区，如列表骨架 `[list]…[/list]`）；光标落到片段之后。 */
    data class Raw(val snippet: String) : BbCodePanelAction
}

/** 条目长按动作（对齐旧 App `PostBbsCodeModel.onLongClick`）：颜色选色块 / 骰子选点数面数。 */
sealed interface BbsCodeLongAction {
    /** 长按弹出颜色选择网格。 */
    data object ColorPicker : BbsCodeLongAction

    /** 长按弹出骰子点数 / 面数输入。 */
    data object DicePicker : BbsCodeLongAction
}

/** 代码面板条目图标标识（对齐旧 App `PostBbsCodeModel.icon` 的矢量，见 `BbsCodeIcons.kt`）。 */
enum class BbCodeIcon {
    Color, Size, Quote, Collapse, Link, Strike, Bold, Underline, Italic, Header, List, Dice,
    Align, Code, Image,
}

/**
 * 面板一个条目：展示名 + 图标 + 点击后的包裹动作；[longAction] 非空时长按弹出对应选择器
 * （旧 App 同时把可长按条目的文字加粗斜体作为提示）。
 */
data class BbCodePanelEntry(
    val label: String,
    val action: BbCodePanelAction,
    val longAction: BbsCodeLongAction? = null,
    /** 图标（旧 App 每个条目 `drawableTop` 图标 + 下方文字）。 */
    val icon: BbCodeIcon = BbCodeIcon.Quote,
)

/**
 * 面板条目表（纯数据，可单测）。
 *
 * 顺序对齐旧 App `PostBbsCodeModel` 与 web-vite `BB_CODE_COMPLETION` 的常用项：
 * 加粗 / 斜体 / 下划线 / 删除线 / 颜色 / 字号 / 对齐 / 引用 / 代码 / 折叠 / 链接 / 图片。
 *
 * 注：旧 App `PostBbsCodeModel` 没有「附件」按钮——附件 BBCode 由附件面板点击附件条目时自动
 * 插入（`attachBbCode`），不需要用户手输 `[attach]…[/attach]`，故条目表不含「附件」。
 */
val BBS_CODE_PANEL_ENTRIES: List<BbCodePanelEntry> = listOf(
    BbCodePanelEntry("加粗", BbCodePanelAction.Wrap(BbCodeWrap.Bold), icon = BbCodeIcon.Bold),
    BbCodePanelEntry("斜体", BbCodePanelAction.Wrap(BbCodeWrap.Italic), icon = BbCodeIcon.Italic),
    BbCodePanelEntry("下划线", BbCodePanelAction.Wrap(BbCodeWrap.Underline), icon = BbCodeIcon.Underline),
    BbCodePanelEntry("删除线", BbCodePanelAction.Wrap(BbCodeWrap.Strike), icon = BbCodeIcon.Strike),
    BbCodePanelEntry(
        "颜色",
        BbCodePanelAction.Custom("[color=red]", "[/color]", "红色文字"),
        BbsCodeLongAction.ColorPicker,
        icon = BbCodeIcon.Color,
    ),
    BbCodePanelEntry("字号", BbCodePanelAction.Custom("[size=100%]", "[/size]", "文字大小"), icon = BbCodeIcon.Size),
    BbCodePanelEntry("对齐", BbCodePanelAction.Custom("[align=center]", "[/align]", "对齐段落"), icon = BbCodeIcon.Align),
    BbCodePanelEntry("引用", BbCodePanelAction.Wrap(BbCodeWrap.Quote), icon = BbCodeIcon.Quote),
    BbCodePanelEntry("代码", BbCodePanelAction.Wrap(BbCodeWrap.Code), icon = BbCodeIcon.Code),
    BbCodePanelEntry("折叠", BbCodePanelAction.Wrap(BbCodeWrap.Collapse), icon = BbCodeIcon.Collapse),
    BbCodePanelEntry("链接", BbCodePanelAction.Wrap(BbCodeWrap.Link), icon = BbCodeIcon.Link),
    BbCodePanelEntry("图片", BbCodePanelAction.Wrap(BbCodeWrap.Image), icon = BbCodeIcon.Image),
)

/**
 * 旧 App `PostBbsCodeModel` 有、既有面板缺的补充条目。
 *
 * 不改动 [BBS_CODE_PANEL_ENTRIES] 既有 12 条（既有单测钉住其数量与映射），追加在独立清单里，
 * 与基础条目合并后按 [BBS_CODE_OLD_APP_ORDER] 排到旧 App 对应位置。
 */
val EXTRA_BBS_CODE_PANEL_ENTRIES: List<BbCodePanelEntry> = listOf(
    // 旧 App HEADER：[h] 段落标题
    BbCodePanelEntry("段落标题", BbCodePanelAction.Custom("[h]", "[/h]", "标题文字"), icon = BbCodeIcon.Header),
    // 旧 App LIST：整段列表骨架，光标落到骨架之后
    BbCodePanelEntry(
        "列表",
        BbCodePanelAction.Raw("[list]\n[*]\n[*]\n[*]\n[/list]"),
        icon = BbCodeIcon.List,
    ),
    // 旧 App DICE：长按选点数 / 面数，确认插 [dice]${count}d${range}[/dice]。
    BbCodePanelEntry(
        "骰子",
        BbCodePanelAction.Custom("[dice]", "[/dice]", "1d100"),
        BbsCodeLongAction.DicePicker,
        icon = BbCodeIcon.Dice,
    ),
)

/**
 * 旧 App `PostBbsCodeModel` 的按钮顺序（标签已映射到本端条目名）：
 * 颜色 → 大小 → 引用 → 折叠 → 链接 → 删除线 → 粗体 → 下划线 → 斜体 → 段落标题 → 列表 → 骰子。
 */
val BBS_CODE_OLD_APP_ORDER: List<String> = listOf(
    "颜色",
    "字号",
    "引用",
    "折叠",
    "链接",
    "删除线",
    "加粗",
    "下划线",
    "斜体",
    "段落标题",
    "列表",
    "骰子",
)

/** 基础条目 + 补充条目合并清单（面板默认数据源）。 */
val ALL_BBS_CODE_PANEL_ENTRIES: List<BbCodePanelEntry> =
    BBS_CODE_PANEL_ENTRIES + EXTRA_BBS_CODE_PANEL_ENTRIES

/**
 * 把面板条目按旧 App 顺序重排（纯函数）：
 * 命中 [BBS_CODE_OLD_APP_ORDER] 的在前（按旧顺序），其余既有能力条目（对齐 / 代码 / 图片 / 附件等）
 * 追加在后并保持原顺序；同名条目重复时取首次出现。
 */
fun orderedBbsCodeEntries(entries: List<BbCodePanelEntry>): List<BbCodePanelEntry> {
    val byLabel = entries.associateBy { it.label }
    val ordered = BBS_CODE_OLD_APP_ORDER.mapNotNull { byLabel[it] }
    val orderedLabels = ordered.map { it.label }.toSet()
    return ordered + entries.filter { it.label !in orderedLabels }
}

/**
 * 套用面板条目（纯函数）。
 *
 * - [BbCodePanelAction.Wrap] 委托给 [applyBbCodeWrap]（选区/占位词口径完全复用工具条）；
 * - [BbCodePanelAction.Custom] 走同一套口径：有选区包住选区、光标落闭合标签后；
 *   无选区插入 `open + placeholder + close` 并选中占位词。
 * - 选区越界夹取，`end < start` 按单点光标处理，不抛异常。
 */
fun applyPanelEntry(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
    entry: BbCodePanelEntry,
): BbCodeEdit {
    val action = entry.action
    if (action is BbCodePanelAction.Wrap) {
        return applyBbCodeWrap(text, selectionStart, selectionEnd, action.wrap)
    }
    if (action is BbCodePanelAction.Raw) {
        val s = selectionStart.coerceIn(0, text.length)
        val e = selectionEnd.coerceIn(s, text.length)
        val newText = text.replaceRange(s, e, action.snippet)
        val caret = s + action.snippet.length
        return BbCodeEdit(newText, caret, caret)
    }
    action as BbCodePanelAction.Custom
    val s = selectionStart.coerceIn(0, text.length)
    val e = selectionEnd.coerceIn(s, text.length)
    val selected = text.substring(s, e)
    val body = selected.ifEmpty { action.placeholder }
    val newText = text.substring(0, s) + action.open + body + action.close + text.substring(e)
    val bodyStart = s + action.open.length
    val bodyEnd = bodyStart + body.length
    return if (selected.isNotEmpty()) {
        val caret = bodyEnd + action.close.length
        BbCodeEdit(newText, caret, caret)
    } else {
        BbCodeEdit(newText, bodyStart, bodyEnd)
    }
}

// ============================================================================
// 表情面板：官方分组（数据来自 [Smiles]，分组规则纯函数可单测）
// ============================================================================

/** 一个官方表情分组。 */
data class SmileGroup(
    val key: String,
    val label: String,
    val codes: List<String>,
)

/** 官方分组键 → 显示名（顺序对齐 web-vite `SMILE_GROUPS`：默认 / AC娘v1 / AC娘v2 / NG娘 / 潘斯特 / 外域三人组 / 企鹅）。 */
val SMILE_GROUP_LABELS: Map<String, String> = linkedMapOf(
    "0" to "默认",
    "ac" to "AC娘(v1)",
    "a2" to "AC娘(v2)",
    "ng" to "NG娘",
    "pst" to "潘斯特",
    "dt" to "外域三人组",
    "pg" to "企鹅",
)

/**
 * 从表情码 `[s:ac:愁]` / `[s::1]` 解析分组键；未识别归入默认组 `0`。
 * 默认分组内部形态是 `:1` / `::1`，命名分组是 `组名:表情名`。
 */
fun smileGroupKeyOf(code: String): String {
    val inner = code.removePrefix("[s:").removeSuffix("]")
    if (inner.startsWith(":")) return "0"
    return inner.substringBefore(':').takeIf { it.isNotEmpty() } ?: "0"
}

/** 把 [Smiles.entries] 条目按官方分组归组（纯函数，保序；空组丢弃）。 */
fun smileGroupsOf(entries: Map<String, String>): List<SmileGroup> {
    val byKey = LinkedHashMap<String, MutableList<String>>()
    SMILE_GROUP_LABELS.keys.forEach { byKey[it] = mutableListOf() }
    for (code in entries.keys) {
        byKey.getOrPut(smileGroupKeyOf(code)) { mutableListOf() } += code
    }
    return SMILE_GROUP_LABELS.mapNotNull { (key, label) ->
        byKey[key]
            ?.takeIf { it.isNotEmpty() }
            ?.let { SmileGroup(key, label, it) }
    }
}

/**
 * 按隐藏集合过滤官方表情分组（纯函数，保序）。
 *
 * 只读消费设置页开关：分组键口径见 [officialEmojiGroupKey]，启用判断见 [isEmojiGroupEnabled]；
 * 被关闭（隐藏）的分组不出现在发帖 / 回复 / 编辑表情面板，对齐旧 App 只显示已勾选表情包。
 */
fun enabledSmileGroups(groups: List<SmileGroup>, hiddenKeys: Set<String>): List<SmileGroup> =
    groups.filter { isEmojiGroupEnabled(officialEmojiGroupKey(it), hiddenKeys) }

/** 按隐藏集合过滤第三方表情分组（纯函数，保序；键口径见 [thirdPartyEmoteGroupKey]）。 */
fun enabledThirdPartyGroups(
    groups: List<ThirdPartyEmoteGroupView>,
    hiddenKeys: Set<String>,
): List<ThirdPartyEmoteGroupView> =
    groups.filter { isEmojiGroupEnabled(thirdPartyEmoteGroupKey(it), hiddenKeys) }

// ============================================================================
// 面板 UI（纯展示；插入动作经回调上交宿主）
// ============================================================================

/**
 * 表情网格面板：4 列等宽格子，预览图按格撑满（对齐旧 App `fragment_post_emoji_tab.xml` 4 列 +
 * `item_emoji_preview.xml` 64dp 起步的尺寸），点击把官方表情码 [onPick] 出去。
 * 图地址走 [Smiles.urlOf] 查表，查不到由图片组件降级占位。
 */
@Composable
fun EmojiGridPanel(
    codes: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(codes) { code ->
            val url = remember(code) {
                Smiles.urlOf(code.removePrefix("[s:").removeSuffix("]"))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clickable { onPick(code) },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = code,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
        }
    }
}

// ============================================================================
// 15.7 第三方表情包（远端 JSON → 面板分组，纯函数可单测）
// ============================================================================

/** 面板里的一个第三方表情分组：chip 显示名 + 可直接插入的条目。 */
data class ThirdPartyEmoteGroupView(
    val label: String,
    val items: List<ThirdPartyEmoteItem>,
)

/**
 * 远端分类 → 面板分组（纯函数，保序）：
 *
 * - chip 名取「分类名·组名」，两者都空退到作者名，再空给「第三方」；
 * - `img` 空白的条目、以及过滤后没有条目的分组直接丢弃（渲染不出来的格子不占位）。
 */
fun thirdPartyEmoteGroupsOf(categories: List<ThirdPartyEmoteCategory>): List<ThirdPartyEmoteGroupView> =
    categories.flatMap { category ->
        category.groups.mapNotNull { group ->
            val items = group.data.filter { it.img.isNotBlank() }
            if (items.isEmpty()) return@mapNotNull null
            val label = listOf(category.name.trim(), group.name.trim())
                .filter { it.isNotEmpty() }
                .joinToString("·")
                .ifEmpty { group.author.trim().ifEmpty { "第三方" } }
            ThirdPartyEmoteGroupView(label = label, items = items)
        }
    }

/**
 * 第三方表情插入正文的 BBCode。
 *
 * `img` 是 NGA 附件相对路径（`./mon_xxx`），发帖时按 web-vite 口径原样写成
 * `[img]./mon_xxx[/img]`，由官方渲染端解析成图；本端展示另走 [NgaImageUrl.direct]。
 */
fun thirdPartyEmoteBbCode(img: String): String = "[img]" + img.trim() + "[/img]"

/** 第三方表情网格：图直连 `img.nga.cn/attachments/`，点击回调条目与拼好的 `[img]` 串。 */
@Composable
fun ThirdPartyEmojiGridPanel(
    items: List<ThirdPartyEmoteItem>,
    onPick: (ThirdPartyEmoteItem, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(items, key = { it.img }) { item ->
            val url = remember(item.img) { NgaImageUrl.direct(item.img) }
            val snippet = thirdPartyEmoteBbCode(item.img)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clickable { onPick(item, snippet) },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = item.name ?: item.img,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
        }
    }
}

/**
 * 历史表情网格：「最常使用 / 最近使用」分组内的混合条目（官方 `[s:...]` + 第三方附件表情）。
 *
 * 渲染：官方条目的 [EmojiHistoryEntry.renderUrl] 已是查表 URL；第三方存附件相对路径，
 * 经 [NgaImageUrl.direct] 转直连。点击把可直接插入正文的 `snippet` 回传宿主。
 */
@Composable
fun EmojiHistoryGridPanel(
    entries: List<EmojiHistoryEntry>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(entries, key = { it.code }) { entry ->
            val url = remember(entry.kind, entry.renderUrl) {
                when (entry.kind) {
                    EMOJI_KIND_IMG -> NgaImageUrl.direct(entry.renderUrl)
                    else -> entry.renderUrl
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clickable { onPick(entry.snippet) },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = entry.snippet,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
        }
    }
}

/**
 * BBS 代码面板（复刻旧 App `PostBbsCodeFragment` + `item_post_bbs_code.xml` + `BbsCodeAdapter`）：
 * 4 列网格，每个按钮 **上图标 + 下文字**（旧 App `drawableTop` 图标 32dp + 名称），整格可点；
 * 可长按条目（颜色 / 骰子）文字加粗斜体提示长按能力，长按弹对应选择器。
 */
@Composable
fun BbsCodePanel(
    onPick: (BbCodePanelEntry) -> Unit,
    modifier: Modifier = Modifier,
    onLongPick: (BbCodePanelEntry) -> Unit = {},
    entries: List<BbCodePanelEntry> = orderedBbsCodeEntries(ALL_BBS_CODE_PANEL_ENTRIES),
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // 网格占用除说明外的全部可用高度并在内部滚动；说明独占底部一行，不再被挤压到网格按钮上
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(entries, key = { it.label }) { entry ->
                val longClickable = entry.longAction != null
                // 直接 combinedClickable 承载整格；内部只有 Icon/Text，不套可点击子级，长按不被吞
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .combinedClickable(
                            onClick = { onPick(entry) },
                            onLongClick = { if (longClickable) onLongPick(entry) },
                        )
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = bbsCodeIcon(entry.icon),
                            contentDescription = entry.label,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (longClickable) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (longClickable) FontStyle.Italic else FontStyle.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Text(
            text = "点按插入代码；长按「颜色」「骰子」可选颜色 / 点数面数",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}
