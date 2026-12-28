package com.nga.next.data

import com.nga.next.database.ProfileReportDao
import com.nga.next.database.ProfileReportEntity
import com.nga.next.database.ProfileReportPhase
import com.nga.next.database.ProfileReportStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 画像报告领域模型（A21 / E5）。与 Room 实体解耦，VM / 屏幕直接消费；
 * [report] 由 records 与时间窗派生，供结果区与 A22 导出共用。
 */
data class ProfileReportRecord(
    val id: Long = 0L,
    val uid: Long,
    val uname: String = "",
    val rangeStart: Long,
    val rangeEnd: Long,
    val status: String = ProfileReportStatus.IDLE,
    val phase: String = ProfileReportPhase.TOPICS,
    val cursorPage: Int = 1,
    val topicsPage: Int = 1,
    val repliesPage: Int = 1,
    val topicsTotal: Int? = null,
    val topicCount: Int = 0,
    val replyCount: Int = 0,
    val records: List<ActivityRecord> = emptyList(),
    val truncated: Boolean = false,
    val favorite: Boolean = false,
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** 供结果区 / 导出直接消费的报告快照；终态（done）取最近更新时间为完成时间。 */
    val report: ProfileReportData
        get() = ProfileReportData(
            uid = uid,
            uname = uname,
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            records = records,
            truncated = truncated,
            createdAt = createdAt,
            finishedAt = if (status == ProfileReportStatus.DONE) updatedAt else 0L,
        )

    /** 是否为可续跑的未完成任务。 */
    val incomplete: Boolean
        get() = status == ProfileReportStatus.RUNNING ||
            status == ProfileReportStatus.PAUSED ||
            status == ProfileReportStatus.ERROR
}

/**
 * 画像分析仓库（A21 / E5 / D16）。抽接口是为了 VM 状态机与引擎可测（与 [ReportHistoryRepository]
 * 同构）：JVM 单测用假实现，不依赖 Room。
 *
 * - 报告与进度持久化到 `profile_report`；`records_json` 存去重后的发言记录，`stats_json` 存聚合快照；
 * - 保留上限 [MAX_REPORTS] 份，超出按 `created_at` 淘汰最早的非收藏报告（收藏不淘汰）；
 * - 本仓库不发任何请求，抓取编排见 [ProfileAnalysisEngine]。
 */
interface ProfileAnalysisRepository {

    /** 观察全量报告，按最近更新时间倒序。 */
    fun observeAll(): Flow<List<ProfileReportRecord>>

    /** 全量报告，按最近更新时间倒序。 */
    suspend fun listAll(): List<ProfileReportRecord>

    suspend fun findById(id: Long): ProfileReportRecord?

    suspend fun listByUid(uid: Long): List<ProfileReportRecord>

    /** 最近一份未跑完的任务（running / paused / error）；无则 null。 */
    suspend fun latestIncomplete(): ProfileReportRecord?

    /** 落库一份报告（新增或按主键覆盖）；落库后自动淘汰超量非收藏报告。返回报告 id。 */
    suspend fun upsert(record: ProfileReportRecord): Long

    suspend fun delete(id: Long)

    suspend fun setFavorite(id: Long, favorite: Boolean)

    /** 清空本机全部画像报告（画像分析页顶栏清空按钮）。 */
    suspend fun clearAll()

    /** 记录列表 → JSON（供 `records_json` 持久化 / 续跑）。 */
    fun encodeRecords(records: List<ActivityRecord>): String

    /** `records_json` → 记录列表；坏输入返回空列表，不抛异常。 */
    fun decodeRecords(raw: String?): List<ActivityRecord>

    /** 聚合快照 → JSON（供 `stats_json` 持久化，单份 < 200KB）。 */
    fun encodeStats(records: List<ActivityRecord>, truncated: Boolean): String
}

