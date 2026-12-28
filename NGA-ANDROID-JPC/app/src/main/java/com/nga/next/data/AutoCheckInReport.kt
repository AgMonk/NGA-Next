package com.nga.next.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 后台自动签到回执格式化（纯 JVM，不碰 Android / MMKV，便于单测）。
 *
 * 签到页不执行签到，只回显 [com.nga.next.worker.AutoCheckInWorker] 跑完写入的这份文案；
 * 这里把各账号结果拼成一句，时间戳按传入的 [atMillis] 与 [zone] 格式化。
 */

private val reportTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 把一组自动签到结果格式化成一句后台回执；空列表返回空串（页面不显示回执块）。
 *
 * 文案口径：
 * - 本次新签：`UID x 已签到`；原本已签：`UID x 今天已签`；
 * - 有任务被做掉时追加 `，完成 N 个任务`；
 * - 失败：`UID x 失败（原因）`，原因取 [AutoCheckInResult.message]，空文案兜底「未知原因」。
 */
fun formatAutoCheckInReport(
    results: List<AutoCheckInResult>,
    atMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (results.isEmpty()) return ""
    val time = reportTimeFormat.format(Instant.ofEpochMilli(atMillis).atZone(zone))
    val parts = results.joinToString("；") { r ->
        when {
            r.failed -> "UID ${r.uid} 失败（${r.reasonText()}）"
            r.signed -> "UID ${r.uid} 已签到${r.missionText()}"
            else -> "UID ${r.uid} 今天已签${r.missionText()}"
        }
    }
    return "$time 后台自动签到：$parts"
}

/** 任务数 > 0 才追加任务文案，避免「完成 0 个任务」这种噪音。 */
private fun AutoCheckInResult.missionText(): String =
    if (missionsDone > 0) "，完成 ${missionsDone} 个任务" else ""

private fun AutoCheckInResult.reasonText(): String = message.ifBlank { "未知原因" }

/**
 * 签到成功 Toast 文案（手动签到与后台自动签到共用）：`{账号用户名} 签到成功`。
 *
 * 用户名缺失（本地账号行被删 / 还没修好）时退回 `UID {uid}`，避免出现「 签到成功」这种空名字。
 */
fun checkInSuccessToast(uname: String?, uid: Long): String =
    "${uname?.trim().orEmpty().ifEmpty { "UID $uid" }} 签到成功"
