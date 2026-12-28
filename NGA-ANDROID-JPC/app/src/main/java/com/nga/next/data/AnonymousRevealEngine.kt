package com.nga.next.data

import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.TopicPage
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

/**
 * A20 匿名识破纯逻辑引擎（开发计划 §20.1 / §8.2 E4；口径照抄 web-vite `api/anonymousReveal.ts`）。
 *
 * 本类**不依赖 Android / Room**：取页走可注入的 [AnonymousRevealFetcher]，等待走可注入的
 * [sleeper]，时间走可注入的 [now]，便于 JVM 单测夹具重放。持久化由 Repository / ViewModel 负责。
 *
 * 判定三条件（[judgeReveal]）：
 * 1. 两侧 `__ROWS` 相等且 > 0（筛选视图总行数，不是全帖楼层数）；
 * 2. 两侧可见楼层号集合无交集（`lou` 是全帖绝对槽位，筛选视图不重排）；
 * 3. 并集数量 ≥ `__ROWS × 90%`。
 *
 * 节流与退避（照抄实测参数，调快会直接吃 2048 / 503）：相邻请求固定 [REQUEST_INTERVAL_MS]；
 * 命中 503 按 [COOLDOWN_STEPS] 阶梯退避，单页最多 [MAX_RATE_RETRY] 次；等待期间可被中止。
 * 不设用户页数上限：[MAX_PAGES] 只是兜底安全阀，避免异常分页把循环跑穿。
 */
object AnonymousRevealConfig {
    /** 相邻两次请求的最小间隔（毫秒）。 */
    const val REQUEST_INTERVAL_MS = 2000L

    /** 命中 503 后的退避阶梯（毫秒）。 */
    val COOLDOWN_STEPS = listOf(15_000L, 30_000L, 60_000L)

    /** 同一页因限流重试的最大次数。 */
    const val MAX_RATE_RETRY = 6

    /** 兜底页数安全阀（不是用户页数上限；正常按服务端总页数终止）。 */
    const val MAX_PAGES = 1000

    /** 100% 命中阈值（浮点容差，避免 1/3 类精确比较误判）。 */
    const val PERFECT_COVERAGE = 0.9999

    /** 达标覆盖率阈值（并集 ≥ __ROWS 的 90%）。 */
    const val COVERAGE_THRESHOLD = 0.9

    /** 扫描候选默认上限（web-vite `maxUsers` 默认 20；弹窗传入 30）。 */
    const val DEFAULT_MAX_USERS = 20
}

/** 识破被用户中止（UI 据此静默收尾，不当作错误展示）。 */
class RevealAbortedException : IllegalStateException("识破已中止")

/** 单页限流重试耗尽（503 持续不退）。 */
class RevealRateLimitException : RuntimeException("接口持续限流（503），已重试 ${AnonymousRevealConfig.MAX_RATE_RETRY} 次仍失败")

/**
 * 取页适配器：生产实现包 [TopicReadApi]，测试用假实现重放夹具。
 *
 * 两侧视图互斥使用：[fetchAuthor] 带 `authorid=<uid>`；[fetchAnonymous] 带
 * `pid=<匿名楼 pid>&opt=512`，不要同时给。
 */
interface AnonymousRevealFetcher {
    /** 只看作者视图第 [page] 页（1 起）。 */
    suspend fun fetchAuthor(tid: Long, uid: Long, page: Int): PageView

    /** 只看匿名视图第 [page] 页（1 起）。 */
    suspend fun fetchAnonymous(tid: Long, pid: Long, page: Int): PageView
}

/** 单页抓取结果（已归一到识破口径；生产由 [TopicPage] 映射）。 */
data class PageView(
    /** `__ROWS`：当前视图总行数（筛选视图下是筛选后总数）。 */
    val rows: Int,
    /** `__R__ROWS_PAGE`：筛选视图每页行数；<= 0 由调用方兜底 20。 */
    val rowsPage: Int,
    /** 服务端总页数（HTML 降级来自 `__PAGE[1]`）。 */
    val totalPages: Int,
    /** 本页可见楼层号 `lou`（升序去重）。 */
    val lous: List<Int>,
    /** 本页楼层 pid（仅展示 / 排查）。 */
    val pids: List<Long>,
    /** 视图内出现过的实名用户（uid → 用户名），供全主题扫描作候选。 */
    val users: Map<Long, String>,
    /** 响应来源：`json` / `html` / `unknown`。 */
    val source: String = "unknown",
)

