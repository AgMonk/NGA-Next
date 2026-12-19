package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.app.AppContainer
import com.nga.next.data.AnonymousRevealEngine
import com.nga.next.data.AnonymousRevealFetcher
import com.nga.next.data.AnonymousRevealRepository
import com.nga.next.data.RevealCandidate
import com.nga.next.data.RevealRecord
import com.nga.next.data.RevealVerdict
import com.nga.next.data.RevealViewSnapshot
import com.nga.next.data.RevealAbortedException
import com.nga.next.data.TopicReadAnonymousRevealFetcher
import com.nga.next.data.judgeReveal
import com.nga.next.database.RevealPhase
import com.nga.next.database.RevealStatus
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.core.NgaClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 扫描候选（当前页用户上下文，供单独比对 / 全主题扫描）。 */
data class RevealCandidateInput(
    val uid: Long,
    val name: String,
)

/**
 * 匿名识破页状态（A20 / §20.1）。
 *
 * @param tid 主题 tid；`tid <= 0` 时为纯历史模式（只展示全部历史报告）
 * @param anonymPid 匿名楼 pid（`opt=512` 视图入口锚点）
 * @param anonymName 匿名展示名（换算后的中文匿名名，缺失回空串）
 * @param anonymLou 匿名楼楼层号 `lou`；取不到为 0
 * @param defaultUid 主题作者 uid：打开时预填，方便先验证最常见的情形
 * @param candidates 当前页用户上下文候选
 * @param running 是否正在抓取 / 比对
 * @param phase 当前阶段（`author` / `anon` / `compare`）
 * @param page 当前阶段已抓到的最后一页
 * @param totalPages 服务端总页数
 * @param scanDone 扫描已比对候选数
 * @param scanTotal 扫描候选总数
 * @param scanName 当前比对候选名
 * @param waitText 节流 / 退避等待文案
 * @param verdict 单独比对结论
 * @param matches 全主题扫描命中候选
 * @param scanInfo 扫描汇总文案
 * @param history 历史报告列表（按创建时间倒序）
 * @param message 一次性提示文案；null = 无
 * @param abortedHint 中止提示文案；null = 无
 * @param error 可读错误文案；null = 无
 * @param hasResumable 是否存在未完成记录（可续跑）
 * @param historyOnly 是否纯历史模式（tid <= 0）
 */
data class AnonymousRevealUiState(
    val tid: Long,
    val anonymPid: Long,
    val anonymName: String,
    val anonymLou: Int,
    val defaultUid: Long,
    val candidates: List<RevealCandidateInput>,
    val running: Boolean = false,
    val phase: String = "",
    val page: Int = 0,
    val totalPages: Int = 0,
    val scanDone: Int = 0,
    val scanTotal: Int = 0,
    val scanName: String = "",
    val waitText: String = "",
    val verdict: RevealVerdict? = null,
    val matches: List<RevealCandidate> = emptyList(),
    val scanInfo: String = "",
    val history: List<RevealRecord> = emptyList(),
    val message: String? = null,
    val abortedHint: String? = null,
    val error: String? = null,
    val hasResumable: Boolean = false,
    val historyOnly: Boolean = false,
)

/**
 * 匿名识破 VM：本地仓库历史 + 单用户比对 + 全主题扫描 + 断点续跑 + 中止 / 重试 / 删除。
 *
 * 所有仓库 / 抓取异常在 VM 内吞成可读文案落到 [AnonymousRevealUiState.error]，不向上抛；
 * 中止单独落 [AnonymousRevealUiState.abortedHint]，不当作错误展示。
 *
 * 生产请求走独立低优先级 OkHttpClient（`maxRequestsPerHost = 1`），不与正常浏览抢连接池
 * （§8.2 共同约束 / D38）。
 */
