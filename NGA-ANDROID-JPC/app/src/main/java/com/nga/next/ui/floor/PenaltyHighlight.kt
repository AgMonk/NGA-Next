package com.nga.next.ui.floor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.AlterInfoParser

/** 被处罚（L 段）：红色主色，对齐 web-vite 的 `#d32f2f`。 */
private val PenaltyRed = Color(0xFFD32F2F)

/** 被扣分（A 段负值）：橙色主色，对齐 web-vite 的 `#d9822b`。 */
private val PenaltyOrange = Color(0xFFD9822B)

/** 楼层高亮等级：本楼被处罚（`L` 段）。 */
const val PENALTY_PUNISHED = 2

/** 楼层高亮等级：本楼被扣分（`A` 段为负）。 */
const val PENALTY_DEDUCTED = 1

/**
 * 徽标文案。
 *
 * 与 web-vite `TopicReplyItem.vue` 的「本楼被处罚 / 本楼被扣分」一致。
 */
fun penaltyLabel(level: Int): String = when (level) {
    PENALTY_PUNISHED -> "本楼被处罚"
    PENALTY_DEDUCTED -> "本楼被扣分"
    else -> ""
}

/** 高亮主色；无高亮返回 null。 */
fun penaltyAccent(level: Int): Color? = when (level) {
    PENALTY_PUNISHED -> PenaltyRed
    PENALTY_DEDUCTED -> PenaltyOrange
    else -> null
}

/**
 * 本楼被处罚的程度（只看**仍生效**的记录）。
 *
 * `L` 段 → 2（被处罚）、`A` 段数值为负 → 1（被扣分）、其余 0；
 * **已被 `U` 段撤销的记录不计入**，所以「处罚后撤销」的楼层不再高亮。
 */
fun penaltyLevelOf(alterinfo: String?): Int =
    AlterInfoParser.penaltyLevelOf(AlterInfoParser.parse(alterinfo).logs)

/**
 * 楼层高亮：整层淡色底 + 左侧 4dp 实心竖条。
 *
 * 对齐 web-vite 的 `.reply-item.penalty-2` / `.penalty-1`
 * （`rgba(211,47,47,0.07)` 底 + `inset 4px 0 0` 竖条 / 橙色同理）。
 * 要画在**整条楼层**上，所以要挂在 `padding` 之前。
 */
fun Modifier.penaltyHighlight(level: Int): Modifier {
    val accent = penaltyAccent(level) ?: return this
    return this.drawBehind {
        drawRect(color = accent.copy(alpha = 0.07f))
        drawRect(color = accent, size = Size(4.dp.toPx(), size.height))
    }
}

/** 楼层头部的处罚徽标（白字实心底色，和高亮同一套判定）。 */
@Composable
fun PenaltyBadge(level: Int, modifier: Modifier = Modifier) {
    val accent = penaltyAccent(level) ?: return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(accent)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = penaltyLabel(level),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
