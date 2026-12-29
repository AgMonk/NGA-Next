package com.nga.next.data

import com.nga.next.database.GithubProxyDao
import com.nga.next.database.GithubProxyEntity
import com.nga.next.ui.settings.defaultGithubProxyLabel
import com.nga.next.ui.settings.normalizeGithubProxyPrefix
import kotlinx.coroutines.flow.Flow

/** 新增代理地址的结果。 */
sealed interface AddGithubProxyResult {
    data class Added(val entity: GithubProxyEntity) : AddGithubProxyResult
    data object Duplicate : AddGithubProxyResult
    data object Invalid : AddGithubProxyResult
}

/** 更新页 GitHub 代理地址配置（本地 Room 表 `github_proxy`）。 */
class GithubProxyRepository(private val dao: GithubProxyDao) {

    val proxies: Flow<List<GithubProxyEntity>> = dao.observeAll()

    suspend fun all(): List<GithubProxyEntity> = dao.listAll()

    suspend fun add(
        rawLabel: String,
        rawPrefix: String,
        now: Long = System.currentTimeMillis(),
    ): AddGithubProxyResult {
        val prefix = normalizeGithubProxyPrefix(rawPrefix) ?: return AddGithubProxyResult.Invalid
        if (dao.findByPrefix(prefix) != null) return AddGithubProxyResult.Duplicate
        val label = rawLabel.trim().ifEmpty { defaultGithubProxyLabel(prefix) }
        val entity = GithubProxyEntity(
            label = label,
            prefix = prefix,
            latencyMs = null,
            testedAt = null,
            createdAt = now,
        )
        val id = dao.insert(entity)
        return AddGithubProxyResult.Added(entity.copy(id = id))
    }

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun updateTestResult(id: Long, latencyMs: Long?, testedAt: Long) =
        dao.updateTestResult(id, latencyMs, testedAt)
}