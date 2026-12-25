package com.nga.next.ui.floor

import com.nga.webapi.api.InvisibleReason

/**
 * 「这楼为什么看不到」诊断弹窗文案（5.21，对应 `ReplyDiagnosisApi`）。
 *
 * 纯函数、无 Compose 依赖；数据由主控在正文页接线时传入，这里只做文案归一。
 */

/**
 * 弹窗标题。
 *
 * @param reason 诊断结论；null = 服务端没问出原因（未登录/冷却/网络失败/其实可见）
 * @return 有原因给确定标题，无原因给通用占位标题
 */
fun invisibleReasonTitle(reason: InvisibleReason?): String =
    if (reason != null) "这楼为什么看不到" else "这楼可能已不可见"

/**
 * 弹窗正文。
 *
 * - 有 code：`服务端：<code>:<message>`；message 为空时退化为 `服务端错误码 <code>`；
 * - 无 code 但有 message：原样展示 message；
 * - 整体为空：返回调用方给的 [fallback]。
 */
fun invisibleReasonBody(reason: InvisibleReason?, fallback: String): String {
    reason ?: return fallback
    val code = reason.code
    val message = reason.message.trim()
    return when {
        code != null -> {
            if (message.isEmpty()) "服务端错误码 $code" else "服务端：$code:$message"
        }
        message.isNotEmpty() -> message
        else -> fallback
    }
}

/**
 * 楼层定位失败时给用户的提示文案。
 *
 * 有服务端诊断结论就展示报错原文（如锁定/审核状态），问不出原因才回退通用提示。
 */
fun floorLocationFailureText(reason: InvisibleReason?): String =
    invisibleReasonBody(reason, "找不到对应楼层")

/**
 * 补充提示语；没有对应场景时返回 null（UI 不展示提示行）。
 *
 * - `58`：该楼被锁定，需版主解锁；
 * - `23`：仅作者或版主可操作；
 * - 带 [InvisibleReason.privilegeFid]：展示所需权限版面。
 */
fun invisibleReasonHint(reason: InvisibleReason?): String? {
    reason ?: return null
    return when (reason.code) {
        58 -> "该楼已被锁定，需版主解锁后才能查看"
        23 -> "只有作者或版主可以操作该楼"
        else -> reason.privilegeFid?.let { "查看所需权限：版面 $it" }
    }
}