/** 一个筛选视图抓完后的快照（两侧比对与持久化都消费这份）。 */
data class RevealViewSnapshot(
    /** 还原后的 `__ROWS`（单页用 `detail.rows`；多页用末页公式还原）。 */
    val rows: Int,
    val rowsPage: Int,
    val totalPages: Int,
    /** 可见楼层号（升序去重）。 */
    val lous: List<Int>,
    /** 楼层 pid（仅展示 / 排查）。 */
    val pids: List<Long>,
    /** 实际请求页数。 */
    val pages: Int,
    /** rows 是否由末页公式还原（true 表示原 JSON `__ROWS` 被截断 / 降级）。 */
    val rowsRecovered: Boolean,
    /** 视图内实名用户（uid → 用户名）。 */
    val users: Map<Long, String>,
)

/** 比对结论。 */
data class RevealVerdict(
    val matched: Boolean,
    /** 判定文案（可直接展示）。 */
    val reason: String,
    val author: RevealViewSnapshot,
    val anonymous: RevealViewSnapshot,
    /** 两侧都出现的楼层号（判定成立时为空）。 */
    val intersection: List<Int>,
    /** 并集楼层数。 */
    val unionCount: Int,
    /** 并集 / `__ROWS`，0~1。 */
    val coverage: Double,
)

/** 扫描命中的候选（实名用户 + 其比对结论）。 */
data class RevealCandidate(
    val uid: Long,
    val name: String,
    val result: RevealVerdict,
)

/** 全主题扫描汇总结果。 */
data class RevealScanResult(
    val anonymous: RevealViewSnapshot,
    val matched: List<RevealCandidate>,
    /** 实际已扫描候选数。 */
    val scanned: Int,
    /** 候选总数（匿名视图用户 + 额外上下文）。 */
    val candidates: Int,
    /** 是否因命中 100% 而提前停止。 */
    val stoppedOnPerfect: Boolean,
)

/**
 * 识破扫描编排器。
 *
 * @param fetcher 取页适配器
 * @param sleeper 节流 / 退避等待（测试可换成不挂时钟的空实现）
 * @param now 当前时间毫秒（节流间隔计算用）
 */