/** 生产实现：转发 [ProfileReportDao]；JSON 编解码走 kotlinx.serialization。 */
class DefaultProfileAnalysisRepository(
    private val dao: ProfileReportDao,
) : ProfileAnalysisRepository {

    override fun observeAll(): Flow<List<ProfileReportRecord>> =
        dao.observeAll().map { entities -> entities.map { it.toRecord() } }

    override suspend fun listAll(): List<ProfileReportRecord> =
        dao.listAll().map { it.toRecord() }

    override suspend fun findById(id: Long): ProfileReportRecord? =
        dao.findById(id)?.toRecord()

    override suspend fun listByUid(uid: Long): List<ProfileReportRecord> =
        dao.listByUid(uid).map { it.toRecord() }

    override suspend fun latestIncomplete(): ProfileReportRecord? =
        dao.latestIncomplete()?.toRecord()

    override suspend fun upsert(record: ProfileReportRecord): Long {
        val entity = record.toEntity(statsJson = encodeStats(record.records, record.truncated))
        val rowId = dao.upsert(entity)
        // 收藏永不淘汰；非收藏超出上限时按创建时间从旧到新删除。
        dao.pruneNonFavorite(MAX_REPORTS)
        return if (record.id > 0L) record.id else rowId
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun setFavorite(id: Long, favorite: Boolean) =
        dao.toggleFavorite(id, favorite, System.currentTimeMillis())

    override suspend fun clearAll() = dao.clear()

    // ------------------------------------------------------------ JSON 编解码

    override fun encodeRecords(records: List<ActivityRecord>): String =
        json.encodeToString(ListSerializer(RecordDto.serializer()), records.map { it.toDto() })

    override fun decodeRecords(raw: String?): List<ActivityRecord> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(RecordDto.serializer()), text).map { it.toRecord() }
        }.getOrDefault(emptyList())
    }

    override fun encodeStats(records: List<ActivityRecord>, truncated: Boolean): String {
        val buckets = ProfileStats.buildForumBuckets(records)
        val groups = ProfileStats.buildForumTopicGroups(records)
        val span = ProfileStats.timeSpanOf(records)
        val dto = StatsDto(
            topicCount = records.count { it.kind == ActivityKind.TOPIC },
            replyCount = records.count { it.kind == ActivityKind.REPLY },
            truncated = truncated,
            first = span?.first,
            last = span?.last,
            buckets = buckets.map { BucketDto(it.fid, it.topics, it.replies, it.total, it.name) },
            groups = groups.map { group ->
                GroupDto(
                    fid = group.fid,
                    count = group.count,
                    topics = group.topics.map { it.toDto() },
                    name = group.name,
                )
            },
        )
        return json.encodeToString(StatsDto.serializer(), dto)
    }

    // ------------------------------------------------------------ 实体映射

    private fun ProfileReportEntity.toRecord(): ProfileReportRecord = ProfileReportRecord(
        id = id,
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
        topicCount = topicCount,
        replyCount = replyCount,
        records = decodeRecords(recordsJson),
        truncated = truncated,
        favorite = favorite,
        errorMessage = errorMessage,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun ProfileReportRecord.toEntity(statsJson: String): ProfileReportEntity = ProfileReportEntity(
        id = id,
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
        topicCount = topicCount,
        replyCount = replyCount,
        recordsJson = encodeRecords(records),
        statsJson = statsJson,
        truncated = truncated,
        favorite = favorite,
        errorMessage = errorMessage,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun ActivityRecord.toDto(): RecordDto = RecordDto(
        kind = kind.name,
        tid = tid,
        fid = fid,
        subject = subject,
        time = time,
        forumName = forumName,
    )

    private fun RecordDto.toRecord(): ActivityRecord = ActivityRecord(
        kind = runCatching { ActivityKind.valueOf(kind) }.getOrDefault(ActivityKind.TOPIC),
        tid = tid,
        fid = fid,
        subject = subject,
        time = time,
        forumName = forumName,
    )

    private companion object {
        /** 最多保留 20 份报告；超出淘汰最早的非收藏（开发计划 §20.2 / §8.2）。 */
        const val MAX_REPORTS = 20

        private val json: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            encodeDefaults = true
        }
    }
}

/** 记录行 DTO（`records_json` 元素）。 */
@Serializable
internal data class RecordDto(
    val kind: String,
    val tid: Long,
    val fid: Long,
    val subject: String,
    val time: Long,
    val forumName: String = "",
)

/** 版面聚合行 DTO（`stats_json.buckets`）。 */
@Serializable
internal data class BucketDto(
    val fid: Long,
    val topics: Int,
    val replies: Int,
    val total: Int,
    val name: String = "",
)

/** 版面主题明细分组 DTO（`stats_json.groups`）。 */
@Serializable
internal data class GroupDto(
    val fid: Long,
    val count: Int,
    val topics: List<RecordDto>,
    val name: String = "",
)

/** 聚合快照 DTO（`stats_json` 根对象；体积护栏由引擎在落库前校验）。 */
@Serializable
internal data class StatsDto(
    val topicCount: Int,
    val replyCount: Int,
    val truncated: Boolean,
    val first: Long?,
    val last: Long?,
    val buckets: List<BucketDto>,
    val groups: List<GroupDto>,
)
