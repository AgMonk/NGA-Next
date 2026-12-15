package com.nga.next.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nga.next.app.NgaApp
import java.util.concurrent.TimeUnit

/**
 * 缓存 TTL 清理（开发计划 §5.8 / D19）：每 6 小时扫一次 `cache_entry` 与 `topic_read_cache`，
 * 删掉 `expires_at <= now` 的行。
 *
 * 注意：只清缓存表，**不动** `ip_trace` / `reveal_result` / `profile_report` 等用户数据（D17/D15/D16）。
 */
class CacheCleanupWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NgaApp ?: return Result.success()
        return runCatching {
            val db = app.container.database
            val cache = db.cacheEntryDao().purgeExpired()
            val topic = db.topicReadCacheDao().purgeExpired()
            Result.success(
                androidx.work.workDataOf(
                    "cache_purged" to cache,
                    "topic_purged" to topic,
                )
            )
        }.getOrElse { Result.retry() }
    }

    companion object {
        const val NAME = "cache-cleanup"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<CacheCleanupWorker>(6, TimeUnit.HOURS)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
