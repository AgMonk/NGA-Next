package com.nga.next.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nga.next.app.MainActivity
import com.nga.next.app.NgaApp
import com.nga.next.data.DefaultNoticeRepository
import com.nga.next.data.NoticeNotifyEntry
import com.nga.next.data.buildNoticeEntries
import com.nga.next.data.maxNoticeTime
import com.nga.next.data.newNoticeItems
import com.nga.next.mmkv.MmkvNoticeWatermark
import com.nga.next.mmkv.SettingsStore
import com.nga.webapi.api.NoticeApi
import java.util.concurrent.TimeUnit

/**
 * 提醒通知 Worker（分包 A）：后台轮询 `noti get_all`，把水位之后的新提醒推成通知。
 *
 * 跑法：应用启动时补跑一次（[enqueueOnStart]）+ 每 24 小时兜底一次（[enqueueDaily]），
 * 初始延迟 6h 避免与启动那一次撞上；两条都要求联网。
 *
 * 水位口径与 [com.nga.next.viewmodel.NoticeViewModel] 一致：通知成功后推进到本批最大时间戳，
 * 同一批不会重复通知；空列表不推进水位（§9.24.1）。
 *
 * 故意不返回 `Result.retry()`：通知是基于本地水位的只读轮询，系统反复重放只会造成重复通知；
 * 整段 `runCatching` 兜底，异常以成功收尾，失败不推进水位（与 [AutoCheckInWorker] 同口径）。
 *
 * 遗留：本 Worker 只处理当前登录账号，多账号轮询（逐账号取 Cookie / 隔离水位）留后续分包。
 */
class NoticeNotifyWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 开关门控放在 Worker 内部（对齐现有写法）：companion 排队方法本身不读开关。
        if (!SettingsStore.noticeNotifyEnabled) return Result.success()
        val app = applicationContext as? NgaApp ?: return Result.success()
        val container = app.container
        val uid = container.accountRepository.cachedUid
        if (uid == null || uid <= 0L) return Result.success()

        return runCatching {
            val repo = DefaultNoticeRepository(NoticeApi(container.ngaClient))
            val watermark = MmkvNoticeWatermark

            val box = repo.getAll()
            val newItems = newNoticeItems(box, watermark.get(uid))
            if (newItems.isEmpty()) return@runCatching Result.success()

            val entries = buildNoticeEntries(newItems)
            postNotifications(applicationContext, entries)
            // 通知成功后才推进水位；失败不推进，下一轮再补通知。
            watermark.advance(uid, maxNoticeTime(newItems))
            Result.success()
        }.getOrElse { Result.success() }
    }

    /** 把通知条目发到通知渠道；O+ 先确保渠道存在，点击落地 MainActivity（落地页细化留遗留）。 */
    private fun postNotifications(context: Context, entries: List<NoticeNotifyEntry>) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_NOTICE_NOTIFY,
                "NGA 提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)
        }

        entries.forEachIndexed { index, entry ->
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                index,
                intent,
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_NOTICE_NOTIFY)
                .setSmallIcon(resolveSmallIcon(context))
                .setContentTitle(entry.title)
                .setContentText(entry.body)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()
            manager.notify(entry.key.hashCode(), notification)
        }
    }

    /** 复用应用既有 launcher 图标；资源解析不到时兜底系统信息图标。 */
    private fun resolveSmallIcon(context: Context): Int {
        val res = context.resources.getIdentifier("ic_launcher", "mipmap", context.packageName)
        return if (res != 0) res else android.R.drawable.ic_dialog_info
    }

    companion object {
        const val NAME_ONCE = "notice-notify-once"
        const val NAME_DAILY = "notice-notify-daily"

        /** 通知渠道 id（与系统通知设置里的渠道标识对应）。 */
        private const val CHANNEL_NOTICE_NOTIFY = "notice_notify"

        /** 仅在联网时执行：离线轮询没有可通知的新提醒。 */
        private val networkConstraints: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** 应用启动时补跑一次：KEEP 避免冷启动重复排队。 */
        fun enqueueOnStart(context: Context) {
            val request = OneTimeWorkRequestBuilder<NoticeNotifyWorker>()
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
            val request = PeriodicWorkRequestBuilder<NoticeNotifyWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(6, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME_DAILY,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
