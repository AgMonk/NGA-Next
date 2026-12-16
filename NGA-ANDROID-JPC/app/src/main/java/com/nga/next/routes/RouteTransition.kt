package com.nga.next.routes

/** 自定义路由栈转场方向：PUSH 自右向左滑入；POP 当前页自左向右滑出返回上一页。 */
enum class RouteDirection { PUSH, POP, NONE }

/**
 * 根据「来源路由 key / 目标路由 key」与各自在父链中的深度（[depth] = 从根页起算的层级）
 * 判断转场方向：
 * - key 相同：不播放位移（如内容刷新、同目的地重选）；
 * - 目标层级更浅：POP（返回上一页）；
 * - 其它（进入新页、切一级 tab 等）：PUSH（新页面从右侧滑入）。
 *
 * 纯函数抽出来供 JVM 单测固定转场口径，UI 层只负责把返回的枚举映射到动画。
 */
fun routeDirection(
    initialKey: String,
    targetKey: String,
    initialDepth: Int,
    targetDepth: Int,
): RouteDirection = when {
    initialKey == targetKey -> RouteDirection.NONE
    targetDepth < initialDepth -> RouteDirection.POP
    else -> RouteDirection.PUSH
}