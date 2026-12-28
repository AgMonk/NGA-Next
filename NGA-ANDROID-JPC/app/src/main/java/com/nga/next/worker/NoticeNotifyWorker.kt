package com.nga.next.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nga.next.app.NgaApp
import com.nga.next.data.DefaultNoticeRepository
import com.nga.next.data.NoticeNotifyEntry
import com.nga.next.data.NoticeUnreadCounter
import com.nga.next.data.buildNoticeEntries
import com.nga.next.data.unreadNoticeItems
import com.nga.next.mmkv.MmkvNoticeCache
import com.nga.next.mmkv.MmkvNoticeReadStore
import com.nga.next.mmkv.MmkvNoticeWatermark
import com.nga.next.mmkv.SettingsStore
import com.nga.webapi.api.NoticeApi
import java.util.concurrent.TimeUnit

/**
 * 提醒通知 Worker（分包 A）：后台轮询 `noti get_all`，把查询结果与本地缓存合并，
 * 发现「水位之后且本地未读」的提醒就合并成**一条**系统通知；通知栏已有提醒通知时
 * 由固定 id（[NoticeNotifier.NOTIFICATION_ID]）原地覆盖，不堆叠多条。
 *
 * 后台轮询采用双通道：
 * 1. **60 秒链式 OneTimeWork**（对齐旧 App `NoticeUpdateWorker`）：应用启动/开关打开时
 *    [sync] 排一条延迟 10 秒的一次性任务；每次执行结束再排下一条延迟 60 秒的一次性任务，
 *    联网约束 + 线性退避，形成持续轮询链；
 * 2. **15 分钟周期任务兜底**（WorkManager 最小周期）：即使链式任务因系统限制中断，
 *    仍能每 15 分钟检查一次；`KEEP` 保证只有一份。
 *
 * 只有一个清空水位，且**本 Worker 从不推进水位**（仅用户执行清空时推进）；
 * 是否未读由「水位之后 + 不在本地已读表」实时判定，因此新消息会推送/覆盖通知，
 * 用户读完后下一轮不再推送。
 *
 * 故意不返回 `Result.retry()`：通知是基于本地状态的只读轮询，系统反复重放只会造成重复通知；
 * 整段 `runCatching` 兜底，异常以成功收尾，失败不推进任何状态（与 [AutoCheckInWorker] 同口径）。
 *
 * 遗留：本 Worker 只处理当前登录账号，多账号轮询（逐账号取 Cookie / 隔离缓存）留后续分包。
 */
class NoticeNotifyWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val chained = inputData.getBoolean(KEY_CHAIN, false)
        try {
            // 开关门控放在 Worker 内部（对齐现有写法）：companion 排队方法本身不读开关。
            if (!SettingsStore.noticeNotifyEnabled) return Result.success()
            val app = applicationContext as? NgaApp ?: return Result.success()
            val container = app.container
            val uid = container.accountRepository.cachedUid
            if (uid == null || uid <= 0L) return Result.success()

            return runCatching {
                val repo = DefaultNoticeRepository(NoticeApi(container.ngaClient))

                val fetched = repo.getAll()
                val merged = MmkvNoticeCache.merge(uid, fetched)
                NoticeUnreadCounter.refresh(uid)
                val unread = unreadNoticeItems(
                    box = merged,
                    watermark = MmkvNoticeWatermark.get(uid),
                    readKeys = MmkvNoticeReadStore.load(uid).keys,
                )
                if (unread.isEmpty()) {
                    // 当前已无未读（含全部已读/清空/切号）时移除之前推送的系统通知。
                    NoticeNotifier.cancel(applicationContext)
                    return@runCatching Result.success()
                }

                val entries = buildNoticeEntries(unread)
                postNotifications(applicationContext, entries)
                Result.success()
            }.getOrElse { Result.success() }
        } finally {
            // 链式任务无论成功/失败/未登录都排下一条，保持 60 秒轮询链不断；开关关闭时不续排。
            if (chained && SettingsStore.noticeNotifyEnabled) {
                startChain(applicationContext, CHAIN_NEXT_DELAY_SECONDS)
            }
        }
    }

    /** 把新未读提醒合并成一条系统通知；已有同类通知由固定 id 覆盖。 */
    private fun postNotifications(context: Context, entries: List<NoticeNotifyEntry>) {
        NoticeNotifier.notifyNewUnread(context, entries)
    }

    companion object {
        /** 链式一次性任务的 tag：启动/重启链时先清空同 tag 旧任务，避免并行多条链。 */
        private const val TAG_CHAIN = "notice-notify-chain"

        /** 15 分钟周期兜底任务的唯一名。 */
        private const val NAME_PERIODIC = "notice-notify-periodic-15m"

        /** 上一版 24h 周期/启动一次任务的唯一名：启动时顺手清掉，避免与新方案重复轮询。 */
        private const val LEGACY_NAME_ONCE = "notice-notify-once"
        private const val LEGACY_NAME_DAILY = "notice-notify-daily"

        /** Worker 输入标记：本次是否来自链式一次性任务（只有链式任务需要续排下一次）。 */
        private const val KEY_CHAIN = "notice_notify_chain"

        /** 启动链时首次延迟 10 秒（对齐旧 App `NoticeUpdateWorker.start(10)`）。 */
        private const val CHAIN_START_DELAY_SECONDS = 10L

        /** 链式任务间隔 60 秒（对齐旧 App 默认值）。 */
        private const val CHAIN_NEXT_DELAY_SECONDS = 60L

        /** 周期兜底间隔：WorkManager 允许的最小 15 分钟。 */
        private const val PERIODIC_INTERVAL_MINUTES = 15L

        /** 仅在联网时执行：离线轮询没有可通知的新提醒。 */
        private val networkConstraints: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /**
         * 按当前开关状态同步后台轮询：
         * - 开：清掉旧版任务，重建 60 秒链式轮询 + 15 分钟周期兜底；
         * - 关：取消链式任务与周期任务。
         */
        fun sync(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(LEGACY_NAME_ONCE)
            manager.cancelUniqueWork(LEGACY_NAME_DAILY)
            if (!SettingsStore.noticeNotifyEnabled) {
                manager.cancelAllWorkByTag(TAG_CHAIN)
                manager.cancelUniqueWork(NAME_PERIODIC)
                return
            }
            startChain(context, CHAIN_START_DELAY_SECONDS)
            enqueuePeriodic(context)
        }

        /** 排下一条链式一次性任务：先清空同 tag 旧任务（含当前任务）再入队，保证只有一条链。 */
        private fun startChain(context: Context, delaySeconds: Long) {
            if (!SettingsStore.noticeNotifyEnabled) return
            val manager = WorkManager.getInstance(context)
            manager.cancelAllWorkByTag(TAG_CHAIN)
            val request = OneTimeWorkRequestBuilder<NoticeNotifyWorker>()
                .setConstraints(networkConstraints)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_CHAIN to true))
                .addTag(TAG_CHAIN)
                .build()
            manager.enqueue(request)
        }

        /** 15 分钟周期兜底：每 15 分钟检查一次未读提醒，KEEP 保证只有一份。 */
        private fun enqueuePeriodic(context: Context) {
            if (!SettingsStore.noticeNotifyEnabled) return
            val request = PeriodicWorkRequestBuilder<NoticeNotifyWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}