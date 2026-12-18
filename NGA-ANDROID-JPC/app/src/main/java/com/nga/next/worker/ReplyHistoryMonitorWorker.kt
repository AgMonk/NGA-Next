package com.nga.next.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nga.next.app.NgaApp
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.data.TAIL_PAGES
import com.nga.next.data.replyHistoryRecordsOf
import com.nga.next.data.tailPages
import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.webapi.api.TopicReadApi
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * 回复历史监控 Worker（MONITOR 任务链）：每次遍历所有 IN_PROCESS / WAITING 的监控任务，
 * 抓取末页与倒数第二页并落库；完成后在 finally 中续排下一条 5 分钟延迟的一次性任务。
 */
class ReplyHistoryMonitorWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val chained = inputData.getBoolean(KEY_CHAIN, false)
        // 与扫描 Worker 同口径：周期兜底只续链、不执行业务，避免与 5 分钟链式任务并发处理同一任务。
        if (!chained) {
            ensureChain(applicationContext)
            return Result.success()
        }
        try {
            val app = applicationContext as? NgaApp ?: return Result.success()
            val container = app.container
            val repo = container.replyHistoryRepository
            val api = container.topicReadApi
            val uid = container.accountRepository.cachedUid
            if (uid == null || uid <= 0L) return Result.success()

            val tasks = repo.listTasks().filter {
                it.type == ReplyHistoryTaskType.MONITOR &&
                    (it.status == ReplyHistoryTaskStatus.IN_PROCESS || it.status == ReplyHistoryTaskStatus.WAITING)
            }.sortedBy { it.id }

            tasks.forEachIndexed { index, task ->
                if (index > 0) delay(SCAN_PAGE_DELAY_MS)
                if (!ReplyHistoryTaskLease.tryAcquire(task.id)) {
                    repo.addLog(
                        taskId = task.id,
                        code = CODE_OK,
                        message = "同一任务正在执行，本轮跳过（防重复）",
                        page = task.currentPage,
                        result = ReplyHistoryLogResult.INFO,
                    )
                    return@forEachIndexed
                }
                try {
                    runMonitor(applicationContext, api, repo, task)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    repo.addLog(
                        taskId = task.id,
                        code = CODE_FAILURE,
                        message = "监控任务执行异常：${describeError(e)}",
                        page = task.currentPage,
                        result = ReplyHistoryLogResult.FAILED,
                    )
                } finally {
                    ReplyHistoryTaskLease.release(task.id)
                }
            }
            return Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            return Result.success()
        } finally {
            scheduleNextChain(applicationContext, REPLY_HISTORY_MONITOR_CHAIN_INTERVAL_SECONDS)
        }
    }

    private suspend fun runMonitor(
        context: Context,
        api: TopicReadApi,
        repo: ReplyHistoryRepository,
        task: ReplyHistoryTaskEntry,
    ) {
        if (task.status == ReplyHistoryTaskStatus.WAITING) {
            repo.updateTaskProgress(
                task.id,
                task.currentPage,
                task.totalPage,
                ReplyHistoryTaskStatus.IN_PROCESS,
            )
        }

        val lastFetch = fetchTopicPageWithRetry(
            api = api,
            repo = repo,
            taskId = task.id,
            topicId = task.topicId,
            pageArg = LAST_PAGE_PAGE_ARG,
            logPage = 0,
            pageLabel = "末页",
        )
        val lastPage = when (lastFetch) {
            is PageFetchResult.Failure -> {
                stopOnPageFailure(context, repo, task, "末页", task.currentPage, lastFetch)
                return
            }
            is PageFetchResult.Success -> lastFetch
        }
        val totalPages = totalPagesOf(lastPage.page)
        val fetchedTitle = lastPage.page.header?.subject?.trim().orEmpty()
        repo.updateTaskFetchedMeta(task.id, fetchedTitle, totalPages)
        val title = task.title.ifBlank { fetchedTitle }
        repo.recordAll(
            replyHistoryRecordsOf(
                topicId = task.topicId,
                topicTitle = title,
                posts = lastPage.page.posts,
                users = lastPage.page.users,
                now = System.currentTimeMillis(),
            ),
        )
        repo.addLog(
            task.id,
            CODE_OK,
            "第 $totalPages 页（末页），请求成功（${lastPage.page.posts.size} 楼）",
            page = totalPages,
            attempt = lastPage.attempts,
            result = ReplyHistoryLogResult.SUCCESS,
        )

        val previousPage = if (totalPages > 1) tailPages(totalPages, TAIL_PAGES).firstOrNull { it != totalPages } else null
        if (previousPage != null) {
            delay(SCAN_PAGE_DELAY_MS)
            val prevFetch = fetchTopicPageWithRetry(
                api = api,
                repo = repo,
                taskId = task.id,
                topicId = task.topicId,
                pageArg = previousPage.toString(),
                logPage = previousPage,
                pageLabel = "第 $previousPage 页",
            )
            when (prevFetch) {
                is PageFetchResult.Failure -> {
                    stopOnPageFailure(context, repo, task, "第 $previousPage 页", previousPage, prevFetch)
                    return
                }
                is PageFetchResult.Success -> {
                    repo.updateTaskFetchedMeta(
                        task.id,
                        prevFetch.page.header?.subject?.trim().orEmpty(),
                        totalPagesOf(prevFetch.page),
                    )
                    repo.recordAll(
                        replyHistoryRecordsOf(
                            topicId = task.topicId,
                            topicTitle = title,
                            posts = prevFetch.page.posts,
                            users = prevFetch.page.users,
                            now = System.currentTimeMillis(),
                        ),
                    )
                    repo.addLog(
                        task.id,
                        CODE_OK,
                        "第 $previousPage 页，请求成功（${prevFetch.page.posts.size} 楼）",
                        page = previousPage,
                        attempt = prevFetch.attempts,
                        result = ReplyHistoryLogResult.SUCCESS,
                    )
                }
            }
        }

        if (!repo.isTaskActive(task.id)) {
            repo.addLog(task.id, CODE_OK, "任务已暂停，保留当前进度", page = totalPages, result = ReplyHistoryLogResult.INFO)
            return
        }
        repo.updateTaskProgress(task.id, totalPages, totalPages, ReplyHistoryTaskStatus.IN_PROCESS)
    }

    private suspend fun stopOnPageFailure(
        context: Context,
        repo: ReplyHistoryRepository,
        task: ReplyHistoryTaskEntry,
        pageLabel: String,
        pageNumber: Int,
        fetch: PageFetchResult.Failure,
    ) {
        if (!repo.isTaskActive(task.id)) {
            repo.addLog(
                task.id,
                CODE_FAILURE,
                "$pageLabel 请求失败，但任务已暂停，保留当前状态：${describeError(fetch.error)}",
                page = pageNumber,
                attempt = fetch.attempts,
                result = ReplyHistoryLogResult.INFO,
            )
            return
        }
        repo.updateTaskProgress(
            task.id,
            pageNumber,
            maxOf(task.totalPage, pageNumber),
            ReplyHistoryTaskStatus.ERROR,
        )
        repo.addLog(
            task.id,
            CODE_FAILURE,
            "$pageLabel 重试 $REPLY_HISTORY_PAGE_MAX_RETRIES 次仍失败，任务已停止",
            page = pageNumber,
            attempt = fetch.attempts,
            result = ReplyHistoryLogResult.INFO,
        )
        ReplyHistoryNotifier.notifyFailure(
            context = context,
            taskTitle = task.title.ifBlank { "tid=${task.topicId}" },
            pageLabel = pageLabel,
            reason = describeError(fetch.error),
        )
    }

    companion object {
        private const val TAG_CHAIN = "reply-history-monitor-chain"
        private const val NAME_CHAIN = "reply-history-monitor-chain"
        private const val NAME_PERIODIC = "reply-history-monitor-periodic-15m"
        private const val KEY_CHAIN = "reply_history_monitor_chain"

        /** 应用启动时开启监控链 + 15 分钟周期兜底（常态开启，不受设置开关门控）。 */
        fun enqueue(context: Context) {
            // 旧版链用 tag 排队，这里清掉遗留的一次性任务，避免与新唯一链并行。
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG_CHAIN)
            enqueueUniqueChain(context, REPLY_HISTORY_CHAIN_START_DELAY_SECONDS, ExistingWorkPolicy.REPLACE)
            enqueuePeriodic(context)
        }

        /** 新增监控任务且当前没有在跑任务时立即触发一次监控。 */
        fun triggerNow(context: Context) {
            // 与扫描链同口径：追加而不是 REPLACE，避免取消旧链时新旧两轮同时抓到同一任务。
            enqueueUniqueChain(context.applicationContext, 0L, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        /** 本轮完成后续排下一轮（追加在唯一链尾，避免取消正在执行的自己）。 */
        private fun scheduleNextChain(context: Context, delaySeconds: Long) {
            enqueueUniqueChain(context.applicationContext, delaySeconds, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        /** 周期兜底的续链：链仍在时 KEEP 不重复排，链断了才补一条。 */
        private fun ensureChain(context: Context) {
            enqueueUniqueChain(
                context.applicationContext,
                REPLY_HISTORY_MONITOR_CHAIN_INTERVAL_SECONDS,
                ExistingWorkPolicy.KEEP,
            )
        }

        private fun enqueueUniqueChain(context: Context, delaySeconds: Long, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<ReplyHistoryMonitorWorker>()
                .setConstraints(replyHistoryNetworkConstraints)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_CHAIN to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME_CHAIN, policy, request)
        }

        private fun enqueuePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReplyHistoryMonitorWorker>(
                REPLY_HISTORY_PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setConstraints(replyHistoryNetworkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}