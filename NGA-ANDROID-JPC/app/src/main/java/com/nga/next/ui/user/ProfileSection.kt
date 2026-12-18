package com.nga.next.ui.user

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.next.ui.image.ImageViewerDialog
import com.nga.next.ui.image.NgaImage
import com.nga.next.ui.image.NgaImageUrl
import com.nga.next.viewmodel.UserUiState

/**
 * 基础信息页的概要卡（对齐 nga-kot `UserCenterTabBaseInfoFragment` 的分区顺序）：
 *
 * 1. 基础资料：头像（buff 换脸/隐藏由 [BuffAvatar] 处理）、用户名、账号状态、
 *    UID/用户组/IP 属地、注册时间（精确到秒，系统时区）、发帖、威望、金钱、总赞、年度礼物、关注/粉丝；
 * 2. 勋章 / 声望：徽章图标 + 声望明细（**版面级**，每个版面一行；基础资料里不做跨版面求和；
 *    声望分区仅查看自己时渲染，看别人不展示）；
 * 3. 曾用名（公开备注数据源本端未接，不出占位行，见功能追踪表 B5.5）；
 * 4. 版面信息：个人版面；
 * 5. BUFF 明细：生效道具效果。
 *
 * 关注/取关判态用 `UserDetail.isFollowed`（ucp get 的 follow 字段，§9.41 ⑤）；
 * 查看自己时字段缺失，UI 按 uid 比对隐藏按钮。
 */
@Composable
fun ProfileHeaderCard(
    state: UserUiState.Ready,
    selfUid: Long?,
    onToggleFollow: () -> Unit,
) {
    val u = state.user
    val avatars = remember(u.avatar) {
        NgaImageUrl.avatarUrls(u.avatar, "img.nga.cn/attachments")
    }
    var avatarPreviewIndex by remember(u.uid) { mutableStateOf<Int?>(null) }
    Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // ---- 基础资料 ----
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val portrait = BuffAvatar.resolvePortrait(
                    rawAvatar = u.avatar,
                    attachBase = "img.nga.cn/attachments",
                    buffs = BuffAvatar.normalize(u.buffs),
                )
                UserAvatar(
                    avatar = u.avatar,
                    size = 56.dp,
                    placeholderText = u.username.take(1),
                    hidden = portrait.hidden,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = u.username.ifBlank { "UID ${u.uid}" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("UID ${u.uid}")
                            u.group.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                            u.ipLoc.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 8.12 关注/已关注；查看自己时不显示
                if (selfUid != null && selfUid != u.uid) {
                    TextButton(onClick = onToggleFollow) {
                        Text(
                            if (u.isFollowed) "已关注" else "关注",
                            color = if (u.isFollowed) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            // 头像相册（8.6）：多头像用户展示全部原图；本人即使没有头像也展示空态
            if (avatars.size > 1 || selfUid == u.uid) {
                HorizontalDivider()
                SectionHeader("头像（${avatars.size}）")
                if (avatars.isEmpty()) {
                    Text(
                        text = "未设置头像",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        avatars.forEachIndexed { index, url ->
                            UserAvatar(
                                avatar = url,
                                size = 72.dp,
                                modifier = Modifier.clickable { avatarPreviewIndex = index },
                            )
                        }
                    }
                }
            }

            InfoLine(label = "注册", value = formatDateTime(u.regdate))
            InfoLine(label = "发帖", value = "${u.posts}")
            // 只显示威望：跨版面的声望值求和无意义（旧 App 是每个版面一条的列表）
            InfoLine(label = "威望", value = "%.1f".format(u.rvrc / 10f))
            // 金币 / 银币 / 铜币全 0 时整行省略（任一非 0，含负数，才渲染）
            if (shouldShowMoney(u.moneyGold, u.moneySilver, u.moneyCopper)) {
                InfoLine(
                    label = "金钱",
                    value = "${u.moneyGold} 金币 ${u.moneySilver} 银币 ${u.moneyCopper} 铜币",
                )
            }
            u.totalAgree?.let { InfoLine(label = "总赞", value = "$it") }
            u.totalGifts?.let { InfoLine(label = "年度礼物", value = "$it") }
            u.followNum.takeIf { it > 0 }?.let { InfoLine(label = "关注", value = "$it") }
            u.followByNum.takeIf { it > 0 }?.let { InfoLine(label = "粉丝", value = "$it") }

            // ---- 勋章 / 声望 ----
            if (u.medalIds.isNotEmpty()) {
                SectionHeader("勋章")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    u.medalIds.take(6).forEach { id ->
                        NgaImage(
                            url = "https://img4.nga.cn/ngabbs/medal/$id.gif",
                            contentDescription = "徽章 $id",
                            // 不给尺寸时 NgaImage 内部 fillMaxWidth 会把徽章撑成整行
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
            // 声望仅查看自己时展示：看别人、或列表为空时连标题都不出现（判定 / 文案见 ReputationSummary）
            if (selfUid != null && selfUid == u.uid && u.reputations.isNotEmpty()) {
                reputationHeader(u.reputations.size)?.let { SectionHeader(it) }
                u.reputations.forEach { rep ->
                    InfoLine(
                        label = "",
                        value = reputationLine(rep.name, rep.value, rep.description),
                    )
                }
            }

            // ---- 曾用名（8.5）：usernameChanged != 0 才加载 ----
            if (state.oldNames.isNotEmpty()) {
                SectionHeader("曾用名")
                InfoLine(
                    label = "共 ${state.oldNames.size} 个",
                    value = state.oldNames.joinToString("、") { n ->
                        n.username + "（至 " + formatTime(n.time) + "）"
                    },
                )
            }

            // ---- 版面信息 ----
            u.personalForumName?.let {
                SectionHeader("版面信息")
                InfoLine(label = "个人版面", value = "$it（fid=${u.personalForumFid}）")
            }

            // ---- BUFF 明细（8.7）：两形态已由 normalize 归一，未知 bid 降级「未知效果」 ----
            val buffCards = buffDetails(BuffAvatar.normalize(u.buffs))
            if (buffCards.isNotEmpty()) {
                HorizontalDivider()
                SectionHeader("道具效果（${buffCards.size}）")
                buffCards.forEach { card ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = card.effect,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = card.endText?.let { "至 $it" } ?: "永久",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 账号状态（注销/锁定/NUKED）：放卡片右下角，避免长用户名把标记压扁
            accountStatusOf(u.bit)?.let { status ->
                Text(
                    text = "[${status.label}]",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
    avatarPreviewIndex?.let { index ->
        ImageViewerDialog(
            images = avatars,
            startIndex = index,
            onDismiss = { avatarPreviewIndex = null },
        )
    }
}

/** 分区小标题：labelMedium + 次级文字色，与 nga-kot 分组标题对齐。 */
@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 单行「标签  值」；值为空时整行不显示。 */
@Composable
internal fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row {
        Text(
            text = "$label  ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}
