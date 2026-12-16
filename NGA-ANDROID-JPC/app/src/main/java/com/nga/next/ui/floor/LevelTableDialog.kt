package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.CustomLevel

/**
 * 声望等级表弹窗的单行展示数据。
 *
 * @property name 等级名（`CustomLevel.name`，原样展示）
 * @property rank 门槛声望值（`CustomLevel.rank`；区间文案由其在降序列表中的位置推导）
 * @property range 该等级对应的声望区间文案：最高档为「rank 及以上」，其余为「rank ~ 上一档 rank-1」
 */
data class LevelRow(
    val name: String,
    val rank: Int,
    val range: String,
)

/**
 * 把服务端下发的自定义等级表（`__F.custom_level`，按 rank 降序）转成表格行。
 *
 * **不重新排序**：顺序完全沿用传入的服务端顺序，区间只由相邻两项的 rank 推导：
 * - 第 0 档（最高）：`"$rank 及以上"`；
 * - 其余档：`"$rank ~ ${levels[i - 1].rank - 1}"`。
 *
 * 异常输入兜底（保证不抛异常）：
 * - rank 相同的相邻项：区间退化为 `"rank ~ rank-1"`（倒置区间，属于服务端配表异常，文案不炸）；
 * - 负数 rank：照常参与减法，文案形态不变；仅 `Int.MIN_VALUE` 再减一会溢出回绕，实际声望门槛不会落到该边界。
 */
fun levelRowsOf(levels: List<CustomLevel>): List<LevelRow> =
    levels.mapIndexed { index, level ->
        val range = if (index == 0) {
            "${level.rank} 及以上"
        } else {
            val upper = levels[index - 1].rank - 1
            "${level.rank} ~ $upper"
        }
        LevelRow(name = level.name, rank = level.rank, range = range)
    }

/**
 * 空表文案：带版面名时点名是哪个版面，否则给通用兜底文案。
 *
 * `forumName` 为 null 或纯空白时按「无版面名」处理，避免出现「「   」没有…」这种残缺文案。
 */
fun levelTableEmptyText(forumName: String?): String =
    if (forumName.isNullOrBlank()) {
        "当前版面无自定义声望等级"
    } else {
        "「$forumName」没有自定义声望等级"
    }

/**
 * 5.19 声望等级表弹窗（web-vite `TopicReadView.vue` 的 `showLevels` / `levelRows`）。
 *
 * 有等级时正文是「等级 / 声望区间」两列表格，行数超出表体最大高度时表体内部滚动，弹窗整体不被撑高；
 * `levels` 为空时正文改为空态文案，不弹空白窗。
 *
 * @param levels 服务端自定义等级表，按 rank 降序；为空走空态
 * @param forumName 版面名，仅用于空态文案；为 null / 空白走通用兜底
 * @param onDismiss 关闭回调：点「关闭」按钮与点遮罩（onDismissRequest）都走它
 */
@Composable
fun LevelTableDialog(
    levels: List<CustomLevel>,
    forumName: String?,
    onDismiss: () -> Unit,
) {
    val rows = levelRowsOf(levels)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("声望等级") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (rows.isEmpty()) {
                    Text(
                        text = levelTableEmptyText(forumName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "等级",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "声望区间",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(
                        modifier = Modifier
                            .heightIn(max = ROWS_MAX_HEIGHT)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        rows.forEach { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = row.name,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = row.range,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 表体最大高度（dp）：超出后表体内部滚动，弹窗整体不被撑高。 */
private val ROWS_MAX_HEIGHT = 240.dp
