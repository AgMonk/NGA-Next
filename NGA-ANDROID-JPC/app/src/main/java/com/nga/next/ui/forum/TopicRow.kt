package com.nga.next.ui.forum

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.routes.parentEntryOf
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.components.NgaIcons
import com.nga.webapi.model.TopicSummary

/**
 * 主题列表行（对齐 nga-kot `item_topic.xml` 五段式），主题列表页与搜索页搜贴结果共用：
 * 1. 标题（maxLines=3、ellipsis，字体位 32 加粗）＋ 右侧父版面名；回复数不再挤在标题行；
 * 2. 状态标签 `[标签]` 紧排（warn=error、info=primary、其余 onSurfaceVariant）；无标签整行不出现；
 * 3. 左作者（Person 小图标）｜ 右 `最后回复者(回复数)`；作者名为空时只显示 `(回复数)`；
 * 4. 左发帖时间 ｜ 右最后回复时间（同一套短格式，见 `topicTimeLabel`）；行尾不再有收藏按钮
 *   （2026-12-15 用户口径：行内收藏整体移除，收藏主题只在正文页做）；
 * 5. 主题内回复预览：本端 `TopicSummary` 无回复预览对象（仅搜索态 `hitReply`），缺口，不渲染、不造数据。
 *
 * @param zebra 奇数行铺 `surfaceVariant` 淡底（斑马色，2026-12-15 验收口径）；偶数行保持透明，
 *   底色画在整行上（`background` 在 `padding` 之前），左右不留白边。
 * @param footer 行尾附加内容（搜索页的命中回复块等）；主题列表不传。
 * @param browseAtSeconds 主题历史页口径：非空时第四行右侧时间不再显示「最后回复时间」，
 *   改为「浏览 · <该时间>」（秒），即**我浏览该帖的时间**；`stale` 高亮也按该时间判断。
 *   主题列表 / 收藏 / 搜索等页不传，行为不变。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TopicRow(
    topic: TopicSummary,
    zebra: Boolean,
    onClick: () -> Unit,
    /** 9.x 长按主题：直达末页 / 弹窗选页（单页主题、合集 / 版面入口行宿主不传，不挂长按）。 */
    onLongClick: (() -> Unit)? = null,
    /**
     * 4.5 行内「合集·xxx」角标点击：进该行所属合集。`topic.stid <= 0` 时宿主也可传，
     * 这里自己按 `topic.stid` 判断是否可点（不可点就退化成纯文本，不弹错误）。
     */
    onOpenParent: ((TopicSummary) -> Unit)? = null,
    /** B2.7 折叠灰显：命中 `COLLAPSE` 屏蔽方式的主题行不可点、标题降为次级色。 */
    dimmed: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
    browseAtSeconds: Long? = null,
    /**
     * 点作者名进用户中心（2026-12-31 用户口径，主题历史页先用）。
     *
     * 非空时第三行左侧作者名变成可点区域（外观不变，不加下划线/换色）；宿主自己判断
     * 作者 uid 是否可跳（≤0 就不传），主题列表 / 收藏 / 搜索等页不传，点击仍落在整行上。
     */
    onAuthorClick: (() -> Unit)? = null,
) {
    // 标题自定义样式（`topic_misc` 的 `_BIT1`：红/蓝/绿/橙/银 + B/I/U→加粗），
    // 口径同 web-vite `titleStyleFromBit1`；解不出时返回无样式，标题走默认色
    val titleStyle = remember(topic.topicMisc) { TopicTitleStyle.of(topic.topicMisc) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 斑马色（2026-12-15 用户口径：原来 0.45 太淡看不见）：奇数行铺更实的 surfaceVariant
            .background(
                if (zebra) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
                } else {
                    Color.Transparent
                },
            )
            .combinedClickable(enabled = !dimmed, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 第一行：标题 ＋ 父版面名（`parentName` 实测形如 `[股市]技术分析`，已带括号）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // 标题是纯文本场景：服务端会夹多层 HTML 实体（`&amp;` / `&#10;` / `&nbsp;`），
                // 复用正文那套「解到不动点」的解码（只解实体、不碰 BBCode 标签），见 `BbCodeLite.unescapeHtml`。
                text = BbCodeLite.unescapeHtml(topic.displaySubject).ifBlank { "(无标题)" },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = if (dimmed) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    titleStyle.color ?: MaterialTheme.colorScheme.onSurface
                },
                fontWeight = if (titleStyle.bold || topic.fontBits and 32 != 0) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            topic.parentName?.let {
                // 4.5 合集子主题行的「合集·xxx」角标可点：能进合集（有 stid）就进合集，
                // 否则进它所属的版面（列表 JSON 里跨版引用只有 parent[0]）。qa 打回原状：点下去进的是主题正文。
                val openParent = onOpenParent
                val canOpen = openParent != null && parentEntryOf(topic) != null
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = if (canOpen && openParent != null) {
                        Modifier.clickable { openParent.invoke(topic) }
                    } else {
                        Modifier
                    },
                )
            }
        }
        // 第二行：状态标签
        if (topic.statusBadges.isNotEmpty()) {
            Row {
                topic.statusBadges.forEach { badge ->
                    Text(
                        text = "[${badge.label}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (badge.kind) {
                            "warn" -> MaterialTheme.colorScheme.error
                            "info" -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        // 第三行：作者 ｜ 最后回复者(回复数)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                NgaIcons.Person,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 作者名：外层 Box 占满剩余宽度（把最后回复者顶到行尾右对齐），
            // 点击只挂在名字本身的 Text 上，避免点中间空白处也跳用户中心（2026-12-31 验收）。
            Box(modifier = Modifier.weight(1f)) {
                Text(
                    text = topic.displayAuthor.ifBlank { "未知" },
                    modifier = if (onAuthorClick != null) {
                        Modifier.clickable(onClick = onAuthorClick)
                    } else {
                        Modifier
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val lastPoster = topic.lastposter
            Text(
                text = if (lastPoster.isBlank()) "(${topic.replies})" else "$lastPoster(${topic.replies})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 第四行：发帖时间 ｜ 最后回复时间（行尾不再挂任何收藏按钮/占位）
        // 主题历史页（browseAtSeconds 非空）右侧改显「浏览 · <我浏览该帖的时间>」。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                // 旧历史记录没有发帖时间（迁移后为 0），不渲染成 1970 日期
                if (topic.postdate > 0L) {
                    TopicTimeLabel(text = topicTimeLabel(topic.postdate), stale = isStaleTopicTime(topic.postdate))
                }
            }
            val browseAt = browseAtSeconds
            if (browseAt != null && browseAt > 0L) {
                TopicTimeLabel(
                    text = "浏览 · ${topicTimeLabel(browseAt)}",
                    stale = isStaleTopicTime(browseAt),
                )
            } else {
                TopicTimeLabel(text = topicTimeLabel(topic.lastpost), stale = isStaleTopicTime(topic.lastpost))
            }
        }
        footer?.invoke()
    }
}

/**
 * 列表行第四行的时间文本。
 *
 * 文本由 [topicTimeLabel] 给出（分钟前 / hh:mm / 昨天·前天 / MM-dd / yyyy-MM-dd 五档）；
 * [stale]（超过一个月）时额外加一层 error 淡底 + error 文字，让「多久以前的帖子」一眼可辨
 * （2026-12-15 验收口径：超过一个月的背景高亮）。
 */
@Composable
private fun TopicTimeLabel(
    text: String,
    stale: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!stale) {
        Text(
            text = text,
            modifier = modifier,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
    )
}