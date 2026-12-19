package com.nga.next.worker

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nga.next.app.NgaApp
import com.nga.next.data.AutoCheckInResult
import com.nga.next.data.checkInSuccessToast
import com.nga.next.data.formatAutoCheckInReport
import com.nga.webapi.core.NgaApiException
import java.util.concurrent.TimeUnit

/**
 * 后台自动签到 Worker。
 *
 * 跑法：应用启动时补跑一次（[enqueueOnStart]）+ 每 24 小时兜底一次（[enqueueDaily]）；
 * 直接走仓库对「所有开启了自动签到」的账号串行签到，不复用签到页的页面状态。
 *
 * 故意不返回 `Result.retry()`：签到是写请求，系统反复重放会造成重复提交；
 * 单个账号失败只记进回执，其它账号照常跑，整次任务以成功收尾。
 */
class AutoCheckInWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NgaApp ?: return Result.success()
        val container = app.container
        val autoStore = container.autoCheckInStore
        val repo = container.checkInRepository

        val uids = autoStore.autoCheckInUids()
        if (uids.isEmpty()) return Result.success()

        val missionUids = autoStore.autoMissionUids()
        val results = mutableListOf<AutoCheckInResult>()
        // 串行：签到是写请求，服务端对同一 IP 的并发写不友好；按 uid 升序，回执顺序稳定。
        for (uid in uids.sorted()) {
            val result = runCatching {
                repo.autoFor(uid, doMissions = uid in missionUids)
            }.getOrElse { e ->
                AutoCheckInResult(uid, false, 0, reasonOf(e), failed = true)
            }
            results += result
            // 只有本次真的新签成功才弹 Toast（原本已签 / 失败都不弹）：
            // 文案与手动签到一致——`{账号用户名} 签到成功`。
            if (result.signed && !result.failed) {
                val uname = runCatching { container.accountRepository.unameOf(uid) }.getOrNull()
                showToast(applicationContext, checkInSuccessToast(uname, uid))
            }
        }

        autoStore.setLastReport(
            formatAutoCheckInReport(results, System.currentTimeMillis()),
        )
        return Result.success()
    }

    companion object {
        const val NAME_ONCE = "auto-check-in-once"
        const val NAME_DAILY = "auto-check-in-daily"

        /** 仅在联网时执行：签到 / 任务都是写请求，离线排队没有意义。 */
        private val networkConstraints: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** 应用启动时补跑一次：KEEP 避免冷启动重复排队。 */
        fun enqueueOnStart(context: Context) {
            val request = OneTimeWorkRequestBuilder<AutoCheckInWorker>()
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME_ONCE,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /** 每 24h 兜底一次：初始延迟 6h，避免和启动那一次撞上；KEEP 保证只有一份周期任务。 */
        fun enqueueDaily(context: Context) {
            val request = PeriodicWorkRequestBuilder<AutoCheckInWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(6, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME_DAILY,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** 后台线程（Worker 的协程）里弹 Toast 要切回主线程。 */
        private fun showToast(context: Context, text: String) {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()
            }
        }

        /** 异常挑一句可读原因：服务端错误优先取 detail，兜底通用文案。 */
        private fun reasonOf(e: Throwable): String = when (e) {
            is NgaApiException.ApiError -> e.detail?.ifBlank { null } ?: "自动签到失败"
            is NgaApiException.NoResult -> e.detail?.ifBlank { null } ?: "自动签到失败"
            else -> e.message?.ifBlank { null } ?: "网络异常，请重试"
        }
    }
}
