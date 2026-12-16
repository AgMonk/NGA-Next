package com.nga.next.ui.image

/**
 * 图片查看器的手势判定（6.13：翻页失效的根因就在这里）。
 *
 * 原先单张图无条件挂 `detectTransformGestures`：它在 1× 时也会把单指拖动当成 pan 吞掉，
 * 于是 `HorizontalPager` 永远收不到拖拽 —— 页码恒为 `1/N`、画面不变。
 * 这里把「什么时候该由图片接手势」抽成纯函数，便于 JVM 单测，也让 UI 侧只做分发：
 *
 * - **多指**（pressedCount > 1）一律由图片接走：捏合缩放不能被翻页抢；
 * - **已放大**（scale > [CLAIM_SCALE_EPS]）时单指也由图片接走：看细节要能平移；
 * - **1× 单指**交还给 Pager：这才是左右翻页。
 */
object ViewerGesture {

    /** 缩放下限（与旧实现一致：略微缩小允许到 0.8×）。 */
    const val MIN_SCALE = 0.8f

    /** 缩放上限。 */
    const val MAX_SCALE = 4f

    /** 双击放大到的倍数。 */
    const val DOUBLE_TAP_SCALE = 2.5f

    /** 判定「已放大」的阈值：留一点余量，避免浮点误差把 1× 误判成放大态。 */
    const val CLAIM_SCALE_EPS = 0.001f

    /**
     * 这次手势事件该不该由图片消费（消费了 Pager 就翻不动）。
     *
     * @param scale 当前缩放
     * @param pressedCount 当前按下的手指数
     */
    fun shouldClaim(scale: Float, pressedCount: Int): Boolean =
        pressedCount > 1 || scale > 1f + CLAIM_SCALE_EPS

    /** 缩放夹取到 [MIN_SCALE]..[MAX_SCALE]；非法值（NaN/Inf）按 1× 处理，不抛异常。 */
    fun clampScale(scale: Float): Float {
        if (!scale.isFinite()) return 1f
        return scale.coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /** 新的缩放值 = 当前 × 手势倍数，再夹取。 */
    fun nextScale(current: Float, zoomChange: Float): Float {
        val z = if (zoomChange.isFinite() && zoomChange > 0f) zoomChange else 1f
        return clampScale(current * z)
    }

    /**
     * 新的平移量。
     *
     * 缩放到 1× 及以下时一律归零（否则图会被拖出屏幕）；在放大态才累加 pan。
     * 返回 `(x, y)`。
     */
    fun nextOffset(
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        panX: Float,
        panY: Float,
    ): Pair<Float, Float> {
        if (scale <= 1f + CLAIM_SCALE_EPS) return 0f to 0f
        val dx = if (panX.isFinite()) panX else 0f
        val dy = if (panY.isFinite()) panY else 0f
        return (offsetX + dx) to (offsetY + dy)
    }

    /** 双击：放大态回 1×（并清零平移），否则放大到 [DOUBLE_TAP_SCALE]。 */
    fun toggleDoubleTap(scale: Float): Float =
        if (scale > 1f + CLAIM_SCALE_EPS) 1f else DOUBLE_TAP_SCALE
}