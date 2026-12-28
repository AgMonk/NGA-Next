package com.nga.next.ui.checkin

import com.nga.webapi.model.CheckInStatus
import com.nga.webapi.model.MissionInfo

/**
 * 签到页的纯文案规则（不碰 Compose，便于单测钉住口径）。
 *
 * 天数纪元：`now_day` / `last_day` 都是「自 1970-01-01 起的天数」（`AccountApi.md` §1），
 * 两者相减就是「上次签到距今几天」，不需要客户端算时区——这正是服务端给这两个字段的原因。
 */
object CheckInTexts {

    /** 上次签到：今天 / 昨天 / N 天前 / 从未签到。 */
    fun lastSignLabel(status: CheckInStatus?): String {
        if (status == null || status.lastDay <= 0 || status.nowDay <= 0) return "还没有签到记录"
        val days = status.nowDay - status.lastDay
        return when {
            days <= 0 -> "今天已签到"
            days == 1 -> "昨天签到"
            else -> "$days 天前签到"
        }
    }

    /** 任务右侧按钮/状态的文案。 */
    fun missionActionLabel(mission: MissionInfo): String = when {
        mission.doneThisCycle -> "已完成"
        mission.actionable -> "完成"
        else -> "条件未满足"
    }

    /**
     * 任务是否可点：只认 [MissionInfo.actionable]。
     *
     * 已完成的任务仍可能留在列表里（`available=1` 一般不返回，但不保证），
     * 这时给按钮只会换来一次必失败的写请求。
     */
    fun missionEnabled(mission: MissionInfo): Boolean = mission.actionable
}
