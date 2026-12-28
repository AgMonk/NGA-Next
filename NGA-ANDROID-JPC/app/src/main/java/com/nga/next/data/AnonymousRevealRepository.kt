package com.nga.next.data

import com.nga.next.database.RevealPhase
import com.nga.next.database.RevealResultDao
import com.nga.next.database.RevealResultEntity
import com.nga.next.database.RevealStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 匿名识破记录领域模型（与 Room 实体解耦，VM / 屏幕直接消费）。
 *
 * 楼层号集合在库里存逗号串（[encodeLous] / [decodeLous]）；阶段 / 状态用枚举，落库存名字符串。
 */
data class RevealRecord(
    val id: Long = 0L,
    val tid: Long,
    val anonKey: String,
    val targetUid: Long,
    val targetName: String,
    val anonName: String,
    val anonLou: Int,
    val status: RevealStatus = RevealStatus.RUNNING,
    val phase: RevealPhase = RevealPhase.ANON,
    val cursorPage: Int = 0,
    val totalPages: Int = 1,
    val authorRows: Int = 0,
    val anonRows: Int = 0,
    val authorLous: List<Int> = emptyList(),
    val anonLous: List<Int> = emptyList(),
    val matchScore: Double = 0.0,
    val matchedLous: List<Int> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * 识破结果仓库（A20 / §20.1）。抽接口是为了 VM 状态机可测（与 [ReportHistoryRepository] 同构）：
 * JVM 单测用假实现，不依赖 Room。纯本地留存：服务端无识破历史查询接口。
 */
interface AnonymousRevealRepository {

    /** 观察全部历史报告，按创建时间倒序（设置入口用）。 */
    fun observeHistory(): Flow<List<RevealRecord>>

    /** 全部历史报告，按创建时间倒序。 */
    suspend fun listHistory(): List<RevealRecord>

    /** 按主题列出历史报告，按创建时间倒序。 */
    suspend fun listByTid(tid: Long): List<RevealRecord>

    /** 按唯一键查询：`(tid, anon_key, target_uid)`。 */
    suspend fun findByUniqueKey(tid: Long, anonKey: String, targetUid: Long): RevealRecord?

    /** 按主键查询。 */
    suspend fun findById(id: Long): RevealRecord?

    /** 未完成记录（`running` / `aborted` / `failed`），供续跑入口。 */
    suspend fun listUnfinished(): List<RevealRecord>

    /** upsert：冲突时整行替换；写入时刷新 `updated_at`，保留原 `created_at`。返回记录 id。 */
    suspend fun save(record: RevealRecord): Long

    /** 按主键删除。 */
    suspend fun delete(id: Long)

    /** 清空本机全部识破结论（匿名识破页顶栏清空按钮）。 */
    suspend fun clearAll()
}

/** Room 实现：实体 ↔ 领域模型互转，楼层号集合走逗号串。 */
class DefaultAnonymousRevealRepository(
    private val dao: RevealResultDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) : AnonymousRevealRepository {

    override fun observeHistory(): Flow<List<RevealRecord>> =
        dao.observeAll().map { entities -> entities.map { it.toRecord() } }

    override suspend fun listHistory(): List<RevealRecord> =
        dao.listAll().map { it.toRecord() }

    override suspend fun listByTid(tid: Long): List<RevealRecord> =
        dao.listByTid(tid).map { it.toRecord() }

    override suspend fun findByUniqueKey(tid: Long, anonKey: String, targetUid: Long): RevealRecord? =
        dao.find(tid, anonKey, targetUid)?.toRecord()

    override suspend fun findById(id: Long): RevealRecord? =
        dao.findById(id)?.toRecord()

    override suspend fun listUnfinished(): List<RevealRecord> =
        dao.listUnfinished().map { it.toRecord() }

    override suspend fun save(record: RevealRecord): Long {
        val timestamp = now()
        val entity = record.toEntity(createdAt = record.createdAt.takeIf { it > 0L } ?: timestamp, updatedAt = timestamp)
        dao.upsert(entity)
        return entity.id
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun clearAll() = dao.clear()

    private fun RevealResultEntity.toRecord() = RevealRecord(
        id = id,
        tid = tid,
        anonKey = anonKey,
        targetUid = targetUid,
        targetName = targetName,
        anonName = anonName,
        anonLou = anonLou,
        status = RevealStatus.fromValue(status),
        phase = RevealPhase.fromValue(phase),
        cursorPage = cursorPage,
        totalPages = totalPages,
        authorRows = authorRows,
        anonRows = anonRows,
        authorLous = decodeLous(authorLous),
        anonLous = decodeLous(anonLous),
        matchScore = matchScore,
        matchedLous = decodeLous(matchedLous),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun RevealRecord.toEntity(createdAt: Long, updatedAt: Long) = RevealResultEntity(
        id = id,
        tid = tid,
        anonKey = anonKey,
        targetUid = targetUid,
        targetName = targetName,
        anonName = anonName,
        anonLou = anonLou,
        status = status.value,
        phase = phase.value,
        cursorPage = cursorPage,
        totalPages = totalPages,
        authorRows = authorRows,
        anonRows = anonRows,
        authorLous = encodeLous(authorLous),
        anonLous = encodeLous(anonLous),
        matchScore = matchScore,
        matchedLous = encodeLous(matchedLous),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

/** 楼层号集合 → 逗号串（升序去重；空集合存空串）。 */
fun encodeLous(lous: List<Int>): String = lous.distinct().sorted().joinToString(",")

/** 逗号串 → 楼层号集合（容忍空白 / 非数字段；空串返回空列表）。 */
fun decodeLous(raw: String): List<Int> = raw
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .mapNotNull { it.toIntOrNull() }
    .distinct()
    .sorted()
