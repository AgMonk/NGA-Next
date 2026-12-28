package com.nga.next.ui.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.nga.next.data.PostDraftRepository
import com.nga.next.viewmodel.QuickReplyKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 回复页草稿内容归一化。
 *
 * 旧版本保存在本地的回复 / 引用草稿可能仍是未做预填优化的服务端脚手架（典型是未截断的
 * 长引用块），草稿命中后会覆盖服务端新 prepare 返回的已优化预填。加载时按当前「发帖预填
 * 优化」开关对回复 / 引用草稿补跑一次 [smartPostPrefill]，使旧草稿与新预填口径一致；
 * 贴条评论没有 prepare 预填，原样返回。
 */
fun normalizeReplyDraftContent(
    kind: QuickReplyKind,
    content: String,
    smartPostPrefillEnabled: Boolean,
): String =
    if (kind == QuickReplyKind.COMMENT) content
    else smartPostPrefill(content, smartPostPrefillEnabled)

/**
 * 离开编辑页时的草稿保存状态。宿主在关键动作（发布成功 / 撤销草稿）里可直接改 [skip]，
 * 不依赖重组是否已经跑完。
 */
class DraftExitState {
    var draftKey: String = ""
    var title: String = ""
    var content: String = ""
    var skip: Boolean = false
}

/**
 * 离开编辑页时把当前标题 / 正文保存一次（替代原先 800ms 防抖保存）。
 *
 * 用应用级 [CoroutineScope] 落库，避免页面销毁取消协程导致最后一次编辑丢失。
 * [skip] 为 true 时跳过保存（发布成功、或撤销草稿后内容仍等于恢复出的请求结果）。
 */
@Composable
fun DraftSaveOnLeave(
    scope: CoroutineScope,
    repository: PostDraftRepository,
    draftKey: String,
    title: String,
    content: String,
    skip: Boolean,
): DraftExitState {
    val exitState = remember(draftKey) { DraftExitState() }
    exitState.draftKey = draftKey
    exitState.title = title
    exitState.content = content
    exitState.skip = skip
    val latest = rememberUpdatedState(exitState)
    DisposableEffect(draftKey) {
        onDispose {
            val snap = latest.value
            if (snap.skip) return@onDispose
            scope.launch {
                repository.save(snap.draftKey, snap.title, snap.content)
            }
        }
    }
    return exitState
}