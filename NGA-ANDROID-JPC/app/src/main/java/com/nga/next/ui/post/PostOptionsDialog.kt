package com.nga.next.ui.post

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.webapi.api.PostApi

/**
 * 发帖选项（对齐旧 App `dialog_post_option.xml` 的四个开关 + 官方 post.js 的 hidden 三态）。
 *
 * @property hidden 隐藏内容（仅版主可见）；提交值由 [hiddenParamOf] 结合初始隐藏态折算为
 *   `PostApi.PostHidden`（0 不改变 / 1 隐藏 / 2 取消隐藏）
 * @property anonymous 匿名
 * @property replyOnce 单贴回复（2000 回复内楼主以外用户只能回一次）
 * @property followPush 同步到动态（关注者可从动态看到）
 */
data class PostOptions(
    val hidden: Boolean = false,
    val anonymous: Boolean = false,
    val replyOnce: Boolean = false,
    val followPush: Boolean = false,
)

/** 四个开关的枚举键，便于规则表按键查询。 */
enum class PostOptionKey { Hidden, Anonymous, ReplyOnce, FollowPush }

/**
 * 单个开关的启用规则 + 禁用原因文案（纯数据）。
 * @property enabled 是否可用；false 时 [disabledReason] 必须有值，不要静默灰掉
 * @property disabledReason 禁用原因（展示在开关下方）；可用时为 null
 */
data class PostOptionRule(
    val enabled: Boolean,
    val disabledReason: String?,
)

/**
 * 各开关启用规则（纯函数），逐条对齐旧 App `PostActivity.kt:233-263`：
 *
 * | 开关 | 旧 App 判定 | 本组件口径 |
 * | --- | --- | --- |
 * | 隐藏 [PostOptionKey.Hidden] | 无禁用条件，任何场景可用 | 始终可用 |
 * | 匿名 [PostOptionKey.Anonymous] | `action != Action.MODIFY`（编辑态不可用） | [isEditing] 时禁用 |
 * | 单贴回复 [PostOptionKey.ReplyOnce] | `action == Action.NEW`（仅新主题） | [isNewTopic] 时可用；回复/引用、编辑均禁用 |
 * | 同步动态 [PostOptionKey.FollowPush] | `action == REPLY \|\| action == QUOTE`（仅回复/引用） | 非新主题且非编辑时可用 |
 *
 * @param isNewTopic 是否新主题（NEW）
 * @param isEditing 是否编辑态（MODIFY）；回复/引用两者皆 false
 */
fun optionRule(
    key: PostOptionKey,
    isNewTopic: Boolean,
    isEditing: Boolean,
): PostOptionRule = when (key) {
    PostOptionKey.Hidden -> PostOptionRule(enabled = true, disabledReason = null)

    PostOptionKey.Anonymous -> PostOptionRule(
        enabled = !isEditing,
        disabledReason = if (isEditing) "编辑帖不可设置匿名" else null,
    )

    PostOptionKey.ReplyOnce -> when {
        isNewTopic -> PostOptionRule(enabled = true, disabledReason = null)
        isEditing -> PostOptionRule(enabled = false, disabledReason = "编辑帖不可设置单贴回复")
        else -> PostOptionRule(enabled = false, disabledReason = "仅新主题可设置单贴回复")
    }

    PostOptionKey.FollowPush -> when {
        !isNewTopic && !isEditing -> PostOptionRule(enabled = true, disabledReason = null)
        isNewTopic -> PostOptionRule(enabled = false, disabledReason = "仅回复/引用可同步到动态")
        else -> PostOptionRule(enabled = false, disabledReason = "编辑帖不可同步到动态")
    }
}

/**
 * 按场景裁决提交选项（纯函数）：被禁用的开关一律归 false——
 * 旧 App 禁用项即使勾选也不参与提交（`PostActivity.kt:253-261` 只回写可用开关）。
 */
fun optionEnabled(
    options: PostOptions,
    isNewTopic: Boolean,
    isEditing: Boolean,
): PostOptions {
    fun enabled(key: PostOptionKey) = optionRule(key, isNewTopic, isEditing).enabled
    return PostOptions(
        hidden = options.hidden && enabled(PostOptionKey.Hidden),
        anonymous = options.anonymous && enabled(PostOptionKey.Anonymous),
        replyOnce = options.replyOnce && enabled(PostOptionKey.ReplyOnce),
        followPush = options.followPush && enabled(PostOptionKey.FollowPush),
    )
}

