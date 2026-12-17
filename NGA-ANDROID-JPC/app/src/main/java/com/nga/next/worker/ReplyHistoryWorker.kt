package com.nga.next.worker

import android.content.Context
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
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.data.limitScanObjects
import com.nga.next.data.replyHistoryRecordsOf
import com.nga.next.data.tailPages
import com.nga.next.mmkv.SettingsStore
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.model.TopicPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A09 / B1.6 回复历史自动扫描监控 Worker。
 *
 * 约束口径（硬性）：
 * - **默认关**：后台周期任务读 [SettingsStore.replyHistoryAutoScan]，关闭时直接 `Result.success()`；
 *   手动「立即扫描」（[scanOnce]，inputData `manual=true`）不受开关影响；
 * - **间隔 ≥ 30min**：周期任务 [MIN_INTERVAL_MINUTES]，unique work `reply-history-scan` + KEEP；
 * - **≤ 5 对象**：每次扫描最多处理 [MAX_SCAN_OBJECTS] 个对象（任务目标主题 + 观察主题去重后的前 N 个），
 *   超出跳过并写日志；
 * - **末 2 页**：MONITOR 任务与观察主题只扫最后 [TAIL_PAGES] 页；SCANNER 任务扫 startPage..endPage，
 *   超出末页即止；
 * - **联网**：约束 [NetworkType.CONNECTED]；异常收尾为 `Result.success()`（对齐 [NoticeNotifyWorker]
 *   不 retry 口径），失败 / 成功都写 `reply_history_task_log`。
 *
 * 依赖从 `(applicationContext as? NgaApp)?.container` 取：`topicReadApi`、`replyHistoryRepository`、
 * `accountRepository.cachedUid`；容器不可用直接成功收尾。
 *
 * 遗留：用户维度的定向扫描（`UserApi.userReplies` 取最近一页回复）本期未接入——观察用户表由已记录
 * 回复的作者自动归集（见 `ReplyHistoryRepository.syncObservations`），专用用户扫描留后续分包。
 */
class ReplyHistoryWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        if (!manual && !SettingsStore.replyHistoryAutoScan) return Result.success()

        val app = applicationContext as? NgaApp ?: return Result.success()
        val container = app.container
        val repo = container.replyHistoryRepository
        val api = container.topicReadApi
        val uid = container.accountRepository.cachedUid
        if (uid == null || uid <= 0L) return Result.success()

        return runCatching {
            val activeTasks = repo.listTasks().filter {
                it.status == ReplyHistoryTaskStatus.IN_PROCESS ||
                    it.status == ReplyHistoryTaskStatus.WAITING
            }
            val observedTopics = repo.observeTopics().first().map { it.topicId }
            val targets = (activeTasks.map { it.topicId } + observedTopics).distinct()
            val limited = limitScanObjects(targets, MAX_SCAN_OBJECTS)
            val skipped = targets.size - limited.size
            if (skipped > 0) {
                repo.addLog(0L, 200, "超过 $MAX_SCAN_OBJECTS 个扫描对象，本次跳过 $skipped 个")
            }

            val taskByTopic = activeTasks.associateBy { it.topicId }
            limited.forEachIndexed { index, topicId ->
                if (index > 0) delay(SCAN_PAGE_DELAY_MS)
                val task = taskByTopic[topicId]
                runCatching {
                    if (task != null) runTask(api, repo, task) else scanObservedTopic(api, repo, topicId)
                }.onFailure { e ->
                    val code = if (e is IOException) CODE_NETWORK else CODE_FAILURE
                    repo.addLog(task?.id ?: 0L, code, "第 ${currentPageOf(task)} 页，请求失败：${e.javaClass.simpleName}: ${e.localizedMessage}")
                    if (task != null) {
                        repo.updateTaskProgress(
                            task.id,
                            task.currentPage,
                            task.totalPage,
                            ReplyHistoryTaskStatus.ERROR,
                        )
                    }
                }
            }
            Result.success()
        }.getOrElse { Result.success() }
    }

    /** SCANNER 扫起止页 / MONITOR 扫末两页。 */
    private suspend fun runTask(api: TopicReadApi, repo: ReplyHistoryRepository, task: ReplyHistoryTaskEntry) {
        when (task.type) {
            com.nga.next.database.ReplyHistoryTaskType.SCANNER -> runScanner(api, repo, task)
            com.nga.next.database.ReplyHistoryTaskType.MONITOR -> runMonitor(api, repo, task)
        }
    }

    /** SCANNER：从 startPage 翻到 endPage（或末页），逐页落库并推进进度。 */
    private suspend fun runScanner(api: TopicReadApi, repo: ReplyHistoryRepository, task: ReplyHistoryTaskEntry) {
        val from = task.startPage.coerceAtLeast(1)
        val to = task.endPage.coerceAtLeast(from)
        var current = if (task.currentPage > 0) task.currentPage else from
        var totalPages = task.totalPage.coerceAtLeast(1)

        while (current <= to) {
            if (current > from) delay(SCAN_PAGE_DELAY_MS)
            val page = api.readTopic(task.topicId, current.toString())
            totalPages = totalPagesOf(page).coerceAtLeast(totalPages)
            val title = task.title.ifBlank { page.header?.subject.orEmpty() }
            repo.recordAll(
                replyHistoryRecordsOf(
                    topicId = task.topicId,
                    topicTitle = title,
                    posts = page.posts,
                    users = page.users,
                    now = System.currentTimeMillis(),
                ),
            )
            val completed = current >= to || current >= totalPages
            val next = if (completed) current else current + 1
            repo.updateTaskProgress(
                task.id,
                next,
                totalPages,
                if (completed) ReplyHistoryTaskStatus.COMPLETED else ReplyHistoryTaskStatus.IN_PROCESS,
            )
            repo.addLog(task.id, CODE_OK, "第 $current 页，请求成功${if (completed) "，任务已完成" else ""}")
            if (completed) break
            current = next
        }
    }

    /** MONITOR：先取末页确定总页数，再扫末 [TAIL_PAGES] 页。 */
    private suspend fun runMonitor(api: TopicReadApi, repo: ReplyHistoryRepository, task: ReplyHistoryTaskEntry) {
        val first = api.readTopic(task.topicId, LAST_PAGE_PAGE_ARG)
        val totalPages = totalPagesOf(first)
        val pages = tailPages(totalPages, TAIL_PAGES)
        val title = task.title.ifBlank { first.header?.subject.orEmpty() }
        repo.recordAll(
            replyHistoryRecordsOf(
                topicId = task.topicId,
                topicTitle = title,
                posts = first.posts,
                users = first.users,
                now = System.currentTimeMillis(),
            ),
        )
        pages.filter { it != totalPages }.forEach { p ->
            delay(SCAN_PAGE_DELAY_MS)
            val page = api.readTopic(task.topicId, p.toString())
            repo.recordAll(
                replyHistoryRecordsOf(
                    topicId = task.topicId,
                    topicTitle = task.title,
                    posts = page.posts,
                    users = page.users,
                    now = System.currentTimeMillis(),
                ),
            )
        }
        repo.updateTaskProgress(task.id, totalPages, totalPages, ReplyHistoryTaskStatus.IN_PROCESS)
        repo.addLog(task.id, CODE_OK, "监控第 ${pages.joinToString("/")} 页，请求成功")
    }

    /** 观察主题：同 MONITOR 口径扫末两页。 */
    private suspend fun scanObservedTopic(api: TopicReadApi, repo: ReplyHistoryRepository, topicId: Long) {
        val first = api.readTopic(topicId, LAST_PAGE_PAGE_ARG)
        val totalPages = totalPagesOf(first)
        val pages = tailPages(totalPages, TAIL_PAGES)
        val title = first.header?.subject.orEmpty()
        repo.recordAll(
            replyHistoryRecordsOf(
                topicId = topicId,
                topicTitle = title,
                posts = first.posts,
                users = first.users,
                now = System.currentTimeMillis(),
            ),
        )
        pages.filter { it != totalPages }.forEach { p ->
            delay(SCAN_PAGE_DELAY_MS)
            val page = api.readTopic(topicId, p.toString())
            repo.recordAll(
                replyHistoryRecordsOf(
                    topicId = topicId,
                    topicTitle = title,
                    posts = page.posts,
                    users = page.users,
                    now = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun totalPagesOf(page: TopicPage): Int {
        val rowsPage = page.rowsPage.coerceAtLeast(1)
        return ((page.totalRows.coerceAtLeast(0) + rowsPage - 1) / rowsPage).coerceAtLeast(1)
    }

    private fun currentPageOf(task: ReplyHistoryTaskEntry?): Int = task?.currentPage ?: 0

    companion object {
        /** 周期任务 unique work 名。 */
        const val WORK_NAME: String = "reply-history-scan"

        /** 手动一次性扫描 unique work 名。 */
        const val WORK_NAME_ONCE: String = "reply-history-scan-once"

        /** 周期扫描最小间隔（分钟）。 */
        const val MIN_INTERVAL_MINUTES: Int = 30

        /** 单次扫描最多处理的对象数。 */
        const val MAX_SCAN_OBJECTS: Int = 5

        /** 主题监控保留的末页数。 */
        const val TAIL_PAGES: Int = 2

        /** inputData key：true = 手动一次性扫描（不受自动开关门控）。 */
        private const val KEY_MANUAL: String = "manual"

        /** 翻页 / 对象间隔，规避限流。 */
        private const val SCAN_PAGE_DELAY_MS: Long = 1_000L

        /** 读末页的页码参数（`read.php?page=e`）。 */
        private const val LAST_PAGE_PAGE_ARG: String = "e"

        private const val CODE_OK: Int = 200
        private const val CODE_NETWORK: Int = 401
        private const val CODE_FAILURE: Int = 400

        private val networkConstraints: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** 应用启动时挂周期任务：KEEP 保证只有一份周期任务；是否真扫由 Worker 内读开关门控。 */
        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReplyHistoryWorker>(MIN_INTERVAL_MINUTES.toLong(), TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** 手动「立即扫描」：一次性任务，不受自动扫描开关门控。 */
        fun scanOnce(context: Context) {
            val request = OneTimeWorkRequestBuilder<ReplyHistoryWorker>()
                .setConstraints(networkConstraints)
                .setInputData(androidx.work.Data.Builder().putBoolean(KEY_MANUAL, true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME_ONCE,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
