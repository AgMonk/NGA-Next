package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ActivityKind
import com.nga.next.data.ForumBucket
import com.nga.next.data.ForumTopicGroup
import com.nga.next.data.ProfileAnalysisConfig
import com.nga.next.data.ProfileAnalysisEngine
import com.nga.next.data.ProfileAnalysisRepository
import com.nga.next.data.ProfileJobState
import com.nga.next.data.ProfileReportData
import com.nga.next.data.ProfileReportRecord
import com.nga.next.data.ProfileStats
import com.nga.next.data.isUnresolvedForumName
import com.nga.next.database.ProfileReportPhase
import com.nga.next.database.ProfileReportStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 画像分析页状态（A21 / E5）。
 *
 * @property uidInput 输入框内容（uid 数字串或用户名）
 * @property uname 展示名（解析 / 回查得到；取不到回退 uid）
 * @property startDate 时间窗起点（`YYYY-MM-DD`）
 * @property endDate 时间窗终点（`YYYY-MM-DD`）
 * @property status 任务状态 [ProfileReportStatus]
 * @property phase 任务阶段 [ProfileReportPhase]
 * @property cursorPage 当前阶段页码
 * @property topicsTotal 主题检索返回总数（回复阶段为 null，进度不确定）
 * @property topicCount / replyCount 已收录计数
 * @property truncated 是否触达安全页数上限（结果可能不完整）
 * @property errorMessage 可读错误 / 限流提示文案；null = 无
 * @property report 当前查看的报告（结果区与导出消费）
 * @property buckets 版面聚合结果
 * @property groups 版面主题明细分组
 * @property history 历史报告列表（按最近更新倒序）
 * @property message 一次性提示文案；null = 无
 */
data class ProfileAnalysisUiState(
    val uidInput: String = "",
    val uname: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val status: String = ProfileReportStatus.IDLE,
    val phase: String = ProfileReportPhase.TOPICS,
    val cursorPage: Int = 1,
    val topicsTotal: Int? = null,
    val topicCount: Int = 0,
    val replyCount: Int = 0,
    val truncated: Boolean = false,
    val errorMessage: String? = null,
    val createdAt: Long = 0L,
    val finishedAt: Long = 0L,
    val report: ProfileReportData? = null,
    val buckets: List<ForumBucket> = emptyList(),
    val groups: List<ForumTopicGroup> = emptyList(),
    val history: List<ProfileReportRecord> = emptyList(),
    val message: String? = null,
) {
    val totalCount: Int get() = report?.totalCount ?: 0

    /**
     * 主题阶段且接口给了总数时算百分比；回复阶段 / 总数未知为 null（界面显示不确定态）。
     * 每页 35 行；`(page - 1) × 35 / topicsTotal`，封顶 100。
     */
    val progressPct: Int?
        get() {
            if (phase != ProfileReportPhase.TOPICS) return null
            val total = topicsTotal ?: return null
            if (total <= 0) return null
            val raw = ((cursorPage - 1) * 35.0) / total
            return (raw.coerceIn(0.0, 1.0) * 100).toInt()
        }
}

/**
 * 画像分析 VM：本地仓库历史列表 + 引擎任务状态机。
 *
 * 所有仓库 / 引擎异常在 VM 内吞成可读文案落到 [ProfileAnalysisUiState.errorMessage]，不向上抛；
 * 写操作成功后由历史 Flow 自动刷新。暂停 / 继续 / 重试都委托给 [ProfileAnalysisEngine]。
 *
 * @param repo 画像报告仓库（本地 Room）
 * @param engine 扫描编排（抓取接缝已注入；测试可替换假实现）
 * @param zone 日期换算时区（单测可钉住固定 ZoneId）
 */