class AnonymousRevealEngine(
    private val fetcher: AnonymousRevealFetcher,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val aborted = AtomicBoolean(false)

    /** 上一次请求发起时间（模块级；识破任务串行调度，不会并发）。 */
    private var lastRequestAt = 0L

    /** 中止在途抓取（下一个检查点 / 等待结束后以 [RevealAbortedException] 退出）。 */
    fun abort() {
        aborted.set(true)
    }

    private fun checkAborted() {
        if (aborted.get()) throw RevealAbortedException()
    }

    private suspend fun wait(ms: Long) {
        checkAborted()
        sleeper(ms.coerceAtLeast(0L))
        checkAborted()
    }

    /**
     * 抓完一个筛选视图的所有页（口径同 web-vite `collectView`）。
     *
     * 筛选视图分页是「过滤后行的偏移」，与全帖页不对应；以服务端总页数为终止条件。
     * 可见行按 `lou` 去重，避免重复页虚增并集。
     *
     * @param startPage 续跑起始页（1 起；0 / 负值归一为 1）
     * @param initialLous 续跑已收集到的楼层号（与本页集合合并）
     * @param onProgress 每翻一页回传：阶段 / 当前页 / 总页数 / 累计楼层号
     */
    suspend fun collectView(
        label: String,
        tid: Long,
        authorid: Long? = null,
        anonymPid: Long? = null,
        startPage: Int = 1,
        initialLous: Set<Int> = emptySet(),
        onProgress: (phase: String, page: Int, totalPages: Int, lous: List<Int>) -> Unit = { _, _, _, _ -> },
        onWait: (text: String) -> Unit = {},
    ): RevealViewSnapshot {
        val louSet = mutableSetOf<Int>().apply { addAll(initialLous) }
        val pidSet = mutableSetOf<Long>()
        val users = mutableMapOf<Long, String>()
        val pageCounts = mutableMapOf<Int, Int>()
        var rows = 0
        var rowsPage = 20
        var pages = startPage - 1
        var totalPages = 1
        var hasHtml = false

        val firstPage = startPage.coerceAtLeast(1)
        try {
            for (page in firstPage..AnonymousRevealConfig.MAX_PAGES) {
                onProgress(
                    if (authorid != null) "author" else "anon",
                    page,
                    totalPages,
                    louSet.toList().sorted(),
                )
                val detail = fetchPaced(tid, page, authorid, anonymPid, onWait)
                rows = detail.rows
                rowsPage = detail.rowsPage.takeIf { it > 0 } ?: 20
                totalPages = maxOf(totalPages, detail.totalPages.coerceAtLeast(1))
                if (detail.source == "html") hasHtml = true
                detail.lous.forEach { if (it >= 0) louSet.add(it) }
                detail.pids.forEach { if (it > 0) pidSet.add(it) }
                detail.users.forEach { (uid, name) ->
                    if (uid > 0 && name.isNotBlank()) users[uid] = name
                }
                pageCounts[page] = detail.lous.size
                pages = page
                if (page >= totalPages) break
            }
        } catch (e: RevealAbortedException) {
            throw e
        } catch (e: RevealRateLimitException) {
            throw e
        } catch (e: Throwable) {
            throw IllegalStateException("${label}抓取失败：${e.message}", e)
        }

        // 单页主题直接用 detail.rows（HTML 降级已由 setDefault[11]+1 还原为全帖楼层数）；
        // 多页视图用服务端总页数 + 末页行数还原筛选后总数。
        val lastCount = pageCounts[totalPages] ?: 0
        val recovered = if (totalPages > 1 && pages >= totalPages) {
            maxOf(1, (totalPages - 1) * rowsPage + lastCount)
        } else {
            rows
        }

        return RevealViewSnapshot(
            rows = recovered,
            rowsPage = rowsPage,
            totalPages = totalPages,
            lous = louSet.toList().sorted(),
            pids = pidSet.toList(),
            pages = pages,
            rowsRecovered = hasHtml && recovered != rows,
            users = users,
        )
    }

    /**
     * 指定实名用户比对：抓两个视图 → 比对 → 返回结构化结果。
     * 顺序请求（不并发），相邻请求固定 2s，命中 503 指数退避；等待可中止。
     */
    suspend fun revealSingle(
        tid: Long,
        uid: Long,
        anonymPid: Long,
        authorStartPage: Int = 1,
        authorInitialLous: Set<Int> = emptySet(),
        anonStartPage: Int = 1,
        anonInitialLous: Set<Int> = emptySet(),
        onProgress: (phase: String, page: Int, totalPages: Int, lous: List<Int>) -> Unit = { _, _, _, _ -> },
        onWait: (text: String) -> Unit = {},
    ): RevealVerdict {
        require(tid > 0) { "无效的主题 ID" }
        require(uid > 0) { "请选择有效的实名用户 UID" }
        require(anonymPid > 0) { "缺少匿名楼层 pid" }

        val author = collectView(
            label = "只看作者",
            tid = tid,
            authorid = uid,
            startPage = authorStartPage,
            initialLous = authorInitialLous,
            onProgress = onProgress,
            onWait = onWait,
        )
        checkAborted()
        val anonymous = collectView(
            label = "只看匿名",
            tid = tid,
            anonymPid = anonymPid,
            startPage = anonStartPage,
            initialLous = anonInitialLous,
            onProgress = onProgress,
            onWait = onWait,
        )
        checkAborted()
        return judgeReveal(author, anonymous)
    }

    /**
     * 不指定用户：扫描本主题中出现过的实名用户。
     *
     * 候选来自「只看匿名」视图各页用户上下文（uid > 0），合并调用方传入的 [extraUsers]
     * （当前页上下文，避免匿名视图首屏未覆盖的用户被漏掉）；按用户名排序保证顺序稳定。
     *
     * **命中即停**：一旦某候选覆盖率达 100%（最强证据），立即停止后续扫描，只返回该候选；
     * 若全程无 100% 命中，才返回所有达标者（≥90%）。
     *
     * @param maxUsers 最多扫描候选数（下限 1）
     */
    suspend fun revealScan(
        tid: Long,
        anonymPid: Long,
        extraUsers: Map<Long, String> = emptyMap(),
        maxUsers: Int = AnonymousRevealConfig.DEFAULT_MAX_USERS,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
        onWait: (text: String) -> Unit = {},
    ): RevealScanResult {
        require(tid > 0) { "无效的主题 ID" }
        require(anonymPid > 0) { "缺少匿名楼层 pid" }

        val anonymous = collectView(
            label = "只看匿名",
            tid = tid,
            anonymPid = anonymPid,
            onWait = onWait,
        )
        val pool = linkedMapOf<Long, String>().apply {
            putAll(anonymous.users)
            putAll(extraUsers)
        }
        val all = pool.entries
            .map { (uid, name) -> CandidateInput(uid, name) }
            .filter { it.uid > 0 }
            .sortedBy { it.name }
        val targets = all.take(maxOf(1, maxUsers))

        val matched = mutableListOf<RevealCandidate>()
        var scanned = 0
        var stoppedOnPerfect = false
        for ((index, candidate) in targets.withIndex()) {
            checkAborted()
            scanned = index + 1
            onProgress(index, targets.size, candidate.name)
            val author = collectView(
                label = "只看作者",
                tid = tid,
                authorid = candidate.uid,
                onWait = onWait,
            )
            checkAborted()
            val result = judgeReveal(author, anonymous)
            if (result.matched) {
                matched += RevealCandidate(uid = candidate.uid, name = candidate.name, result = result)
                // 100% 命中即停：只保留最强证据，丢弃此前 90%~100% 的弱命中。
                if (result.coverage >= AnonymousRevealConfig.PERFECT_COVERAGE) {
                    matched.clear()
                    matched += RevealCandidate(uid = candidate.uid, name = candidate.name, result = result)
                    stoppedOnPerfect = true
                    break
                }
            }
        }
        onProgress(scanned, targets.size, "")

        return RevealScanResult(
            anonymous = anonymous,
            matched = matched,
            scanned = scanned,
            candidates = all.size,
            stoppedOnPerfect = stoppedOnPerfect,
        )
    }

    /** 带节流的取页：先等到距上次请求至少 2s，再取页；命中 503 按 15/30/60s 退避重试。 */
    private suspend fun fetchPaced(
        tid: Long,
        page: Int,
        authorid: Long?,
        anonymPid: Long?,
        onWait: (text: String) -> Unit,
    ): PageView {
        var retries = 0
        // 页间隔只在实际发起请求前等待一次：退避等待本身已远大于 2s 间隔，
        // 不应在每次重试后又叠加一次页间隔等待。
        val initialGap = AnonymousRevealConfig.REQUEST_INTERVAL_MS - (now() - lastRequestAt)
        if (initialGap > 0) {
            onWait("限流保护，${String.format("%.1f", initialGap / 1000.0)}s 后继续…")
            wait(initialGap)
        }
        while (true) {
            checkAborted()
            lastRequestAt = now()
            try {
                val detail = if (authorid != null) {
                    fetcher.fetchAuthor(tid, authorid, page)
                } else {
                    fetcher.fetchAnonymous(tid, anonymPid ?: 0L, page)
                }
                retries = 0
                return detail
            } catch (e: RevealRateLimitException) {
                if (retries >= AnonymousRevealConfig.MAX_RATE_RETRY) throw RevealRateLimitException()
                val backoff = AnonymousRevealConfig.COOLDOWN_STEPS[
                    minOf(retries, AnonymousRevealConfig.COOLDOWN_STEPS.size - 1),
                ]
                retries++
                onWait("命中限流，${String.format("%.0f", backoff / 1000.0)}s 后重试（第 $retries/${AnonymousRevealConfig.MAX_RATE_RETRY} 次）…")
                wait(backoff)
                // 退避后下一轮直接重试（间隔已由退避满足），刷新节流时间戳。
                lastRequestAt = now()
            }
        }
    }

    private data class CandidateInput(val uid: Long, val name: String)
}

