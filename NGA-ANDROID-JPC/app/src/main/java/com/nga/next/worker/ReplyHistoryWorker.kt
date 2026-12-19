package com.nga.next.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nga.next.app.NgaApp
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.data.replyHistoryRecordsOf
import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.model.TopicPage
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 回复历史扫描链式轮询间隔：扫描任务每 15 秒执行一次（对齐旧 App 的 DELAY_SECONDS = 15s）。 */
internal const val REPLY_HISTORY_SCANNER_CHAIN_INTERVAL_SECONDS: Long = 15L

/** 回复历史监控链式轮询间隔：监控任务每 5 分钟执行一次。 */
internal const val REPLY_HISTORY_MONITOR_CHAIN_INTERVAL_SECONDS: Long = 300L

/** 首次链式延迟（启动后略等再进行第一轮）。 */
internal const val REPLY_HISTORY_CHAIN_START_DELAY_SECONDS: Long = 10L

/** WorkManager 周期兜底最小间隔（分钟）；周期任务只做保底续链/检查。 */
internal const val REPLY_HISTORY_PERIODIC_INTERVAL_MINUTES: Long = 15L

/** 单页失败后最多重试次数（首试 + 5 次重试 = 最多 6 次尝试）。 */
internal const val REPLY_HISTORY_PAGE_MAX_RETRIES: Int = 5

/** 扫描/监控页间与重试间隔。 */
internal const val SCAN_PAGE_DELAY_MS: Long = 1_000L
internal const val RETRY_BASE_DELAY_MS: Long = 1_000L
internal const val RETRY_MAX_DELAY_MS: Long = 5_000L

internal val replyHistoryNetworkConstraints: Constraints = Constraints.Builder()
    .setRequiredNetworkType(NetworkType.CONNECTED)
    .build()

/** 读末页的页码参数（`read.php?page=e`）。 */
internal const val LAST_PAGE_PAGE_ARG: String = "e"

internal const val CODE_OK: Int = 200
internal const val CODE_NETWORK: Int = 401
internal const val CODE_FAILURE: Int = 400

internal fun totalPagesOf(page: TopicPage): Int {
    val rowsPage = page.rowsPage.coerceAtLeast(1)
    return ((page.totalRows.coerceAtLeast(0) + rowsPage - 1) / rowsPage).coerceAtLeast(1)
}

internal suspend fun ReplyHistoryRepository.isTaskActive(taskId: Long): Boolean =
    listTasks().firstOrNull { it.id == taskId }?.let {
        it.status == ReplyHistoryTaskStatus.IN_PROCESS || it.status == ReplyHistoryTaskStatus.WAITING
    } == true

internal sealed interface PageFetchResult {
    data class Success(val page: TopicPage, val attempts: Int) : PageFetchResult
    data class Failure(val error: Throwable, val code: Int, val attempts: Int) : PageFetchResult
}

/**
 * 取一页主题正文并做「单页重试 5 次」：
 * - 底层 `TopicReadApi.readTopic` 自带 JSON 截断退避重试 3 次 → HTML 降级解析；
 * - 这里在其外层对整页请求最多再重试 [REPLY_HISTORY_PAGE_MAX_RETRIES] 次（共最多 6 次尝试），
 *   每次失败写 RETRY 日志并记录 attempt / page；最终仍失败写 FAILED 日志并返回 [PageFetchResult.Failure]。
 * - 不自行解析响应：截断/残缺包由 API 抛 ParseError 后进入本重试流程，HTML 降级成功则按正常页使用。
 */
internal suspend fun fetchTopicPageWithRetry(
    api: TopicReadApi,
    repo: ReplyHistoryRepository,
    taskId: Long,
    topicId: Long,
    pageArg: String,
    logPage: Int,
    pageLabel: String,
    maxRetries: Int = REPLY_HISTORY_PAGE_MAX_RETRIES,
): PageFetchResult {
    val totalAttempts = maxRetries.coerceAtLeast(0) + 1
    var lastError: Throwable? = null
    var lastCode = CODE_FAILURE
    for (attempt in 1..totalAttempts) {
        try {
            val page = api.readTopic(tid = topicId, page = pageArg)
            return PageFetchResult.Success(page, attempt)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastError = e
            lastCode = errorCodeOf(e)
            val reason = describeError(e)
            if (attempt <= maxRetries) {
                repo.addLog(
                    taskId,
                    lastCode,
                    "$pageLabel 第 $attempt 次请求失败，准备第 ${attempt + 1} 次尝试：$reason",
                    page = logPage,
                    attempt = attempt,
                    result = ReplyHistoryLogResult.RETRY,
                )
                delay((RETRY_BASE_DELAY_MS * attempt).coerceAtMost(RETRY_MAX_DELAY_MS))
            } else {
                repo.addLog(
                    taskId,
                    lastCode,
                    "$pageLabel 第 $attempt 次请求失败（重试 $maxRetries 次后仍失败）：$reason",
                    page = logPage,
                    attempt = attempt,
                    result = ReplyHistoryLogResult.FAILED,
                )
            }
        }
    }
    return PageFetchResult.Failure(
        error = lastError ?: IllegalStateException("unknown"),
        code = lastCode,
        attempts = totalAttempts,
    )
}

