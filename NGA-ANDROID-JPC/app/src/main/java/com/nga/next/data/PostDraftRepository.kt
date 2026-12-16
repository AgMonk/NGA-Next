package com.nga.next.data

import com.nga.next.database.PostDraftDao
import com.nga.next.database.PostDraftEntity

/** 发帖 / 回复 / 编辑草稿领域模型（与 Room 实体解耦，VM / 屏幕直接消费）。 */
data class PostDraft(
    val title: String,
    val content: String,
    val updatedAt: Long,
)

/**
 * 草稿仓库：离开编辑页存、进入回填、发布成功删。抽接口是为了 VM 状态机可测
 * （与 [TopicHistoryRepository] / [FollowRepository] 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface PostDraftRepository {

    /** 取草稿；没有、或已超过保鲜期返回 null（过期行会顺手删掉）。 */
    suspend fun load(uuid: String): PostDraft?

    /** 保存草稿；标题与正文都为空白时视为空稿，直接删除该 uuid，不落空行。 */
    suspend fun save(uuid: String, title: String, content: String)

    /** 发布成功后删除对应草稿。 */
    suspend fun delete(uuid: String)

    /** 草稿条数（容量监控用）。 */
    suspend fun count(): Int
}

/**
 * 草稿 uuid：与旧 App `PostActivity.obtainPostDraftUuid` 完全一致，`${uid}_${argument}`。
 *
 * `argument` 取值约定（三处入口各一种前缀，保证跨入口、跨楼层不串草稿）：
 * - 新主题：`"new:<fid>"`（`<fid>` 为目标版面 ID）；
 * - 回复：`"reply:<tid>:<pid>"`（`<pid>` 为被回复楼层，回复主楼填 `0`）；
 * - 编辑：`"edit:<tid>:<pid>"`（`<pid>` 为待编辑楼层）。
 */
fun draftUuid(uid: Long, argument: String): String = "${uid}_$argument"

/**
 * 草稿回填判定（纯函数）：仅当 [draft] 存在、且当前标题与正文都为空白时才回填，
 * 不覆盖用户已经在编辑的内容（prepare 晚到 / 页面重建期间已打字的场景）。
 */
fun draftApplies(currentTitle: String, currentContent: String, draft: PostDraft?): Boolean =
    draft != null && currentTitle.isBlank() && currentContent.isBlank()

class DefaultPostDraftRepository(
    private val dao: PostDraftDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) : PostDraftRepository {

    override suspend fun load(uuid: String): PostDraft? {
        val entity = dao.find(uuid) ?: return null
        if (now() - entity.updatedAt > DRAFT_TTL_MILLIS) {
            // 超过 30 天：视为未命中，顺手删掉过期行
            dao.delete(uuid)
            return null
        }
        return PostDraft(
            title = entity.title,
            content = entity.content,
            updatedAt = entity.updatedAt,
        )
    }

    override suspend fun save(uuid: String, title: String, content: String) {
        if (title.isBlank() && content.isBlank()) {
            // 空稿不落库：避免离开页面时产生一堆空行
            dao.delete(uuid)
            return
        }
        dao.upsert(
            PostDraftEntity(
                uuid = uuid,
                title = title,
                content = content,
                updatedAt = now(),
            ),
        )
        // 写完裁剪到容量上限，淘汰最旧的草稿
        dao.trim(MAX_DRAFTS)
    }

    override suspend fun delete(uuid: String) = dao.delete(uuid)

    override suspend fun count(): Int = dao.count()

    companion object {
        /** 草稿容量上限：最多保留最近 50 条。 */
        const val MAX_DRAFTS: Int = 50

        /** 草稿保鲜期：30 天，超期读取视为未命中。 */
        const val DRAFT_TTL_MILLIS: Long = 30L * 24 * 3_600_000L
    }
}
