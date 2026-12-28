package com.nga.next.data

import com.nga.next.mmkv.SettingsStore

/**
 * 14.2「按账号」的自动签到 / 自动任务开关。
 *
 * 抽成接口只为一件事：VM 要在 JVM 单测里跑，不能碰 MMKV（`MMKV.defaultMMKV()` 需要 Android）。
 * 存取形态是逗号分隔的 uid 串，非法字符一律忽略（手改过 MMKV 也不至于崩）。
 */
interface AutoCheckInStore {

    /** 开启了自动签到的账号。 */
    fun autoCheckInUids(): Set<Long>

    /** 开启了「顺手做任务」的账号（必须先开自动签到才有意义，但这里不强制）。 */
    fun autoMissionUids(): Set<Long>

    fun setAutoCheckIn(uid: Long, on: Boolean)

    fun setAutoMission(uid: Long, on: Boolean)

    /**
     * 后台 Worker 上次执行的回执（[formatAutoCheckInReport] 格式化后的一句文案）。
     *
     * 页面只读展示：VM 不写，Worker 跑完覆盖；空串表示后台还没跑过。
     */
    fun lastReport(): String

    /** 覆盖上次后台回执；空串等同于清除。 */
    fun setLastReport(report: String)
}

/** MMKV 实现（[SettingsStore] 的两个字符串键）。 */
class MmkvAutoCheckInStore : AutoCheckInStore {

    override fun autoCheckInUids(): Set<Long> = parse(SettingsStore.autoCheckInUids)

    override fun autoMissionUids(): Set<Long> = parse(SettingsStore.autoMissionUids)

    override fun setAutoCheckIn(uid: Long, on: Boolean) {
        SettingsStore.autoCheckInUids = toggle(SettingsStore.autoCheckInUids, uid, on)
    }

    override fun setAutoMission(uid: Long, on: Boolean) {
        SettingsStore.autoMissionUids = toggle(SettingsStore.autoMissionUids, uid, on)
    }

    override fun lastReport(): String = SettingsStore.autoCheckInLastReport

    override fun setLastReport(report: String) {
        SettingsStore.autoCheckInLastReport = report
    }

    private fun parse(raw: String): Set<Long> =
        raw.split(',').mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 }.toSet()

    private fun toggle(raw: String, uid: Long, on: Boolean): String {
        val next = parse(raw).toMutableSet()
        if (on) next += uid else next -= uid
        return next.sorted().joinToString(",")
    }
}