/**
 * 回复历史扫描 Worker（SCANNER 任务链）：每次链式执行只取一个活跃 SCANNER 任务处理当前一页，
 * 推进页码并写结构化日志；完成后由 companion 在 finally 中续排下一条 15 秒延迟的一次性任务。
 */
class ReplyHistoryWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val chained = inputData.getBoolean(KEY_CHAIN, false)
        // 15 分钟周期兜底只负责「链断了就补一条」，自己不再执行业务：
        // 周期任务与链式任务是两条独立工作，若周期任务也扫任务，会与链式任务同时抓到同一条
        // 任务、同一页码，按同一参数各发一次请求、各写一条日志（同参数执行两次）。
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

            val task = repo.listTasks()
                .filter {
                    it.type == ReplyHistoryTaskType.SCANNER &&
                        (it.status == ReplyHistoryTaskStatus.IN_PROCESS || it.status == ReplyHistoryTaskStatus.WAITING)
                }
                .sortedWith(
                    compareBy<ReplyHistoryTaskEntry>(
                        { if (it.status == ReplyHistoryTaskStatus.IN_PROCESS) 0 else 1 },
                        { it.id },
                    ),
                )
                .firstOrNull() ?: return Result.success()

            if (!ReplyHistoryTaskLease.tryAcquire(task.id)) {
                // 同一条任务已被另一轮执行（周期兜底 / 被 REPLACE 打断但尚未收尾的上一轮）：
                // 本轮跳过，页码交给持有者推进。不跳过就会按同一页码并发请求、写出两条同参数日志。
                repo.addLog(
                    taskId = task.id,
                    code = CODE_OK,
                    message = "同一任务正在执行，本轮跳过（防重复）",
                    page = task.currentPage,
                    result = ReplyHistoryLogResult.INFO,
                )
                return Result.success()
            }
            try {
                runScanner(applicationContext, api, repo, task)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 取消不是失败：不要把取消写成「任务执行异常」，也不要吞掉取消信号
                throw e
            } catch (e: Throwable) {
                repo.addLog(
                    taskId = task.id,
                    code = CODE_FAILURE,
                    message = "任务执行异常：${describeError(e)}",
                    page = task.currentPage,
                    result = ReplyHistoryLogResult.FAILED,
                )
            } finally {
                ReplyHistoryTaskLease.release(task.id)
            }
            return Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            return Result.success()
        } finally {
            scheduleNextChain(applicationContext, REPLY_HISTORY_SCANNER_CHAIN_INTERVAL_SECONDS)
        }
    }

    private suspend fun runScanner(
        context: Context,
        api: TopicReadApi,
        repo: ReplyHistoryRepository,
        task: ReplyHistoryTaskEntry,
    ) {
        val from = task.startPage.coerceAtLeast(1)
        var current = if (task.currentPage > 0) task.currentPage else from
        val endPage = task.endPage
        if (endPage > 0 && current > endPage) {
            repo.updateTaskProgress(task.id, current, task.totalPage, ReplyHistoryTaskStatus.COMPLETED)
            repo.addLog(task.id, CODE_OK, "当前页 $current 已超过结束页 $endPage，任务已完成", page = current, result = ReplyHistoryLogResult.INFO)
            return
        }
        if (task.status == ReplyHistoryTaskStatus.WAITING) {
            repo.updateTaskProgress(
                task.id,
                current,
                task.totalPage,
                ReplyHistoryTaskStatus.IN_PROCESS,
            )
        }
        val fetch = fetchTopicPageWithRetry(
            api = api,
            repo = repo,
            taskId = task.id,
            topicId = task.topicId,
            pageArg = current.toString(),
            logPage = current,
            pageLabel = "第 $current 页",
        )
        when (fetch) {
            is PageFetchResult.Failure -> {
                val active = repo.isTaskActive(task.id)
                if (active) {
                    repo.updateTaskProgress(task.id, current, task.totalPage, ReplyHistoryTaskStatus.ERROR)
                    repo.addLog(
                        task.id,
                        CODE_FAILURE,
                        "第 $current 页重试 $REPLY_HISTORY_PAGE_MAX_RETRIES 次仍失败，任务已停止",
                        page = current,
                        attempt = fetch.attempts,
                        result = ReplyHistoryLogResult.INFO,
                    )
                    ReplyHistoryNotifier.notifyFailure(
                        context = context,
                        taskTitle = task.title.ifBlank { "tid=${task.topicId}" },
                        pageLabel = "第 $current 页",
                        reason = describeError(fetch.error),
                    )
                } else {
                    repo.addLog(task.id, CODE_FAILURE, "任务已暂停，保留当前进度", page = current, result = ReplyHistoryLogResult.INFO)
                }
            }

            is PageFetchResult.Success -> {
                val page = fetch.page
                val totalPages = totalPagesOf(page)
                val fetchedTitle = page.header?.subject?.trim().orEmpty()
                // 每次查询成功后立刻反写任务标题（空时）与当前最大页数，暂停/失败前的查询也不丢。
                repo.updateTaskFetchedMeta(task.id, fetchedTitle, totalPages)
                val title = task.title.ifBlank { fetchedTitle }
                repo.recordAll(
                    replyHistoryRecordsOf(
                        topicId = task.topicId,
                        topicTitle = title,
                        posts = page.posts,
                        users = page.users,
                        now = System.currentTimeMillis(),
                    ),
                )
                repo.addLog(
                    task.id,
                    CODE_OK,
                    "第 $current 页，请求成功（共 ${page.posts.size} 楼，总 $totalPages 页）",
                    page = current,
                    attempt = fetch.attempts,
                    result = ReplyHistoryLogResult.SUCCESS,
                )
                if (!repo.isTaskActive(task.id)) {
                    repo.addLog(task.id, CODE_OK, "任务已暂停，保留当前进度", page = current, result = ReplyHistoryLogResult.INFO)
                    return
                }
                val effectiveEnd = if (endPage > 0) minOf(endPage, totalPages) else totalPages
                val completed = current >= effectiveEnd || current >= totalPages
                val next = if (completed) current else current + 1
                repo.updateTaskProgress(
                    task.id,
                    next,
                    totalPages,
                    if (completed) ReplyHistoryTaskStatus.COMPLETED else ReplyHistoryTaskStatus.IN_PROCESS,
                )
                if (completed) {
                    repo.addLog(
                        task.id,
                        CODE_OK,
                        "任务已完成（第 $current 页 / 共 $totalPages 页）",
                        page = current,
                        result = ReplyHistoryLogResult.INFO,
                    )
                }
            }
        }
    }

    companion object {
        /** 旧版周期/手动任务名：启动新链时清掉，避免重复执行。 */
        private const val LEGACY_NAME_PERIODIC = "reply-history-scan"
        private const val LEGACY_NAME_ONCE = "reply-history-scan-once"

        private const val TAG_CHAIN = "reply-history-scanner-chain"
        private const val NAME_CHAIN = "reply-history-scanner-chain"
        private const val NAME_PERIODIC = "reply-history-scanner-periodic-15m"
        private const val KEY_CHAIN = "reply_history_chain"

        /** 应用启动时开启扫描链 + 15 分钟周期兜底（常态开启，不受设置开关门控）。 */
        fun enqueue(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(LEGACY_NAME_PERIODIC)
            manager.cancelUniqueWork(LEGACY_NAME_ONCE)
            // 旧版链用 tag 排队，这里清掉遗留的一次性任务，避免与新唯一链并行。
            manager.cancelAllWorkByTag(TAG_CHAIN)
            enqueueUniqueChain(context, REPLY_HISTORY_CHAIN_START_DELAY_SECONDS, ExistingWorkPolicy.REPLACE)
            enqueuePeriodic(context)
        }

        /** 新增扫描任务且当前没有在跑任务时立即触发一次扫描。 */
        fun triggerNow(context: Context) {
            // 追加到唯一链尾而不是 REPLACE：REPLACE 的取消是异步的，旧 Worker 可能正卡在
            // 请求里，新 Worker 同时起步就会按同一任务、同一页码并发执行（同参数两次）。
            // 追加不打断当前轮，链空闲（或只剩一条 15 秒延迟任务）时最多等一个轮询间隔。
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
                REPLY_HISTORY_SCANNER_CHAIN_INTERVAL_SECONDS,
                ExistingWorkPolicy.KEEP,
            )
        }

        private fun enqueueUniqueChain(context: Context, delaySeconds: Long, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<ReplyHistoryWorker>()
                .setConstraints(replyHistoryNetworkConstraints)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_CHAIN to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME_CHAIN, policy, request)
        }

        private fun enqueuePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReplyHistoryWorker>(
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

/** 把异常压成一行适合写入日志/通知的文案（含截断降级 ParseError 的 stage 信息）。 */
internal fun describeError(e: Throwable): String {
    val message = e.localizedMessage?.takeIf { it.isNotBlank() }
    return if (message != null) "${e.javaClass.simpleName}: $message" else e.javaClass.simpleName
}

internal fun errorCodeOf(e: Throwable): Int = if (e is IOException) CODE_NETWORK else CODE_FAILURE