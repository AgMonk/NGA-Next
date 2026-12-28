package com.nga.next.routes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.floor.PeekBlockView
import com.nga.next.viewmodel.ReplyPeekViewModel
import com.nga.next.viewmodel.peekScreenTitle

/**
 * 需求 2：`[pid]` 右侧「+」打开的**链式速览独立路由页面**（替代旧 `ReplyPeekDialog` 弹窗）。
 *
 * 页面结构：
 * - 顶栏只有返回按钮，标题 `<主题标题> 内的讨论`（标题空白回退 `主题 <tid>`，见 [peekScreenTitle]）；
 * - 全屏可滚动块列表：加载中 / 错误 + 5.21 不可见原因 + 重试 / 成功楼正文；
 * - 块内点 `[pid]` 的「+」向上链式展开（同 pid 去重）；点 `pid X` 跳楼层；块头「复制链接」复制
 *   `read.php?pid=<pid>` 并轻提示；
 * - 正文内链接回调走 [onOpenUser] / [onOpenTopic] / [onOpenForum] / [onOpenUrl]，外链宿主没接时
 *   兜底用系统浏览器打开。
 *
 * @param tid 当前主题 id（诊断定位用）
 * @param initialPid 入口楼层 pid；`LaunchedEffect(initialPid, tid)` 调 `open(initialPid)`，同 pid 不重复重置
 * @param topicTitle 主题标题占位；API 标题由宿主带入，这里只拼顶栏文案
 */
@Composable
fun ReplyPeekScreen(
    container: AppContainer,
    tid: Long,
    initialPid: Long,
    topicTitle: String,
    onBack: () -> Unit,
    onOpenPid: (tid: Long, pid: Long) -> Unit,
    onOpenUser: (uid: Long) -> Unit = {},
    onOpenTopic: (tid: Long) -> Unit = {},
    onOpenForum: (fid: Long) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
) {
    val vm: ReplyPeekViewModel = viewModel(key = "reply-peek-$tid-$initialPid") {
        ReplyPeekViewModel(
            readReply = { pid -> container.topicReadApi.readReplyByPid(pid) },
            diagnosis = container.replyDiagnosisApi,
            tid = tid,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val appContext = LocalContext.current

    LaunchedEffect(initialPid, tid) {
        vm.open(initialPid)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state?.lastInsertedKey, state?.blocks?.size) {
        val current = state ?: return@LaunchedEffect
        val key = current.lastInsertedKey ?: return@LaunchedEffect
        val index = current.blocks.indexOfFirst { it.key == key }
        if (index >= 0) listState.animateScrollToItem(index)
    }

    val bbContext = BbCodeContext(
        onOpenUrl = { url -> openExternalUrl(appContext, url, onOpenUrl) },
        onOpenTopic = onOpenTopic,
        onOpenUser = onOpenUser,
        onOpenForum = onOpenForum,
    )

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = peekScreenTitle(topicTitle, tid),
                onBack = onBack,
                actions = {},
            )
        },
    ) { padding ->
        val current = state
        if (current == null || current.blocks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Text(
                    text = "  加载中…",
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(current.blocks, key = { it.key }) { block ->
                    PeekBlockView(
                        block = block,
                        highlighted = block.key == current.lastInsertedKey && current.blocks.size > 1,
                        context = bbContext,
                        onExpand = { aboveKey, pid -> vm.expandAbove(aboveKey, pid) },
                        onRetry = { key -> vm.retry(key) },
                        onOpenPid = onOpenPid,
                        onCopyLink = { pid ->
                            ShareLinks.copy(appContext, ShareLinks.floorLink(pid), "已复制楼层链接")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * 外链兜底：先尝试系统浏览器打开；系统没有可处理应用（或起 Activity 失败）时再回退宿主回调，
 * 避免「点了没反应」的死链。
 */
private fun openExternalUrl(context: Context, url: String, host: (String) -> Unit) {
    val launched = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.isSuccess
    if (!launched) host(url)
}
