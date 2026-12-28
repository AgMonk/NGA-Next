package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 占位的左侧竖条色（对齐 web-vite 的 `.floor-hidden` 警示色 `#b88230`）。 */
private val HiddenAccent = Color(0xFFB88230)

/**
 * 不可见楼层占位（5.20）。
 *
 * 审核中 / 审核不通过 / 隐藏 / 已删的楼层**整行不返回**，但 `lou` 槽位保留（见
 * [com.nga.webapi.model.floorSlots]），补一个占位免得楼层号「跳号」让人以为少加载了一页。
 *
 * 表现对齐 web-vite `.floor-hidden`：左侧 3dp 竖条 + 45° 斜纹底 + 弱化配色。
 */
@Composable
fun HiddenFloor(lou: Int, modifier: Modifier = Modifier) {
    val stripe = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.07f)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(color = stripe)
                // 45° 斜纹
                var x = -size.height
                while (x < size.width) {
                    drawLine(
                        color = stripe,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                    x += 16.dp.toPx()
                }
                drawRect(color = HiddenAccent, size = Size(3.dp.toPx(), size.height))
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "#$lou",
                style = MaterialTheme.typography.labelMedium,
                color = muted,
            )
            Text(
                text = "该楼层当前不可见",
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            text = "该楼层当前不可见，可能状态为： 审核中、审核不通过、隐藏",
            style = MaterialTheme.typography.labelSmall,
            color = muted,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