class ProfileAnalysisViewModel(
    private val repo: ProfileAnalysisRepository,
    private val engine: ProfileAnalysisEngine,
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** uid → 用户名（分析开始时回查，写入报告的 uname 供结果 / 历史展示）。 */
    private val resolveUsername: suspend (Long) -> String = { "" },
    /** 用户名 → uid（输入框填用户名时解析）。解析不到返回 0。 */
    private val resolveUidByUsername: suspend (String) -> Long = { 0L },
    /** fid → 实际版面名（旧报告缺少 forumName 时回填）。 */
    private val resolveForumName: suspend (Long) -> String = { "" },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ProfileAnalysisUiState(
            startDate = defaultStartDate(zone),
            endDate = defaultEndDate(zone),
        ),
    )
    val uiState: StateFlow<ProfileAnalysisUiState> = _uiState.asStateFlow()

    /** 当前任务报告 id（重试 / 续跑 / 删除定位用）；无在跑任务为 0。 */
    private var currentReportId: Long = 0L

    /** 从用户中心带入的 uid / 用户名提示，避免重复请求 ucp。 */
    private var inputUidHint: Long? = null
    private var inputUnameHint: String = ""

    /** 已尝试回填用户名的 uid，避免历史 Flow 反复触发网络请求。 */
    private val attemptedUnames = mutableSetOf<Long>()

    init {
        observeHistory()
    }

    // ------------------------------------------------------------ 历史 / 查看

    /** 观察本地历史报告列表。 */
    fun loadHistory() = observeHistory()

    private fun observeHistory() {
        viewModelScope.launch {
            repo.observeAll().collect { records ->
                _uiState.update { it.copy(history = records) }
                backfillHistoryUsernames(records)
            }
        }
    }

    /** 旧报告未记录用户名时逐个回查并写回（每 uid 只尝试一次，串行避免占用 ucp 限流）。 */
    private fun backfillHistoryUsernames(records: List<ProfileReportRecord>) {
        val targets = records.filter { it.uname.isBlank() && it.uid > 0L && attemptedUnames.add(it.uid) }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            for (record in targets) {
                val name = runCatching { resolveUsername(record.uid) }.getOrDefault("").trim()
                if (name.isBlank()) continue
                val latest = runCatching { repo.findById(record.id) }.getOrNull() ?: continue
                if (latest.uname.isNotBlank()) continue
                runCatching { repo.upsert(latest.copy(uname = name)) }
            }
        }
    }

    /** 回看指定历史报告：加载其 records 并刷新聚合结果。 */
    fun loadReport(id: Long) {
        viewModelScope.launch {
            runCatching { repo.findById(id) }
                .onSuccess { record ->
                    if (record == null) {
                        _uiState.update { it.copy(errorMessage = "报告不存在或已删除") }
                        return@onSuccess
                    }
                    val enriched = enrichForumNames(record)
                    currentReportId = enriched.id
                    applyRecord(enriched)
                }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("加载报告失败")) }
                }
        }
    }

    /** 旧报告记录里没有实际版面名（空白或旧版「版面 <fid>」兜底文案）时，按 fid 解析并写回 Room。 */
    private suspend fun enrichForumNames(record: ProfileReportRecord): ProfileReportRecord {
        if (record.records.none { isUnresolvedForumName(it.fid, it.forumName) }) return record
        val idCache = HashMap<Long, String>()
        var changed = false
        val updated = record.records.map { r ->
            if (!isUnresolvedForumName(r.fid, r.forumName)) return@map r
            val name = if (idCache.containsKey(r.fid)) {
                idCache[r.fid].orEmpty()
            } else {
                val resolved = runCatching { resolveForumName(r.fid) }.getOrDefault("").trim()
                idCache[r.fid] = resolved
                resolved
            }
            if (isUnresolvedForumName(r.fid, name)) {
                r
            } else {
                changed = true
                r.copy(forumName = name)
            }
        }
        if (!changed) return record
        val fixed = record.copy(records = updated)
        runCatching { repo.upsert(fixed) }
        return fixed
    }

    /** 清空本机全部画像报告（顶栏清空按钮；任务运行中由界面禁用入口）。 */
    fun clearAllReports() {
        if (_uiState.value.status == ProfileReportStatus.RUNNING) return
        viewModelScope.launch {
            runCatching { repo.clearAll() }
                .onSuccess {
                    currentReportId = 0L
                    clearCurrentReport()
                    _uiState.update { it.copy(history = emptyList()) }
                }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("清空画像报告失败")) }
                }
        }
    }

    /** 删除一份历史报告；若删的是当前查看报告则清空结果区。 */
    fun deleteReport(id: Long) {
        viewModelScope.launch {
            runCatching { repo.delete(id) }
                .onSuccess {
                    if (currentReportId == id) clearCurrentReport()
                    _uiState.update { it.copy(message = "报告已删除") }
                }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("删除报告失败")) }
                }
        }
    }

    /** 切换收藏；收藏报告不参与自动淘汰。 */
    fun toggleFavorite(record: ProfileReportRecord) {
        viewModelScope.launch {
            runCatching { repo.setFavorite(record.id, !record.favorite) }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("更新收藏失败")) }
                }
        }
    }

    // ------------------------------------------------------------ 任务动作

    /**
     * 开始一次新分析。
     *
     * @param uid 用户 uid（必须为正整数；用户名解析在接入 ucp 回查前由外部传入 uname）
     * @param uname 展示名（可选，空串回退 uid）
     * @param startDate 起点 `YYYY-MM-DD`
     * @param endDate 终点 `YYYY-MM-DD`
     */
    fun start(uid: Long, uname: String, startDate: String, endDate: String) {
        val validation = validateDates(startDate, endDate)
        if (validation != null) {
            _uiState.update { it.copy(errorMessage = validation) }
            return
        }
        if (uid <= 0L) {
            _uiState.update { it.copy(errorMessage = "请填写有效的用户 uid") }
            return
        }
        val rangeStart = ProfileStats.dayStartSec(startDate, zone)
        val rangeEnd = ProfileStats.dayEndSec(endDate, zone)
        viewModelScope.launch {
            val resolvedName = uname.trim().ifBlank {
                runCatching { resolveUsername(uid) }.getOrDefault("").trim()
            }
            _uiState.update { it.copy(uname = resolvedName, errorMessage = null) }
            runCatching { engine.start(uid, resolvedName, rangeStart, rangeEnd) }
                .onSuccess { id ->
                    currentReportId = id
                    refreshFromRepo(id)
                }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("启动分析失败")) }
                }
        }
    }

    /**
     * 从查询表单启动：输入框可填 uid 或用户名；填 uid 时回查用户名并写入报告，
     * 填用户名时先解析 uid。解析结果与日期校验都落到 [ProfileAnalysisUiState.errorMessage]。
     */
    fun startAnalysis(startDate: String, endDate: String) {
        val validation = validateDates(startDate, endDate)
        if (validation != null) {
            _uiState.update { it.copy(errorMessage = validation) }
            return
        }
        val raw = _uiState.value.uidInput.trim()
        if (raw.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "请填写用户 uid 或用户名") }
            return
        }
        val rangeStart = ProfileStats.dayStartSec(startDate, zone)
        val rangeEnd = ProfileStats.dayEndSec(endDate, zone)
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            val numericUid = raw.toLongOrNull()
            val resolved = runCatching {
                if (numericUid != null && numericUid > 0L) {
                    val hint = inputUnameHint.takeIf { inputUidHint == numericUid && it.isNotBlank() }
                    val name = hint ?: runCatching { resolveUsername(numericUid) }.getOrDefault("").trim()
                    numericUid to name
                } else {
                    val uid = resolveUidByUsername(raw)
                    if (uid <= 0L) error("未能解析用户名「$raw」")
                    uid to raw
                }
            }
            resolved.onFailure {
                _uiState.update { s -> s.copy(errorMessage = it.message ?: "请填写有效的用户 uid 或用户名") }
                return@launch
            }
            val (uid, uname) = resolved.getOrThrow()
            _uiState.update { it.copy(uname = uname) }
            runCatching { engine.start(uid, uname, rangeStart, rangeEnd) }
                .onSuccess { id ->
                    currentReportId = id
                    refreshFromRepo(id)
                }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("启动分析失败")) }
                }
        }
    }

    /** 续跑指定报告（从落库的 phase / 游标继续当前页）。 */
    fun resume(reportId: Long) {
        viewModelScope.launch {
            runCatching { engine.resume(reportId) }
                .onSuccess { refreshFromRepo(reportId) }
                .onFailure {
                    _uiState.update { s -> s.copy(errorMessage = it.userMessage("继续任务失败")) }
                }
        }
    }

    /** 暂停当前任务；已收集记录与游标保留，可继续。 */
    fun pause() {
        engine.pause()
        _uiState.update { it.copy(status = ProfileReportStatus.PAUSED) }
    }

    /** 重试当前任务（限流用尽 / 出错后）：等价于续跑当前报告。 */
    fun retry() {
        if (currentReportId > 0L) resume(currentReportId)
    }

    /** 从用户中心带入目标用户（uid + 已知用户名）：填入输入框并缓存用户名提示。 */
    fun setTargetUser(uid: Long, uname: String) {
        if (uid <= 0L) return
        inputUidHint = uid
        inputUnameHint = uname.trim()
        _uiState.update { it.copy(uidInput = uid.toString(), uname = inputUnameHint) }
    }

    /** 更新输入框内容（uid 数字串或用户名）；手动改动后丢弃之前带入的用户名提示。 */
    fun setUidInput(value: String) {
        val trimmed = value.trim()
        if (inputUidHint != null && trimmed != inputUidHint.toString()) {
            inputUidHint = null
            inputUnameHint = ""
        }
        _uiState.update { it.copy(uidInput = value) }
    }

    /** 更新时间窗起点（`YYYY-MM-DD` 文本，校验在 [start] 时完成）。 */
    fun setStartDate(value: String) = _uiState.update { it.copy(startDate = value) }

    /** 更新时间窗终点（`YYYY-MM-DD` 文本）。 */
    fun setEndDate(value: String) = _uiState.update { it.copy(endDate = value) }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    fun consumeError() = _uiState.update { it.copy(errorMessage = null) }

    // ------------------------------------------------------------ 内部同步

    /** 引擎每落库一次进度回调一次最新状态。 */
    internal fun onEngineState(state: ProfileJobState) {
        val report = state.toReportData()
        _uiState.update {
            it.copy(
                uname = state.uname,
                status = state.status,
                phase = state.phase,
                cursorPage = state.cursorPage,
                topicsTotal = state.topicsTotal,
                topicCount = state.records.count { r -> r.kind == ActivityKind.TOPIC },
                replyCount = state.records.count { r -> r.kind == ActivityKind.REPLY },
                truncated = state.truncated,
                errorMessage = state.errorMessage,
                createdAt = state.createdAt,
                finishedAt = state.finishedAt,
                report = report,
                buckets = ProfileStats.buildForumBuckets(state.records),
                groups = ProfileStats.buildForumTopicGroups(state.records),
            )
        }
    }

    private suspend fun refreshFromRepo(id: Long) {
        repo.findById(id)?.let { applyRecord(enrichForumNames(it)) }
    }

    private fun applyRecord(record: ProfileReportRecord) {
        inputUidHint = record.uid
        inputUnameHint = record.uname
        _uiState.update {
            it.copy(
                uidInput = record.uid.toString(),
                uname = record.uname,
                status = record.status,
                phase = record.phase,
                cursorPage = record.cursorPage,
                topicsTotal = record.topicsTotal,
                topicCount = record.topicCount,
                replyCount = record.replyCount,
                truncated = record.truncated,
                errorMessage = record.errorMessage,
                createdAt = record.createdAt,
                finishedAt = record.report.finishedAt,
                report = record.report,
                buckets = ProfileStats.buildForumBuckets(record.records),
                groups = ProfileStats.buildForumTopicGroups(record.records),
            )
        }
    }

    private fun clearCurrentReport() {
        currentReportId = 0L
        _uiState.update {
            it.copy(
                status = ProfileReportStatus.IDLE,
                phase = ProfileReportPhase.TOPICS,
                report = null,
                buckets = emptyList(),
                groups = emptyList(),
                topicCount = 0,
                replyCount = 0,
                truncated = false,
                errorMessage = null,
            )
        }
    }

    /** 日期校验：格式 `YYYY-MM-DD` 且可解析；起点不晚于终点。返回 null = 通过。 */
    internal fun validateDates(startDate: String, endDate: String): String? {
        if (!DATE_REGEX.matches(startDate.trim()) || !DATE_REGEX.matches(endDate.trim())) {
            return "日期格式应为 YYYY-MM-DD"
        }
        val start = runCatching { LocalDate.parse(startDate.trim(), DATE_FMT) }.getOrNull()
        val end = runCatching { LocalDate.parse(endDate.trim(), DATE_FMT) }.getOrNull()
        if (start == null || end == null) return "日期无效，请检查年月日"
        if (start.isAfter(end)) return "开始日期不能晚于结束日期"
        return null
    }

    private fun ProfileJobState.toReportData(): ProfileReportData = ProfileReportData(
        uid = uid,
        uname = uname,
        rangeStart = rangeStart,
        rangeEnd = rangeEnd,
        records = records,
        truncated = truncated,
        createdAt = createdAt,
        finishedAt = finishedAt,
    )

    companion object {
        private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val DATE_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")

        /** 默认起点：今天往前 6 个月（按日历月回退，月末自动收缩）。 */
        fun defaultStartDate(
            zone: ZoneId = ZoneId.systemDefault(),
            today: LocalDate = LocalDate.now(zone),
        ): String = today.minusMonths(6).format(DATE_FMT)

        /** 默认终点：今天。 */
        fun defaultEndDate(zone: ZoneId = ZoneId.systemDefault()): String =
            LocalDate.now(zone).format(DATE_FMT)

        /**
         * 页面工厂：装配仓库 + 引擎（抓取接缝由外部传入生产 Fetcher）。
         * 与既有 VM 工厂同口径（见 [AvatarEditViewModel.factory]）。
         *
         * 引擎状态回调经 holder 回挂到 VM，避免「先有引擎还是先有 VM」的循环构造。
         */
        fun factory(
            repo: ProfileAnalysisRepository,
            fetcher: com.nga.next.data.ProfileActivityFetcher,
            config: ProfileAnalysisConfig = ProfileAnalysisConfig(),
            zone: ZoneId = ZoneId.systemDefault(),
            resolveUsername: suspend (Long) -> String = { "" },
            resolveUidByUsername: suspend (String) -> Long = { 0L },
            resolveForumName: suspend (Long) -> String = { "" },
        ): ProfileAnalysisViewModel {
            val stateHolder = object {
                var onState: (suspend (ProfileJobState) -> Unit)? = null
            }
            val engine = ProfileAnalysisEngine(
                fetcher = fetcher,
                repo = repo,
                config = config,
                onState = { stateHolder.onState?.invoke(it) },
            )
            val vm = ProfileAnalysisViewModel(
                repo = repo,
                engine = engine,
                zone = zone,
                resolveUsername = resolveUsername,
                resolveUidByUsername = resolveUidByUsername,
                resolveForumName = resolveForumName,
            )
            stateHolder.onState = vm::onEngineState
            return vm
        }
    }
}