class AnonymousRevealViewModel(
    private val tid: Long,
    private val anonymPid: Long,
    private val anonymName: String,
    private val anonymLou: Int,
    private val defaultUid: Long,
    private val candidates: List<RevealCandidateInput>,
    private val repository: AnonymousRevealRepository,
    private val fetcher: AnonymousRevealFetcher,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
    private val engineFactory: (
        AnonymousRevealFetcher,
        suspend (Long) -> Unit,
        () -> Long,
    ) -> AnonymousRevealEngine = ::AnonymousRevealEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AnonymousRevealUiState(
            tid = tid,
            anonymPid = anonymPid,
            anonymName = anonymName,
            anonymLou = anonymLou,
            defaultUid = defaultUid,
            candidates = candidates,
            historyOnly = tid <= 0,
        ),
    )
    val uiState: StateFlow<AnonymousRevealUiState> = _uiState.asStateFlow()

    private var engine: AnonymousRevealEngine? = null
    private var runningJob: Job? = null

    // 抓取中途的快照，供中止 / 失败时落库保留续跑进度。
    private var lastAuthor: RevealViewSnapshot? = null
    private var lastAnon: RevealViewSnapshot? = null
    private var currentPhase: RevealPhase = RevealPhase.ANON
    private var currentPage: Int = 0
    private var currentTotalPages: Int = 1

    // 最近一次单用户比对目标，供「重试」接着跑。
    private var lastUid: Long = 0L
    private var lastName: String = ""

    /** 当前任务对应的已落库记录 id（续跑时继承，避免同一次任务落成多条记录）。 */
    private var currentRecordId: Long = 0L

    init {
        loadHistory()
    }

    /** 重新从本地库加载历史报告。 */
    fun loadHistory() {
        viewModelScope.launch {
            runCatching { repository.listHistory() }
                .onSuccess { history ->
                    _uiState.update {
                        it.copy(
                            history = history,
                            hasResumable = history.any { record -> record.status != RevealStatus.DONE },
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(message = it.message ?: error.userMessage("加载识破记录失败")) }
                }
        }
    }

    /** 跑前提醒文案（页面弹确认框；用户确认后再开始比对 / 扫描）。 */
    fun revealReminder(): String =
        "这是一次长任务：将依次抓取「只看作者」与「只看匿名」视图的全部楼层，每个请求间隔 2 秒，" +
            "遇到限流会按 15 / 30 / 60 秒退避重试。主题越大耗时越久，期间可随时中止，" +
            "未完成的进度会保留以便续跑。请不要同时刷帖。"

    /** 选择 / 输入实名 UID 单独比对；`uid <= 0` 不落库、不发请求。 */
    fun startSingle(uid: Long, name: String?) {
        if (_uiState.value.running) return
        if (uid <= 0) {
            _uiState.update { it.copy(message = "请选择或输入有效的实名用户 UID；留空可改为扫描全主题用户") }
            return
        }
        runSingle(uid = uid, name = name?.trim().orEmpty(), resumeRecord = null)
    }

    /** 留空扫描全主题候选：覆盖率 100% 命中即停，否则列出全部达标者。 */
    fun startScan() {
        if (_uiState.value.running) return
        runScan(resumeRecord = null)
    }

    /** 从历史记录续跑：已完成记录直接回看结论；未完成记录按阶段 / 光标接着跑。 */
    fun resume(id: Long) {
        if (_uiState.value.running) return
        viewModelScope.launch {
            val record = repository.findById(id)
            if (record == null) {
                _uiState.update { it.copy(message = "记录不存在或已删除") }
                return@launch
            }
            if (record.status == RevealStatus.DONE) {
                val verdict = reconstructVerdict(record)
                _uiState.update {
                    it.copy(
                        verdict = verdict,
                        matches = emptyList(),
                        scanInfo = "",
                        error = null,
                        abortedHint = null,
                    )
                }
                return@launch
            }
            if (record.targetUid > 0) {
                runSingle(record.targetUid, record.targetName, resumeRecord = record)
            } else {
                runScan(resumeRecord = record)
            }
        }
    }

    /** 中止在途抓取：当前请求在检查点退出后落 `aborted`，保留光标可续跑。 */
    fun abort() {
        engine?.abort()
        _uiState.update { it.copy(waitText = "正在中止…") }
    }

    /** 重试最近一次任务（单用户比对或全主题扫描）。 */
    fun retry() {
        if (_uiState.value.running) return
        if (lastUid > 0) {
            startSingle(lastUid, lastName)
        } else {
            startScan()
        }
    }

    /** 单条删除历史报告；成功后刷新列表。 */
    fun deleteRecord(id: Long) {
        viewModelScope.launch {
            runCatching { repository.delete(id) }
                .onSuccess { loadHistory() }
                .onFailure { error ->
                    _uiState.update { it.copy(message = it.message ?: error.userMessage("删除识破记录失败")) }
                }
        }
    }

    /** 清空本机全部识破记录（顶栏清空按钮；任务进行中不处理）。 */
    fun clearAll() {
        if (_uiState.value.running) return
        viewModelScope.launch {
            runCatching { repository.clearAll() }
                .onSuccess {
                    currentRecordId = 0L
                    _uiState.update {
                        it.copy(
                            history = emptyList(),
                            hasResumable = false,
                            verdict = null,
                            matches = emptyList(),
                            scanInfo = "",
                            error = null,
                            abortedHint = null,
                            message = "已清空匿名识破数据",
                        )
                    }
                    loadHistory()
                }
                .onFailure { error ->
                    _uiState.update { it.copy(message = error.userMessage("清空识破记录失败")) }
                }
        }
    }

    /** 消费一次性提示文案。 */
    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    // ------------------------------------------------------------ 内部编排

    private fun runSingle(uid: Long, name: String, resumeRecord: RevealRecord?) {
        resetTransient()
        lastUid = uid
        lastName = name
        runningJob?.cancel()
        runningJob = viewModelScope.launch {
            currentRecordId = resumeRecord?.id ?: 0L
            val engine = engineFactory(fetcher, sleeper, now)
            this@AnonymousRevealViewModel.engine = engine
            applyResume(resumeRecord)
            try {
                val verdict = engine.revealSingle(
                    tid = tid,
                    uid = uid,
                    anonymPid = anonymPid,
                    authorStartPage = resumeRecord?.takeIf { it.phase == RevealPhase.AUTHOR }?.cursorPage ?: 1,
                    authorInitialLous = resumeRecord?.authorLous.orEmpty().toSet(),
                    anonStartPage = resumeRecord?.takeIf { it.phase == RevealPhase.ANON }?.cursorPage ?: 1,
                    anonInitialLous = resumeRecord?.anonLous.orEmpty().toSet(),
                    onProgress = ::onViewProgress,
                    onWait = ::onWait,
                )
                persist(
                    verdict = verdict,
                    targetUid = uid,
                    targetName = name,
                    status = RevealStatus.DONE,
                    phase = RevealPhase.COMPARE,
                    author = verdict.author,
                    anon = verdict.anonymous,
                )
                _uiState.update {
                    it.copy(
                        running = false,
                        verdict = verdict,
                        matches = emptyList(),
                        scanInfo = "",
                        error = null,
                        abortedHint = null,
                        waitText = "",
                    )
                }
                loadHistory()
            } catch (e: RevealAbortedException) {
                persistCurrent(RevealStatus.ABORTED, uid, name)
                _uiState.update {
                    it.copy(running = false, abortedHint = "识破已中止，可关闭或重新执行", error = null, waitText = "")
                }
                loadHistory()
            } catch (e: Throwable) {
                persistCurrent(RevealStatus.FAILED, uid, name)
                _uiState.update {
                    it.copy(running = false, error = e.userMessage("识破失败"), abortedHint = null, waitText = "")
                }
                loadHistory()
            }
        }
    }

    private fun runScan(resumeRecord: RevealRecord?) {
        resetTransient()
        runningJob?.cancel()
        runningJob = viewModelScope.launch {
            currentRecordId = resumeRecord?.id ?: 0L
            val engine = engineFactory(fetcher, sleeper, now)
            this@AnonymousRevealViewModel.engine = engine
            applyResume(resumeRecord)
            try {
                val extraUsers = candidates.associate { it.uid to it.name }
                val result = engine.revealScan(
                    tid = tid,
                    anonymPid = anonymPid,
                    extraUsers = extraUsers,
                    maxUsers = SCAN_MAX_USERS,
                    onProgress = { done, total, name ->
                        _uiState.update { it.copy(scanDone = done, scanTotal = total, scanName = name) }
                    },
                    onWait = ::onWait,
                )
                result.matched.forEach { candidate ->
                    persist(
                        verdict = candidate.result,
                        targetUid = candidate.uid,
                        targetName = candidate.name,
                        status = RevealStatus.DONE,
                        phase = RevealPhase.COMPARE,
                        author = candidate.result.author,
                        anon = candidate.result.anonymous,
                    )
                }
                val tail = when {
                    result.stoppedOnPerfect -> "（已达 100% 覆盖，命中即停）"
                    result.scanned < result.candidates -> "（仅扫描前 ${result.scanned} 位）"
                    else -> ""
                }
                val scanInfo = "扫描 ${result.scanned} 位用户（候选共 ${result.candidates} 位），" +
                    "判定成立 ${result.matched.size} 位$tail"
                _uiState.update {
                    it.copy(
                        running = false,
                        verdict = null,
                        matches = result.matched,
                        scanInfo = scanInfo,
                        error = null,
                        abortedHint = null,
                        waitText = "",
                    )
                }
                loadHistory()
            } catch (e: RevealAbortedException) {
                persistCurrent(RevealStatus.ABORTED, targetUid = 0L, targetName = "")
                _uiState.update {
                    it.copy(running = false, abortedHint = "识破已中止，可关闭或重新执行", error = null, waitText = "")
                }
                loadHistory()
            } catch (e: Throwable) {
                persistCurrent(RevealStatus.FAILED, targetUid = 0L, targetName = "")
                _uiState.update {
                    it.copy(running = false, error = e.userMessage("扫描失败"), abortedHint = null, waitText = "")
                }
                loadHistory()
            }
        }
    }

    private fun applyResume(record: RevealRecord?) {
        if (record == null) return
        currentPhase = record.phase
        currentPage = record.cursorPage
        currentTotalPages = record.totalPages
        lastAuthor = snapshotOf(record.authorRows, record.totalPages, record.authorLous, record.cursorPage)
        lastAnon = snapshotOf(record.anonRows, record.totalPages, record.anonLous, record.cursorPage)
    }

    private fun resetTransient() {
        lastAuthor = null
        lastAnon = null
        currentPhase = RevealPhase.ANON
        currentPage = 0
        currentTotalPages = 1
        _uiState.update {
            it.copy(
                running = true,
                phase = "",
                page = 0,
                totalPages = 0,
                scanDone = 0,
                scanTotal = 0,
                scanName = "",
                waitText = "",
                verdict = null,
                matches = emptyList(),
                scanInfo = "",
                error = null,
                abortedHint = null,
            )
        }
    }

    private fun onViewProgress(phase: String, page: Int, totalPages: Int, lous: List<Int>) {
        currentPhase = RevealPhase.fromValue(phase)
        currentPage = page
        currentTotalPages = totalPages
        _uiState.update { it.copy(phase = phase, page = page, totalPages = totalPages) }
    }

    private fun onWait(text: String) {
        _uiState.update { it.copy(waitText = text) }
    }

    private fun persist(
        verdict: RevealVerdict,
        targetUid: Long,
        targetName: String,
        status: RevealStatus,
        phase: RevealPhase,
        author: RevealViewSnapshot,
        anon: RevealViewSnapshot,
    ) {
        val record = RevealRecord(
            id = currentRecordId,
            tid = tid,
            anonKey = anonymPid.toString().ifBlank { anonymName },
            targetUid = targetUid,
            targetName = targetName,
            anonName = anonymName,
            anonLou = anonymLou,
            status = status,
            phase = phase,
            cursorPage = author.pages.coerceAtLeast(anon.pages),
            totalPages = maxOf(author.totalPages, anon.totalPages),
            authorRows = author.rows,
            anonRows = anon.rows,
            authorLous = author.lous,
            anonLous = anon.lous,
            matchScore = verdict.coverage,
            matchedLous = verdict.intersection,
        )
        viewModelScope.launch {
            val savedId = repository.save(record)
            if (currentRecordId == 0L) currentRecordId = savedId
            loadHistory()
        }
    }

    /** 中止 / 失败落库：保留已抓快照与光标，便于冷启动续跑。 */
    private fun persistCurrent(status: RevealStatus, targetUid: Long, targetName: String) {
        val record = RevealRecord(
            id = currentRecordId,
            tid = tid,
            anonKey = anonymPid.toString().ifBlank { anonymName },
            targetUid = targetUid,
            targetName = targetName,
            anonName = anonymName,
            anonLou = anonymLou,
            status = status,
            phase = currentPhase,
            cursorPage = currentPage,
            totalPages = currentTotalPages,
            authorRows = lastAuthor?.rows ?: 0,
            anonRows = lastAnon?.rows ?: 0,
            authorLous = lastAuthor?.lous.orEmpty(),
            anonLous = lastAnon?.lous.orEmpty(),
            matchScore = 0.0,
            matchedLous = emptyList(),
        )
        viewModelScope.launch {
            val savedId = repository.save(record)
            if (currentRecordId == 0L) currentRecordId = savedId
            loadHistory()
        }
    }

    private fun snapshotOf(rows: Int, totalPages: Int, lous: List<Int>, pages: Int): RevealViewSnapshot =
        RevealViewSnapshot(
            rows = rows,
            rowsPage = 20,
            totalPages = totalPages,
            lous = lous,
            pids = emptyList(),
            pages = pages,
            rowsRecovered = false,
            users = emptyMap(),
        )

    /** 从已完成记录还原比对结论（回看用；覆盖率 / 交集按两侧 lou 重算）。 */
    private fun reconstructVerdict(record: RevealRecord): RevealVerdict {
        val author = snapshotOf(record.authorRows, record.totalPages, record.authorLous, record.cursorPage)
        val anon = snapshotOf(record.anonRows, record.totalPages, record.anonLous, record.cursorPage)
        return judgeReveal(author, anon)
    }

    companion object {
        /** 扫描候选上限（与 web-vite 弹窗 `maxUsers=30` 一致）。 */
        const val SCAN_MAX_USERS = 30

        /**
         * 生产工厂：用容器的低优先级客户端构建 NgaClient → TopicReadApi → 取页适配器。
         *
         * [repository] 由 Organizer 接线到 `DefaultAnonymousRevealRepository(database.revealResultDao())`
         * （与 `reportHistoryRepository` 同构）；本工厂不直接引用容器上尚未存在的属性。
         */
        fun factory(
            container: AppContainer,
            repository: AnonymousRevealRepository,
            tid: Long,
            anonymPid: Long,
            anonymName: String,
            anonymLou: Int,
            defaultUid: Long,
            candidates: List<RevealCandidateInput>,
        ): AnonymousRevealViewModel {
            val lowClient = NgaClient(
                client = container.clients.lowPriority,
                baseUrl = "https://bbs.nga.cn".toHttpUrl(),
            )
            val fetcher = TopicReadAnonymousRevealFetcher(TopicReadApi(lowClient))
            return AnonymousRevealViewModel(
                tid = tid,
                anonymPid = anonymPid,
                anonymName = anonymName,
                anonymLou = anonymLou,
                defaultUid = defaultUid,
                candidates = candidates,
                repository = repository,
                fetcher = fetcher,
            )
        }
    }
}