/**
 * 「隐藏」提交三态（对齐官方 `genForm` 的 `_nochange / checked` 语义，`PostApi.PostHidden`）：
 * - [initiallyHidden] == [checked] → `NOT_CHANGE`（不下发，等同 `hidden=0`）；
 * - 原本未隐藏 → 勾选 = `HIDDEN`（`hidden=1`）；
 * - 原本隐藏 → 取消勾选 = `CANCEL`（`hidden=2`）。
 *
 * 初始隐藏态来自 `prepare modify` 回包的 `hidden`（`if_hidden="1"` / `post_type & 2`）；
 * new / reply / quote 没有既有帖子，调用方传 `initiallyHidden = false`。
 */
fun hiddenParamOf(initiallyHidden: Boolean, checked: Boolean): PostApi.PostHidden = when {
    checked == initiallyHidden -> PostApi.PostHidden.NOT_CHANGE
    checked -> PostApi.PostHidden.HIDDEN
    else -> PostApi.PostHidden.CANCEL
}

/**
 * 发帖选项弹窗（纯 UI；不读网络、不持 VM）。
 *
 * 四个 `Switch` 对应 [PostOptions]；禁用项展示原因文案而不是静默置灰。
 * 确认时经 [optionEnabled] 过滤掉禁用项后回调 [onConfirm]；取消/关闭走 [onDismiss]。
 *
 * @param options 初始选项（来自宿主 VM / 草稿）
 * @param isNewTopic 是否新主题
 * @param isEditing 是否编辑态
 * @param onConfirm 确认回调（已按场景过滤禁用项）
 * @param onDismiss 取消 / 关闭回调
 */
@Composable
fun PostOptionsDialog(
    options: PostOptions,
    isNewTopic: Boolean,
    isEditing: Boolean,
    onConfirm: (PostOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    var hidden by remember { mutableStateOf(options.hidden) }
    var anonymous by remember { mutableStateOf(options.anonymous) }
    var replyOnce by remember { mutableStateOf(options.replyOnce) }
    var followPush by remember { mutableStateOf(options.followPush) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发帖选项") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionRow(
                    label = "隐藏",
                    hint = "(仅版主可见)",
                    checked = hidden,
                    rule = optionRule(PostOptionKey.Hidden, isNewTopic, isEditing),
                    onCheckedChange = { hidden = it },
                )
                OptionRow(
                    label = "匿名",
                    hint = "(匿名内容如果违反版规将加重处罚)",
                    checked = anonymous,
                    rule = optionRule(PostOptionKey.Anonymous, isNewTopic, isEditing),
                    onCheckedChange = { anonymous = it },
                )
                OptionRow(
                    label = "单贴",
                    hint = "(2000个回复之内，楼主以外的用户只能回复一次)",
                    checked = replyOnce,
                    rule = optionRule(PostOptionKey.ReplyOnce, isNewTopic, isEditing),
                    onCheckedChange = { replyOnce = it },
                )
                OptionRow(
                    label = "同步到动态",
                    hint = "(你的关注者可以从动态中看到)",
                    checked = followPush,
                    rule = optionRule(PostOptionKey.FollowPush, isNewTopic, isEditing),
                    onCheckedChange = { followPush = it },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    optionEnabled(
                        PostOptions(
                            hidden = hidden,
                            anonymous = anonymous,
                            replyOnce = replyOnce,
                            followPush = followPush,
                        ),
                        isNewTopic = isNewTopic,
                        isEditing = isEditing,
                    ),
                )
            }) { Text("确认") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 选项一行：开关 + 名称 + 说明/禁用原因。 */
@Composable
private fun OptionRow(
    label: String,
    hint: String,
    checked: Boolean,
    rule: PostOptionRule,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Switch(
            checked = checked,
            onCheckedChange = { if (rule.enabled) onCheckedChange(it) },
            enabled = rule.enabled,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rule.disabledReason?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
