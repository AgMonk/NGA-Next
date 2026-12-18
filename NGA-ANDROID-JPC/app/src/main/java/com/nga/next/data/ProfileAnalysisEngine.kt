package com.nga.next.data

import com.nga.next.database.ProfileReportPhase
import com.nga.next.database.ProfileReportStatus
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 一页作者检索结果（与具体接口模型解耦，便于假数据源重放）。
 *
 * @param items 本页发言记录
 * @param totalRows 接口返回的总条数（`__ROWS`）；回复检索无总数，为 null
 * @param totalPages 总页数（接口可给时填；未知为 null）
 * @param pageSize 本页声明容量（主题 35 / 回复 20）
 */
data class AuthorPage(
    val items: List<ActivityRecord>,
    val totalRows: Int? = null,
    val totalPages: Int? = null,
    val pageSize: Int = 35,
    /** `__T` 原始行数（含被模型丢弃的行）；为 0 才算真正翻到底。null = 接口未给。 */
    val rawRows: Int? = null,
)

/**
 * 作者发言抓取接口接缝。生产实现见 [UserApiProfileFetcher]；JVM 单测用假实现重放夹具。
 */
interface ProfileActivityFetcher {
    /** 主题阶段：`thread.php?authorid=<UID>&order_by=postdatedesc`（35 行/页，带 `__ROWS`）。 */
    suspend fun fetchTopics(uid: Long, page: Int): AuthorPage

    /** 回复阶段：`thread.php?authorid=<UID>&searchpost=1`（20 行/页，无 `__ROWS`）。 */
    suspend fun fetchReplies(uid: Long, page: Int): AuthorPage
}

/**
 * 画像分析任务配置（口径照抄 web-vite `stores/profileAnalysis.ts`）。
 *
 * @param intervalMillis 相邻两次请求的固定间隔（检索接口限流较紧，宁慢勿撞）
 * @param backoffMillis 命中限流后的退避阶梯（毫秒）
 * @param maxRetry 同一页因限流重试的最大次数；用尽任务置暂停，可继续重试当前页
 * @param maxPageTopics 主题阶段翻页安全阀（超出标「未完整」）
 * @param maxPageReplies 回复阶段翻页安全阀
 */
data class ProfileAnalysisConfig(
    val intervalMillis: Long = 2_000L,
    val backoffMillis: List<Long> = listOf(15_000L, 30_000L, 60_000L),
    val maxRetry: Int = 6,
    val maxPageTopics: Int = 200,
    val maxPageReplies: Int = 400,
) {
    /** 第 [retry] 次重试对应的退避时长（超出阶梯按最后一档）。 */
    fun backoffFor(retry: Int): Long =
        backoffMillis[minOf(retry - 1, backoffMillis.lastIndex).coerceAtLeast(0)]

    /**
     * 是否为限流 / 繁忙类错误：业务码 `2048` / `503`，或文案命中「服务器忙 / 频率限制 /
     * rate limit / 稍后重试」；HTTP 503 的 [NgaApiException.RateLimited] 同样算限流。
     */
    fun isBusyError(t: Throwable): Boolean {
        when (t) {
            is NgaApiException.RateLimited -> return true
            is NgaApiException.ApiError -> {
                if (t.code == 2048 || t.code == 503) return true
                if (BUSY_MESSAGE_REGEX.containsMatchIn(t.detail.orEmpty())) return true
            }
        }
        return BUSY_MESSAGE_REGEX.containsMatchIn(t.message.orEmpty())
    }

    companion object {
        private val BUSY_MESSAGE_REGEX = Regex(
            "2048|503|服务器忙|频率限制|rate limit|稍后重试",
            RegexOption.IGNORE_CASE,
        )
    }
}

/** 本页收集结果：[records] 累计记录（去重后），[duplicates] 本页被去重的条数。 */
internal data class CollectResult(
    val records: List<ActivityRecord>,
    val duplicates: Int,
)

/**
 * 去重主键：主题按 `tid`；回复记录在 [ActivityRecord] 上不单列楼层 pid，
 * 主键缺失时退回「fid + 时间 + 标题」指纹（与 web-vite `dedupKey` 兜底口径一致）。
 */
internal fun dedupKey(
    kind: ActivityKind,
    tid: Long,
    fid: Long,
    time: Long,
    subject: String,
): String {
    if (kind == ActivityKind.TOPIC && tid > 0L) return "t:$tid"
    val tag = if (kind == ActivityKind.TOPIC) "t" else "r"
    return "$tag:$fid:$time:$subject"
}

/** 取一页记录里最早发言时间（unix 秒）；无有效时间返回 0。 */
internal fun oldestTime(items: List<ActivityRecord>): Long =
    items.filter { it.time > 0L }.minOfOrNull { it.time } ?: 0L

