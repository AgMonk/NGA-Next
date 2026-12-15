package com.nga.next.ui.floor

/**
 * 注册时长（7.8）。
 *
 * 口径对齐 web-vite `TopicReplyItem.vue` 的 `registerText`：**不足 3 个月（90 天）才显示**，
 * 粗粒度描述「今天 / N 天 / N 个月」；超过 90 天、`regdate` 缺失或时间倒挂都**不显示**。
 *
 * 数据来源：`__U[uid].regdate`（unix 秒，见 `TopicReadApi.md` §18 的 `__U` 键全集）。
 */
private const val NEW_ACCOUNT_DAYS = 90

/**
 * 注册时长文案；不需要显示时返回 null。
 *
 * @param regdate 注册时间（unix 秒）
 * @param now 当前时间（unix 秒）
 */
fun registerDurationText(regdate: Long, now: Long): String? {
    if (regdate <= 0L) return null
    val days = (now - regdate) / 86400
    if (days < 0 || days >= NEW_ACCOUNT_DAYS) return null
    if (days < 1) return "今天"
    if (days < 30) return "$days 天"
    return "${days / 30} 个月"
}
