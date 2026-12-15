package com.nga.next.ui.vote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.VoteData
import com.nga.webapi.model.VoteOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 主题投票 / 投注 / 评分展示（5.10）。
 *
 * 数据来自 [VoteData]（契约层已解析，见 `NGA-WEB-API/kotlin/.../model/Vote.kt`），
 * 展示口径对齐 web-vite `components/VoteBlock.vue`：
 * - 顶部：类型名 + 「已结束」/「已结算」标记 + 汇总（人数 / 票数 / 投注额）；
 * - 中部：按组铺选项，多组时给「第 N 组」表头；每项是「选项文本 + 票数 + 组内占比 + 进度条」，
 *   投注型额外一行投注额（金额 + 组内占比 + 进度条），评分型只显示均分；
 * - 底部：规则行（最多选择 N 项 / 投注上下限 / 结束时间 / 结果可见方式 / 声望门槛）；
 * - 已结算时胜出项标红并挂「胜出」标签（`done` 是**逗号分隔的多项**，
 *   旧 Kotlin 实现只按单值解析，这里按列表处理）。
 *
 * 本组件**只读**：投票提交、结算都不在这里做——结算是版务能力（§9.14「权限不够」），
 * 客户端不提供入口；提交投票不在本任务范围内。
 */
@Composable
fun VoteBlock(
    vote: VoteData,
    modifier: Modifier = Modifier,
) {
    if (vote.options.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VoteHeader(vote)
        vote.groups().forEach { group ->
            if (vote.grouped) {
                Text(
                    text = "第 ${group.index + 1} 组 · 共 ${group.count} 票" +
                        (if (vote.isBet) " · 投注 ${group.money} 铜币" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            group.options.forEach { option ->
                VoteRow(vote = vote, option = option, group = group)
            }
        }
        VoteRuleLine(vote)
    }
}

/** 一个分组：同组选项共享「组内占比」的分母。 */
private data class VoteGroup(
    val index: Int,
    val options: List<VoteOption>,
    val count: Int,
    val money: Long,
)

private fun VoteData.groups(): List<VoteGroup> =
    options.groupBy { it.group }
        .map { (index, list) ->
            VoteGroup(
                index = index,
                options = list,
                count = list.sumOf { it.count },
                money = list.sumOf { it.money },
            )
        }
        .sortedBy { it.index }

@Composable
private fun VoteHeader(vote: VoteData) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = when {
                vote.isBet -> "投注"
                vote.isScore -> "评分"
                else -> "投票"
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (vote.ended) {
            VoteTag("已结束", MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (vote.done) {
            VoteTag("已结算", MaterialTheme.colorScheme.error)
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = vote.summary(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 汇总文案：人数 + 票数（评分类没有票数）+ 投注额。 */
private fun VoteData.summary(): String = buildString {
    append(totalPeople)
    append(if (isScore) " 人评分" else " 人参与")
    if (!isScore) {
        append(" · 共 ")
        append(totalCount)
        append(" 票")
    }
    if (isBet && totalMoney > 0) {
        append(" · 投注 ")
        append(totalMoney)
        append(" 铜币")
    }
}

@Composable
private fun VoteTag(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .border(1.dp, color, RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp),
    )
}

@Composable
private fun VoteRow(vote: VoteData, option: VoteOption, group: VoteGroup) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = option.label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (option.winner) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                fontWeight = if (option.winner) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (option.winner) {
                VoteTag("胜出", MaterialTheme.colorScheme.error)
            }
        }
        if (vote.isScore) {
            // 评分型：money 存该项总分，均分 = 总分 / 人数
            val avg = if (option.count > 0) option.money.toDouble() / option.count else 0.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${trimNumber(avg)} 分",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(8.dp))
                VoteBar(
                    fraction = option.moneyBar,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${option.count} 票",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = percentText(option.count, group.count),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(8.dp))
                VoteBar(
                    fraction = option.countBar,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
            }
            if (vote.isBet) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "投注 ${option.money} 铜币",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = percentText(option.money, group.money),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    VoteBar(
                        fraction = option.moneyBar,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 底部规则行：最多选择 / 投注上下限 / 结束时间 / 结果可见方式 / 声望门槛。 */
@Composable
private fun VoteRuleLine(vote: VoteData) {
    val parts = buildList {
        if (vote.isBet) {
            val min = vote.min?.takeIf { it > 0 } ?: 1
            val max = vote.max?.takeIf { it > 0 } ?: 9999999
            add("投注最少 $min 最多 $max 铜币")
        } else if (!vote.isScore) {
            add("最多选择 ${vote.maxSelect} 项")
        }
        vote.end?.let { add("结束时间 " + formatVoteTime(it)) }
        if (vote.opt and 1 != 0) add("提交后可查看结果")
        if (vote.opt and 2 != 0) add("结束后可查看结果")
        vote.priv?.takeIf { it.isNotBlank() }?.let { add("需要达到${privName(it)}版面声望以上") }
        if (vote.done) add("已结算")
    }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 进度条：组内最大值撑满（官方用 0.75 下限的倍率，这里按归一占比等价实现）。 */
@Composable
private fun VoteBar(fraction: Double, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (fraction > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0.0, 1.0).toFloat())
                    .fillMaxHeight()
                    .background(color),
            )
        }
    }
}

/**
 * 占比文案：官方 @@BT@@commonui.votePercentString@@BT@@ 是
 * @@BT@@((x / y * 1000) | 0) / 10@@BT@@ ——**截断**到 0.1%，不是四舍五入。
 *
 * 例：2/3 → 66.6%（四舍五入会给 66.7%，与官方不一致）。
 */
internal fun percentText(value: Int, total: Int): String = percentText(value.toLong(), total.toLong())

internal fun percentText(value: Long, total: Long): String {
    if (total <= 0L) return "0%"
    val tenths = Math.floor(value.toDouble() / total.toDouble() * 1000.0).toLong()
    val whole = tenths / 10
    val frac = tenths % 10
    return if (frac == 0L) {
        "${whole}%"
    } else {
        "${whole}.${frac}%"
    }
}

/** 均分文案：去掉多余的零（4.0 → 4，4.25 → 4.25）。 */
internal fun trimNumber(value: Double): String {
    val rounded = Math.round(value * 100.0) / 100.0
    return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
}

/** 声望门槛：`r-21000_圈内人` → `圈内人`（只留名字）。 */
internal fun privName(raw: String): String =
    raw.replace(Regex("^r-?\\d+_"), "").ifBlank { raw }

/** 结束时间：`2026-12-20 10:00`。 */
internal fun formatVoteTime(epochSec: Long): String =
    Instant.ofEpochSecond(epochSec)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