/**
 * 收集一页记录：时间窗外的丢弃；页间重叠按主键去重；其余追加到累计记录。
 * 纯逻辑，不依赖 Android / 网络，供引擎与单测复用。
 */
internal fun collectPage(
    existing: List<ActivityRecord>,
    seen: MutableSet<String>,
    page: AuthorPage,
    rangeStart: Long,
    rangeEnd: Long,
    kind: ActivityKind,
): CollectResult {
    val records = existing.toMutableList()
    var duplicates = 0
    for (row in page.items) {
        if (row.time <= 0L || row.time < rangeStart || row.time > rangeEnd) continue
        val key = dedupKey(
            kind = kind,
            tid = row.tid,
            fid = row.fid,
            time = row.time,
            subject = row.subject,
        )
        if (!seen.add(key)) {
            duplicates++
            continue
        }
        records += row
    }
    return CollectResult(records = records, duplicates = duplicates)
}

/**
 * 画像分析运行态（内存 + 落库一致）。字段口径同 [ProfileReportRecord]，
 * 另带本轮已去重计数 [duplicates] 与限流重试计数（重试计数在循环内局部持有）。
 */
data class ProfileJobState(
    val reportId: Long,
    val uid: Long,
    val uname: String,
    val rangeStart: Long,
    val rangeEnd: Long,
    val status: String,
    val phase: String,
    val cursorPage: Int,
    val topicsPage: Int,
    val repliesPage: Int,
    val topicsTotal: Int?,
    val records: List<ActivityRecord>,
    val duplicates: Int,
    val truncated: Boolean,
    val createdAt: Long,
    val finishedAt: Long,
    val errorMessage: String?,
)

/**
 * 画像分析扫描编排（A21 / E5）。
 *
 * - 逐页推进：每页之间固定间隔 [ProfileAnalysisConfig.intervalMillis]；命中限流按阶梯退避，
 *   同一页重试用尽置 [ProfileReportStatus.PAUSED]，可点「继续」重试当前页；
 * - 支持从已有报告的 `phase` + `cursor_page` 续跑；每页进度落库；运行中可暂停置 paused；
 *   主题阶段完成进回复阶段；完成后置 done 并保存最终 records / stats；
 * - 抓取经 [ProfileActivityFetcher] 接缝；生产装配用低优先级客户端（单主机 1 并发），不与正常浏览抢连接池。
 *
 * @param onState 每落库一次进度回调一次最新状态（VM 据此刷新界面）
 * @param sleeper 等待接缝（退避 / 页间隔），测试可换成空实现
 * @param clock 时钟接缝（epoch 毫秒），测试可钉住
 */
