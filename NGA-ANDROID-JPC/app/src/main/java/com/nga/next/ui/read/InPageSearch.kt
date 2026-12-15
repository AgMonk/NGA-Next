package com.nga.next.ui.read

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.TopicPost

/**
 * 正文页页内搜索（楼层内查找，追踪表 B4.3）——独立可复用的一层。
 *
 * 本文件分两块：
 * - [searchInPage] 及其私有纯函数：纯匹配逻辑，只读取入参，不碰 Android 框架 / 宿主状态，
 *   可直接在 JVM 单测里覆盖；
 * - [InPageSearchBar]：搜索条 Composable，关键词、命中数、当前序号全部由宿主以入参传入，
 *   跳转 / 关闭只走回调，组件内部不持有滚动状态、不引路由。
 *
 * 宿主页面的接线（状态托管、列表滚动、显隐控制）不在本层职责内，由主线后续接入。
 */

/**
 * 一条「楼层内命中」结果。
 *
 * @property postIndex 命中楼层在传入 [searchInPage] 的 `posts` 列表里的下标（从 0 起）。
 *   注意这**不是** LazyColumn 的 item 下标：宿主列表前面若还有投票块等非楼层 item，
 *   滚动定位时要自行补上对应偏移（详见任务回报里的接线说明）。
 * @property snippet 命中位置前后各 [SNIPPET_CONTEXT] 字的纯文本摘要；已剥离 BBCode 标签、
 *   还原 HTML 实体，两端被截断时用省略号标注，摘要里不残留标签。
 */
data class InPageSearchHit(
    val postIndex: Int,
    val snippet: String,
)

/** 摘要在命中位置前后各保留的字符数（不含命中词本身）。 */
private const val SNIPPET_CONTEXT = 20

/**
 * 在当前页楼层列表里做正文查找。
 *
 * 匹配范围仅为楼层 [TopicPost.content]（BBCode 原文），匹配前先做轻量纯文本化：
 * 还原 HTML 实体、剥离 BBCode 标签与图片 / 表情占位；英文大小写不敏感，中文按原样包含匹配。
 *
 * 口径：
 * - 关键词为空 / 全空白 → 返回空结果，不会把全部楼层当成命中；
 * - 同一楼层内多次出现只记一条命中，摘要取第一次出现位置；
 * - 结果按 `postIndex` 升序，与传入 `posts` 的顺序一致；
 * - 本函数为纯函数：只读取入参，不触碰 Android 框架、不持有任何状态。
 *
 * @param posts 当前页楼层列表（宿主侧通常传 `TopicReadUiState.posts`）
 * @param query 用户输入的关键词
 * @return 命中楼层的下标 + 摘要列表；无命中时为空列表
 */
fun searchInPage(posts: List<TopicPost>, query: String): List<InPageSearchHit> {
    val keyword = query.trim().lowercase()
    if (keyword.isEmpty()) return emptyList()

    val hits = ArrayList<InPageSearchHit>(posts.size)
    posts.forEachIndexed { index, post ->
        val plain = plainTextify(post.content)
        val matchStart = plain.lowercase().indexOf(keyword)
        if (matchStart >= 0) {
            hits += InPageSearchHit(
                postIndex = index,
                snippet = buildSnippet(plain, matchStart, keyword.length),
            )
        }
    }
    return hits
}

/**
 * 把楼层正文（BBCode 原文）轻量纯文本化，供匹配与摘要使用。
 *
 * 顺序很重要：先解实体（楼内存在多层转义，单层替换会残留 `&#10;` 字面量），
 * 再摘非正文块（图片 / 表情），最后剥标签；标签名清单与既有 `BbCodeLite` 保持一致，
 * 这里只做剥离，不复刻任何渲染样式。
 */
private fun plainTextify(raw: String): String {
    var text = decodeEntities(raw)
    text = IMG_BLOCK.replace(text, "")
    text = EMOTE_TOKEN.replace(text, "")
    text = BR_TAG.replace(text, "\n")
    text = BB_TAG.replace(text, "")
    return text
}

/**
 * 还原 HTML 实体，解到「不再变化」为止，上限 4 轮兜住死循环。
 * 楼内既有 `&amp;#160;`（服务端把数字实体又转义一次），也有 `&amp;amp;#10;` 这类
 * 更深的嵌套，固定替换两轮不够；未知实体（如 `&unknown;`）原样保留。
 */
