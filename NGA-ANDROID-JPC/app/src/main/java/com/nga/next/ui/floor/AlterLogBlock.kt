package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.AlterLog
import com.nga.webapi.model.AlterLogType
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

/** 加分/「已撤销」提示用的绿色（Material3 无 success 色，与 web-vite 的绿色保持一致）。 */
private val SuccessGreen = Color(0xFF2E7D32)

/**
 * 楼层操作记录（7.12）。
 *
 * 数据来自 [com.nga.webapi.model.AlterInfoParser]（契约层已解析 `alterinfo` 的 L/U/A 段），
 * 展示口径对齐 web-vite `TopicReplyItem.vue` 的「操作记录」块（其数值口径来自官方
 * `commonui.loadAlterInfo` 与 `00-conventions.md` §9.35）：
 * - 类型徽标：处罚 = ✗ 红、扣分 = ✗ 红、加分/评分 = ✓ 绿、取消处罚 = ↺ 灰；
 * - 被撤销的记录**置灰 + 划线**，并补「（已撤销）」——官方也是「记录只增不改」，
 *   撤销后仍展示，只是不再参与楼层高亮（高亮本身属 7.13）。
 *
 * 官方把操作记录渲染在**楼中楼评论上方**，本组件按同一位置接入。
 */
@Composable
fun AlterLogBlock(
    logs: List<AlterLog>,
    modifier: Modifier = Modifier,
) {
    if (logs.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        logs.forEach { log -> AlterLogRow(log) }
    }
}

@Composable
private fun AlterLogRow(log: AlterLog) {
    val tone = logTone(log)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = alterLogIcon(log),
            style = MaterialTheme.typography.labelSmall,
            color = tone,
            modifier = Modifier.padding(end = 4.dp),
        )
        Text(
            text = alterLogLabel(log),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = tone,
            modifier = Modifier.padding(end = 4.dp),
        )
        Text(
            text = alterLogText(log),
            style = MaterialTheme.typography.labelSmall,
            color = if (log.canceled) MaterialTheme.colorScheme.onSurfaceVariant else tone,
            textDecoration = if (log.canceled) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
        if (log.canceled) {
            Text(
                text = "（已撤销）",
                style = MaterialTheme.typography.labelSmall,
                color = SuccessGreen,
            )
        }
    }
}

/** 记录类型的徽标文案：处罚 / 取消处罚 / 加分 / 扣分 / 评分 / 操作。 */
fun alterLogLabel(log: AlterLog): String = when (log.type) {
    AlterLogType.PUNISHMENT -> "处罚"
    AlterLogType.CANCELED -> "取消处罚"
    AlterLogType.REWARD -> when {
        (log.reputation ?: 0) > 0 -> "加分"
        (log.reputation ?: 0) < 0 -> "扣分"
        else -> "评分"
    }
    AlterLogType.OTHER -> "操作"
}

/** 记录类型图标：处罚/扣分 = ✗，加分/评分 = ✓，撤销 = ↺。 */
fun alterLogIcon(log: AlterLog): String = when (log.type) {
    AlterLogType.PUNISHMENT -> "✗"
    AlterLogType.CANCELED -> "↺"
    AlterLogType.REWARD -> if ((log.reputation ?: 0) < 0) "✗" else "✓"
    AlterLogType.OTHER -> "·"
}

/** 记录配色：处罚与扣分为红，加分/评分为绿，撤销/未识别为灰。 */
@Composable
private fun logTone(log: AlterLog): Color = when (log.type) {
    AlterLogType.PUNISHMENT -> MaterialTheme.colorScheme.error
    AlterLogType.REWARD ->
        if ((log.reputation ?: 0) < 0) MaterialTheme.colorScheme.error else SuccessGreen
    AlterLogType.CANCELED, AlterLogType.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * 一条操作记录的数值与理由文案。
 *
 * 数值口径见 `00-conventions.md` §9.35：声望/威望/金钱在 [AlterLog] 里已是**实际变化量**
 * （处罚取负、金钱已按 G→铜币 ×10000 换算、L 段威望已 ÷10），这里只做展示；
 * 金钱按 web-vite 的口径还原成「G」展示（铜币 ÷10000）。
 */
fun alterLogText(log: AlterLog): String {
    val parts = ArrayList<String>(5)
    when (log.type) {
        AlterLogType.PUNISHMENT -> {
            log.forumId?.takeIf { it > 0 }?.let { parts += "版面 $it" }
            if (log.days > 0) parts += "禁言 ${log.days} 天"
            log.reputation?.takeIf { it != 0 }?.let { parts += "扣除声望 ${-it}" }
            log.prestige?.takeIf { it != 0.0 }?.let { parts += "扣除威望 ${formatNumber(-it)}" }
            log.money?.takeIf { it != 0L }?.let { parts += "扣除 ${formatNumber(abs(it) / 10000.0)}G" }
        }

        AlterLogType.REWARD -> {
            log.reputation?.takeIf { it != 0 }?.let {
                parts += "${if (it > 0) "+" else "-"}${abs(it)} 声望"
            }
            log.prestige?.takeIf { it != 0.0 }?.let {
                parts += "${if (it > 0) "+" else "-"}${formatNumber(abs(it))} 威望"
            }
            log.money?.takeIf { it != 0L }?.let {
                parts += "${if (it > 0) "+" else "-"}${formatNumber(abs(it) / 10000.0)}G"
            }
        }

        AlterLogType.CANCELED -> {
            val remark = log.remark?.trim()
            when {
                // 官方只在备注为 " UM" 时判「解除禁言」（read.js:1416）
                remark == "UM" -> parts += "解除禁言"
                !remark.isNullOrEmpty() -> parts += remark
            }
        }

        AlterLogType.OTHER -> parts += log.raw.orEmpty()
    }
    log.reason?.let { parts += "理由：$it" }
    // 分段之间用「·」分隔（对齐 web-vite 的 `.alter-seg + .alter-seg::before`）
    return parts.joinToString(" · ")
}

/** 去掉多余的零（2.0 → 2，2.5 → 2.5）。 */
private fun formatNumber(value: Double): String {
    val rounded = round(value * 100.0) / 100.0
    return if (rounded == floor(rounded)) rounded.toInt().toString() else rounded.toString()
}
