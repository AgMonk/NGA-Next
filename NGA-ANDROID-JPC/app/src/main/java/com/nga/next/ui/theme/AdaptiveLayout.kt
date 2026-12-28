package com.nga.next.ui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 双栏判定：窗口宽度 ≥ 该值（dp）恒走双栏（平板竖屏 / 宽窗口等）。 */
const val PANE_TABLET_WIDTH_DP = 600

/** 双栏判定：横屏（宽 > 高）且宽度 ≥ 该值（dp）走双栏（手机横屏等）。 */
const val PANE_LANDSCAPE_WIDTH_DP = 480

/** 双栏单栏最小保留宽度（dp）。 */
const val PANE_MIN_PANE_DP = 240

/** 双栏分隔条宽度（dp）。 */
const val PANE_DIVIDER_DP = 1

/**
 * 分栏形态：手机竖屏单栏；平板（宽窗口）或横屏双栏。
 *
 * 口径见 [paneModeFor]：这不是 Material WindowSizeClass 那套响应式档位断点，只按窗口宽度与横竖屏形态判定。
 */
enum class PaneMode { SINGLE, DOUBLE }

/**
 * 按窗口宽度与横竖屏形态判定分栏模式（纯函数，JVM 可测）。
 *
 * - 宽度 ≥ [PANE_TABLET_WIDTH_DP]：平板 / 宽窗口竖屏也走双栏；
 * - 宽度 > 高度（横屏）且宽度 ≥ [PANE_LANDSCAPE_WIDTH_DP]：手机横屏走双栏；
 * - 其余（手机竖屏、窄横屏）单栏。
 *
 * @param widthDp 窗口可用宽度（dp）
 * @param heightDp 窗口可用高度（dp）
 */
fun paneModeFor(widthDp: Int, heightDp: Int): PaneMode {
    val w = widthDp.coerceAtLeast(0)
    val h = heightDp.coerceAtLeast(0)
    return if (w >= PANE_TABLET_WIDTH_DP || (w > h && w >= PANE_LANDSCAPE_WIDTH_DP)) {
        PaneMode.DOUBLE
    } else {
        PaneMode.SINGLE
    }
}

/** [paneModeFor] 的布尔便捷版本。 */
fun isDualPane(widthDp: Int, heightDp: Int): Boolean =
    paneModeFor(widthDp, heightDp) == PaneMode.DOUBLE

/**
 * 双栏宽度分配结果（dp）。单栏时 [secondaryDp] / [dividerDp] 为 0；
 * 双栏正常宽度下 `primaryDp + secondaryDp + dividerDp == totalWidthDp`。
 */
data class AdaptivePaneSpec(
    val primaryDp: Int,
    val secondaryDp: Int,
    val dividerDp: Int,
)

/**
 * 计算双栏左右栏宽度（纯函数，JVM 可测）。
 *
 * - 单栏：左栏占满 [totalWidthDp]，右栏与分隔条为 0；
 * - 双栏：先扣 [dividerDp] 分隔条，左栏按 [splitRatio] 比例分配，两侧各保留 [minPaneDp] 最小宽；
 *   [splitRatio] 夹在 `0.2 ~ 0.5` 之间；宽度过窄时退化为均分且不出现负宽。
 */
fun paneWidths(
    totalWidthDp: Int,
    mode: PaneMode,
    splitRatio: Float = 0.36f,
    minPaneDp: Int = PANE_MIN_PANE_DP,
    dividerDp: Int = PANE_DIVIDER_DP,
): AdaptivePaneSpec {
    val total = totalWidthDp.coerceAtLeast(0)
    if (mode == PaneMode.SINGLE) return AdaptivePaneSpec(total, 0, 0)
    val ratio = splitRatio.coerceIn(0.2f, 0.5f)
    val divider = if (dividerDp > 0) dividerDp else 0
    val available = (total - divider).coerceAtLeast(0)
    if (available <= 0) return AdaptivePaneSpec(0, 0, divider)
    val minSide = minPaneDp.coerceAtMost(available / 2)
    val primary = (available * ratio).roundToInt().coerceIn(minSide, available - minSide)
    return AdaptivePaneSpec(primary, available - primary, divider)
}

/** 按当前配置的屏幕宽高（dp）计算分栏模式；旋转 / 窗口缩放导致配置变化时随重组更新。 */
@Composable
fun rememberPaneMode(): PaneMode {
    val config = LocalConfiguration.current
    return paneModeFor(config.screenWidthDp, config.screenHeightDp)
}

/**
 * 自适应双栏容器。
 *
 * 窄屏（[PaneMode.SINGLE]）：只渲染 [primary]，`fillMaxSize` 填满整屏，不测量辅栏；
 * 宽屏（[PaneMode.DOUBLE]）：`Row` 左栏按比例宽 + 竖向分隔条 + 右栏 `weight(1f)`，两侧各自 `fillMaxHeight`。
 *
 * [primary] 为内容主栏（正文楼层 / 当前分页内容），[secondary] 为辅栏（楼层目录 / 左侧分页 rail）。
 * 既有单栏路径保持原样：本组件在窄屏不引入任何额外布局节点之外的结构变化。
 *
 * @param splitRatio 双栏时左栏占可用宽度的比例（由 [paneWidths] 夹取到 0.2~0.5）。
 * @param divider 是否在双栏两栏之间渲染竖向分隔条。
 */
@Composable
fun AdaptiveTwoPane(
    modifier: Modifier = Modifier,
    splitRatio: Float = 0.36f,
    divider: Boolean = true,
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val mode = paneModeFor(maxWidth.value.roundToInt(), maxHeight.value.roundToInt())
        when (mode) {
            PaneMode.SINGLE -> primary(Modifier.fillMaxSize())
            PaneMode.DOUBLE -> {
                val spec = paneWidths(
                    totalWidthDp = maxWidth.value.roundToInt(),
                    mode = mode,
                    splitRatio = splitRatio,
                )
                Row(modifier = Modifier.fillMaxSize()) {
                    primary(Modifier.width(spec.primaryDp.dp).fillMaxHeight())
                    if (divider) {
                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                    secondary(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}