private fun decodeEntities(raw: String): String {
    var text = raw
    repeat(4) {
        val before = text
        text = text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        text = NUMERIC_ENTITY.replace(text) { m ->
            val body = m.value.removePrefix("&#").removeSuffix(";")
            val code = if (body.startsWith("x", ignoreCase = true)) {
                body.substring(1).toIntOrNull(16)
            } else {
                body.toIntOrNull()
            }
            code?.let { runCatching { Char(it) }.getOrNull()?.toString() } ?: m.value
        }
        if (text == before) return text
    }
    return text
}

/** 整段 `[img]…[/img]`：图片路径不是正文，整块摘掉，避免按路径字符误命中。 */
private val IMG_BLOCK = Regex("""\[img][^\[\]]*\[/img]""", RegexOption.IGNORE_CASE)

/** `[s:a2:干杯]` / `[s:1:2:xxx.png]` 表情占位，同样不属于正文。 */
private val EMOTE_TOKEN = Regex("""\[s:[^\[\]:]+(?::[^\[\]:]+)?:[^\[\]]*]""", RegexOption.IGNORE_CASE)

/**
 * NGA 常见 BBCode 标签本身（含 `=参数` 的开标签与 `[/…]` 闭标签）。
 * 只负责把标签从正文里剥掉，标签之间夹的正文保留。
 */
private val BB_TAG = Regex(
    """\[/?(?:b|i|u|d|del|s|cancel|quote|quote2|code|list|\*|collapse|color|size|font|url|img|album|flash|audio|video|pid|uid|tid|table|tr|td|h|align)(?:=[^\[\]]*)?]""",
    RegexOption.IGNORE_CASE,
)

/** `<br/>` / `<br>` / `<br />`：正文换行，纯文本里保留为 `\n` 供摘要分段。 */
private val BR_TAG = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

/** 数字实体：十进制 `&#160;` 与十六进制 `&#xA0;`。 */
private val NUMERIC_ENTITY = Regex("""&#(?:x[0-9a-fA-F]+|\d{1,5});""")

/** 摘要内需要压成单个空格的换行 / 制表 / 连续空白。 */
private val WHITESPACE = Regex("[\r\n\t ]+")

/**
 * 围绕命中位置截取摘要：前后各 [SNIPPET_CONTEXT] 字，被截断的一端补省略号；
 * 摘要内换行 / 制表 / 连续空白压成单个空格，保证摘要排成一行。
 */
private fun buildSnippet(plain: String, matchStart: Int, matchLength: Int): String {
    val matchEnd = matchStart + matchLength
    val from = (matchStart - SNIPPET_CONTEXT).coerceAtLeast(0)
    val to = (matchEnd + SNIPPET_CONTEXT).coerceAtMost(plain.length)
    val body = plain.substring(from, to)
        .replace(WHITESPACE, " ")
        .trim()
    return buildString {
        if (from > 0) append("…")
        append(body)
        if (to < plain.length) append("…")
    }
}

/**
 * 正文页页内搜索条（B4.3）。
 *
 * 这一层**不持有宿主状态**：搜索词、命中数、当前命中序号都由宿主以入参传入，
 * 上一个 / 下一个 / 关闭只通过回调通知宿主；组件内部不碰滚动列表、不引路由。
 * 宿主负责：按 [searchInPage] 的结果维护 `hitCount` / `currentIndex`，并在
 * `onPrev` / `onNext` 里把列表滚到对应楼层。
 *
 * 展示口径：
 * - 空结果（`hitCount == 0`）计数区显示「无命中」，不显示 `0/0`；
 * - 命中数 ≤ 1 时上一个 / 下一个按钮禁用；
 * - `currentIndex` 由宿主保证落在 `0..hitCount-1`，本组件只做展示层夹取，避免越界序号印出来。
 *
 * @param query 当前搜索词（宿主托管状态）
 * @param onQueryChange 输入框内容变化回调
 * @param hitCount 命中楼层总数（即 [searchInPage] 返回列表的 size）
 * @param currentIndex 当前定位命中在命中列表里的下标（0 起；未定位传 -1）
 * @param onPrev 点「上一个」
 * @param onNext 点「下一个」
 * @param onClose 点「关闭」
 */
@Composable
fun InPageSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    hitCount: Int,
    currentIndex: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canStep = hitCount > 1
    val displayIndex = if (hitCount == 0) {
        -1
    } else {
        currentIndex.coerceIn(0, hitCount - 1)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text("本楼内查找") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose) { Text("关闭") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (hitCount == 0) "无命中" else "${displayIndex + 1}/$hitCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onPrev, enabled = canStep) { Text("上一个") }
                TextButton(onClick = onNext, enabled = canStep) { Text("下一个") }
            }
        }
    }
}