/**
 * 按用户口径比对两侧数据；纯函数，便于单独验证判定边界。
 * 口径同 web-vite `judgeReveal`：行等且 >0、无交集、覆盖率 ≥ 90%，三条同时满足才命中。
 */
fun judgeReveal(author: RevealViewSnapshot, anonymous: RevealViewSnapshot): RevealVerdict {
    val authorSet = author.lous.toSet()
    val anonSet = anonymous.lous.toSet()
    val intersection = authorSet.filter { anonSet.contains(it) }.sorted()
    val union = authorSet + anonSet
    val rows = author.rows
    val coverage = if (rows > 0) union.size.toDouble() / rows else 0.0
    val rowsEqual = rows > 0 && author.rows == anonymous.rows
    val disjoint = intersection.isEmpty()
    val coverageOk = coverage >= AnonymousRevealConfig.COVERAGE_THRESHOLD
    val matched = rowsEqual && disjoint && coverageOk

    val reason = when {
        !rowsEqual -> "__ROWS 不一致（实名 ${author.rows} / 匿名 ${anonymous.rows}），无法判定"
        !disjoint -> "两侧可见楼层有 ${intersection.size} 个交集，楼层号不互补"
        !coverageOk -> "并集覆盖不足：${union.size}/${rows}（${String.format("%.1f", coverage * 100)}% < 90%）"
        else -> "判定为同一人：__ROWS 一致、楼层无交集、并集覆盖 ${String.format("%.1f", coverage * 100)}%"
    }

    return RevealVerdict(
        matched = matched,
        reason = reason,
        author = author,
        anonymous = anonymous,
        intersection = intersection,
        unionCount = union.size,
        coverage = coverage,
    )
}