class ProfileAnalysisEngine(
    private val fetcher: ProfileActivityFetcher,
    private val repo: ProfileAnalysisRepository,
    private val config: ProfileAnalysisConfig = ProfileAnalysisConfig(),
    private val onState: suspend (ProfileJobState) -> Unit = {},
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    private var cancelled = false

    /** 开新任务：建报告并进入扫描循环。返回报告 id。 */
    suspend fun start(uid: Long, uname: String, rangeStart: Long, rangeEnd: Long): Long {
        val now = clock()
        val state = ProfileJobState(
            reportId = 0L,
            uid = uid,
            uname = uname,
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            status = ProfileReportStatus.RUNNING,
            phase = ProfileReportPhase.TOPICS,
            cursorPage = 1,
            topicsPage = 1,
            repliesPage = 1,
            topicsTotal = null,
            records = emptyList(),
            duplicates = 0,
            truncated = false,
            createdAt = now,
            finishedAt = 0L,
            errorMessage = null,
        )
        val id = repo.upsert(state.toRecord())
        cancelled = false
        runLoop(state.copy(reportId = id))
        return id
    }

    /** 续跑已有报告：从落库的 phase / 游标继续当前页；清空错误文案。 */
    suspend fun resume(reportId: Long) {
        val record = repo.findById(reportId) ?: return
        cancelled = false
        val state = record.toJobState()
        runLoop(
            state.copy(
                status = ProfileReportStatus.RUNNING,
                errorMessage = null,
            ),
        )
    }

    /** 请求暂停：当前页处理完即落 paused；新一轮 start / resume 重置取消标志。 */
    fun pause() {
        cancelled = true
    }

    // ------------------------------------------------------------ 主循环

    private suspend fun runLoop(initial: ProfileJobState) {
        var state = initial
        val seen = LinkedHashSet(state.records.map { dedupKeyOf(it) })
        var retries = 0

        while (!cancelled && state.status == ProfileReportStatus.RUNNING) {
            val phase = state.phase
            val page = state.cursorPage
            val fetched = runCatching {
                if (phase == ProfileReportPhase.TOPICS) fetcher.fetchTopics(state.uid, page)
                else fetcher.fetchReplies(state.uid, page)
            }

            if (fetched.isFailure) {
                val t = fetched.exceptionOrNull()!!
                if (config.isBusyError(t)) {
                    retries++
                    if (retries > config.maxRetry) {
                        state = state.copy(
                            status = ProfileReportStatus.PAUSED,
                            errorMessage = "接口持续限流（2048/503），任务已暂停；稍后点「继续」重试当前页",
                        )
                        persist(state)
                        return
                    }
                    val backoff = config.backoffFor(retries)
                    persist(
                        state.copy(
                            errorMessage = "命中限流（2048/503），${backoff / 1_000}s 后重试第 $page 页（第 $retries/${config.maxRetry} 次）",
                        ),
                    )
                    sleeper(backoff)
                    continue
                }
                state = state.copy(
                    status = ProfileReportStatus.ERROR,
                    errorMessage = t.toReadableMessage("查询失败"),
                )
                persist(state)
                return
            }

            val result = fetched.getOrThrow()
            retries = 0

            val kind = if (phase == ProfileReportPhase.TOPICS) ActivityKind.TOPIC else ActivityKind.REPLY
            val collected = collectPage(state.records, seen, result, state.rangeStart, state.rangeEnd, kind)
            val topicsTotal = if (phase == ProfileReportPhase.TOPICS) result.totalRows ?: state.topicsTotal else state.topicsTotal
            val oldest = oldestTime(result.items)
            // 翻到底以空页 / `__T` 原始行数为 0 为准；`__ROWS` 总数不可靠（见 TopicListPage 注释），
            // 不参与「还有没有下一页」判定，只用于进度估算。
            val exhausted = result.items.isEmpty() ||
                (result.rawRows != null && result.rawRows == 0)
            val reachedOld = oldest > 0L && oldest < state.rangeStart

            state = state.copy(
                records = collected.records,
                duplicates = state.duplicates + collected.duplicates,
                topicsTotal = topicsTotal,
            )

            when (phase) {
                ProfileReportPhase.TOPICS -> {
                    when {
                        exhausted || reachedOld ->
                            state = state.copy(phase = ProfileReportPhase.REPLIES, cursorPage = 1, repliesPage = 1)
                        page >= config.maxPageTopics ->
                            state = state.copy(
                                truncated = true,
                                phase = ProfileReportPhase.REPLIES,
                                cursorPage = 1,
                                repliesPage = 1,
                            )
                        else ->
                            state = state.copy(cursorPage = page + 1, topicsPage = page + 1)
                    }
                }
                ProfileReportPhase.REPLIES -> {
                    when {
                        exhausted || reachedOld -> state = finish(state)
                        page >= config.maxPageReplies -> state = finish(state.copy(truncated = true))
                        else -> state = state.copy(cursorPage = page + 1, repliesPage = page + 1)
                    }
                }
                ProfileReportPhase.DONE -> return
            }

            persist(state)
            if (state.status == ProfileReportStatus.DONE) return
            sleeper(config.intervalMillis)
        }

        // 被外部取消：落 paused（保留已收集记录与游标，便于续跑）。
        if (cancelled && state.status == ProfileReportStatus.RUNNING) {
            persist(state.copy(status = ProfileReportStatus.PAUSED))
        }
    }

    private fun finish(state: ProfileJobState): ProfileJobState = state.copy(
        phase = ProfileReportPhase.DONE,
        status = ProfileReportStatus.DONE,
        finishedAt = clock(),
        errorMessage = null,
    )

    private suspend fun persist(state: ProfileJobState) {
        repo.upsert(state.toRecord())
        onState(state)
    }

    // ------------------------------------------------------------ 映射

    private fun dedupKeyOf(record: ActivityRecord): String = dedupKey(
        kind = record.kind,
        tid = record.tid,
        fid = record.fid,
        time = record.time,
        subject = record.subject,
    )

    private fun ProfileJobState.toRecord(): ProfileReportRecord = ProfileReportRecord(
        id = reportId,
        uid = uid,
        uname = uname,
        rangeStart = rangeStart,
        rangeEnd = rangeEnd,
        status = status,
        phase = phase,
        cursorPage = cursorPage,
        topicsPage = topicsPage,
        repliesPage = repliesPage,
        topicsTotal = topicsTotal,
        topicCount = records.count { it.kind == ActivityKind.TOPIC },
        replyCount = records.count { it.kind == ActivityKind.REPLY },
        records = records,
        truncated = truncated,
        errorMessage = errorMessage,
        createdAt = createdAt,
        updatedAt = clock(),
    )

    private fun ProfileReportRecord.toJobState(): ProfileJobState = ProfileJobState(
        reportId = id,
        uid = uid,
        uname = uname,
        rangeStart = rangeStart,
        rangeEnd = rangeEnd,
        status = status,
        phase = phase,
        cursorPage = cursorPage,
        topicsPage = topicsPage,
        repliesPage = repliesPage,
        topicsTotal = topicsTotal,
        records = records,
        duplicates = 0,
        truncated = truncated,
        createdAt = createdAt,
        finishedAt = if (status == ProfileReportStatus.DONE) updatedAt else 0L,
        errorMessage = errorMessage,
    )

    private fun Throwable.toReadableMessage(fallback: String): String {
        val detail = when (this) {
            is NgaApiException.ApiError -> detail?.stripCode()
            is NgaApiException.NoResult -> detail?.stripCode()
            else -> null
        }
        return detail?.takeIf { it.isNotBlank() } ?: message?.stripCode() ?: fallback
    }

    private fun String.stripCode(): String =
        Regex("""^\s*\d{1,4}[:：]""").replace(this, "").trim().ifBlank { this }
}

