package com.nga.next.ui.forum

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.data.ForumHeaderInfo
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.BbCodeEngine
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.ui.bbcode.BbCodeRenderEngine
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.webview.BbsCodeWebViewBlock

/**
 * 版面列表顶部的「版头」折叠框（6.18）。
 *
 * 数据来源：列表接口 `__F.topped_topic` 给的 tid → 再取一次 `read.php?tid=` 的主楼 BBCode。
 * 对齐 web-vite `TopicListView.vue`（`div.forum-header`）：
 * - 标题是版头主题的 subject，点它进该主题正文；
 * - 右侧「展开/收起」只切正文的可见性，标题始终可见；
 * - 正文是**完整 BBCode 渲染**，与楼层正文同一套 `BbCodeContent`（`[fixsize]`/`[style]` 版头排版才画得出来）；
 * - 初始统一展开（设置页已移除「版头默认折叠」选项），用户手动收起/展开后由宿主持有状态
 *
 * 空正文（版头主题只有标题、或正文取回来是空串）时只显示标题行，不画空白分割线。
 */
@Composable
fun ForumHeaderCard(
    header: ForumHeaderInfo,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenTopic: (Long) -> Unit,
    bbContext: BbCodeContext = BbCodeContext.None,
    modifier: Modifier = Modifier,
) {
    val hasBody = header.content.isNotBlank()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "版头",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = header.subject,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp)
                    .clickable { onOpenTopic(header.tid) },
            )
            if (hasBody) {
                TextButton(onClick = onToggle) {
                    Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        AnimatedVisibility(visible = hasBody && expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HeaderBody(content = header.content, bbContext = bbContext)
            }
        }
    }
}

/**
 * 版头正文：解析一次后按设置选渲染引擎（与楼层正文同口径，6.4 收口）。
 *
 * `remember(content)` 是关键——列表每次重组都会进来，重复 parse 会在滚动时白烧 CPU。
 * 引擎选择（`auto` 规则见 [BbCodeEngine]）与 `TopicReadScreen` 正文分支保持一致：
 * 版头里的 `[fixsize]`/`[style]` 排版、合并单元格表格跟正文走同一套判定，不另写版头专用分支。
 */
@Composable
private fun HeaderBody(content: String, bbContext: BbCodeContext) {
    val md = markdownCompatEnabled()
    val nodes = remember(content, md) { parseBbCode(content, md).children }
    val engineSetting = remember { BbCodeEngineSetting.of(SettingsStore.bbcodeEngine) }
    val engine = remember(nodes, engineSetting) { BbCodeEngine.choose(nodes, engineSetting) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (engine) {
            BbCodeRenderEngine.NATIVE -> BbCodeContent(nodes = nodes, context = bbContext)
            BbCodeRenderEngine.WEBVIEW -> BbsCodeWebViewBlock(
                nodes = nodes,
                dark = isSystemInDarkTheme(),
                onOpenTid = bbContext.onOpenTopic,
                onOpenUid = bbContext.onOpenUser,
                onOpenUrl = bbContext.onOpenUrl,
            )
        }
    }
}

/**
 * 版头初始展开状态的纯函数（可 JVM 测）：
 * 设置项语义是「版头折叠」（默认 true = 折叠），所以展开 = 取反。
 */
fun forumHeaderInitialExpanded(collapsedByDefault: Boolean): Boolean = !collapsedByDefault