/**
 * 生产取页适配器：包 [TopicReadApi]，把 [TopicPage] 映射成 [PageView]，
 * 并把 API 层 503（[NgaApiException.RateLimited]）转成引擎可识别的 [RevealRateLimitException]。
 *
 * 注意：Kotlin [TopicPage] 未导出服务端总页数（`__PAGE[1]`），这里按 `ceil(totalRows / rowsPage)`
 * 估算；末页公式还原 rows 的口径与 web-vite 一致。若后续模型补出总页数，优先用模型字段。
 */
class TopicReadAnonymousRevealFetcher(
    private val api: TopicReadApi,
) : AnonymousRevealFetcher {

    override suspend fun fetchAuthor(tid: Long, uid: Long, page: Int): PageView =
        fetch { api.readTopic(tid = tid, page = page.toString(), authorId = uid) }

    override suspend fun fetchAnonymous(tid: Long, pid: Long, page: Int): PageView =
        fetch { api.readTopic(tid = tid, page = page.toString(), anonymPid = pid) }

    private suspend fun fetch(block: suspend () -> TopicPage): PageView =
        try {
            block().toPageView()
        } catch (e: NgaApiException.RateLimited) {
            throw RevealRateLimitException()
        }

    private fun TopicPage.toPageView(): PageView {
        val lous = posts.mapNotNull { post -> post.lou.takeIf { it >= 0 } }
        val pids = posts.map { it.pid }
        val users = users.mapValues { entry -> entry.value.username }
        val totalPages = if (rowsPage > 0) {
            ceil(totalRows.toDouble() / rowsPage).toInt().coerceAtLeast(1)
        } else {
            1
        }
        return PageView(
            rows = totalRows,
            rowsPage = rowsPage,
            totalPages = totalPages,
            lous = lous,
            pids = pids,
            users = users,
            source = "unknown",
        )
    }
}