/**
 * 生产 Fetcher：转发 [UserApi]。
 *
 * - 主题：`userTopics`，记录 tid / fid / subject / postdate；
 * - 回复：`userReplies`，时间与楼层标识取命中回复 `__P`（`pid` / `postdate` / `tid` / `subject`），
 *   缺失回退主题行字段；回复阶段 `__ROWS` 缺失，totalRows 为 null。
 *
 * 装配说明：低优先级客户端由 AppContainer 用 `clients.lowPriority` 构造 [NgaClient] 后注入；
 * 引擎本身不持有 OkHttp，便于单测替换。
 */
class UserApiProfileFetcher(
    private val api: UserApi,
    private val forumNames: ProfileForumNameProvider = ProfileForumNameProvider.NONE,
) : ProfileActivityFetcher {

    override suspend fun fetchTopics(uid: Long, page: Int): AuthorPage {
        val list = api.userTopics(uid, page, null)
        return AuthorPage(
            items = list.items.map { it.toTopicRecord() }.withForumNames(),
            totalRows = list.totalRows,
            pageSize = list.rowsPage,
            rawRows = list.rawRowCount,
        )
    }

    override suspend fun fetchReplies(uid: Long, page: Int): AuthorPage {
        val list = api.userReplies(uid, page, null)
        return AuthorPage(
            items = list.items.map { it.toReplyRecord() }.withForumNames(),
            totalRows = null,
            pageSize = 20,
            rawRows = list.rawRowCount,
        )
    }

    /** 给本页每条记录解析并写入实际版面名（页内相同 fid 只解析一次）。 */
    private suspend fun List<ActivityRecord>.withForumNames(): List<ActivityRecord> {
        if (isEmpty()) return this
        val pageCache = HashMap<Long, String>()
        return map { record ->
            val known = pageCache[record.fid]
            if (known != null) {
                if (record.forumName == known) record else record.copy(forumName = known)
            } else {
                val own = record.forumName.takeIf { it.isNotBlank() }
                val name = own ?: runCatching { forumNames.nameOf(record.fid) }.getOrDefault("")
                pageCache[record.fid] = name
                if (record.forumName == name) record else record.copy(forumName = name)
            }
        }
    }

    private fun TopicSummary.toTopicRecord(): ActivityRecord = ActivityRecord(
        kind = ActivityKind.TOPIC,
        tid = tid,
        fid = fid,
        subject = displaySubject,
        time = postdate,
    )

    private fun TopicSummary.toReplyRecord(): ActivityRecord {
        val hit = hitReply as? JsonObject
        val time = hit?.long("postdate") ?: postdate
        val tid = hit?.long("tid") ?: this.tid
        val subject = hit?.text("subject")?.takeIf { it.isNotBlank() } ?: displaySubject
        return ActivityRecord(
            kind = ActivityKind.REPLY,
            tid = tid,
            fid = fid,
            subject = subject,
            time = time,
        )
    }

    private fun JsonObject.long(key: String): Long? =
        (get(key) as? JsonPrimitive)?.content?.toLongOrNull()

    private fun JsonObject.text(key: String): String? =
        (get(key) as? JsonPrimitive)?.content
}

/** 工厂：用给定 [NgaClient] 构造生产 Fetcher（AppContainer 传低优先级客户端实例）。 */
fun defaultProfileFetcher(
    client: NgaClient,
    forumNames: ProfileForumNameProvider = ProfileForumNameProvider.NONE,
): ProfileActivityFetcher = UserApiProfileFetcher(UserApi(client), forumNames)
