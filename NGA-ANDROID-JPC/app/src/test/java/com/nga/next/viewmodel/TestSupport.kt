package com.nga.next.viewmodel

import com.nga.next.data.FavoriteRepository
import com.nga.next.data.SearchHistoryKind
import com.nga.next.data.SearchHistoryRepository
import com.nga.next.data.SearchRepository
import com.nga.next.data.UserRepository
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.FavoriteFolderPage
import com.nga.webapi.model.ForumSearchItem
import com.nga.webapi.model.OldName
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail
import com.nga.next.data.UserSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** `viewModelScope` 跑在 `Dispatchers.Main` 上，JVM 单测必须换掉它。 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {

    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

internal fun topic(tid: Long) = TopicSummary(tid = tid, subject = "主题$tid")

/**
 * 造分页。[raw] 是 `__T` 原始行数（判断有没有下一页的唯一依据），故意与 [tids] 条数解耦，
 * 便于测「模型丢了行但服务端还有下一行」的情况。
 */
internal fun topicPage(page: Int = 1, raw: Int = 1, vararg tids: Long) = TopicListPage(
    items = tids.map { topic(it) },
    totalRows = 3_770_576,
    rowsPage = 35,
    page = page,
    rawRowCount = raw,
    forumName = "网事杂谈",
)

internal fun folder(
    id: Long = 72,
    name: String = "默认收藏夹",
    type: Int = 2,
    length: Int = 3,
    default: Int = 1,
) = FavoriteFolder(
    id = id,
    type = type,
    name = name,
    length = length,
    default = default,
)

internal fun user(uid: Long = 10000003, changed: Int = 0) = UserDetail(
    uid = uid,
    username = "测试用户乙",
    usernameChanged = changed,
)

data class SearchCall(val keyword: String, val content: Int, val fids: List<Long>, val stid: Long?, val page: Int)

class FakeSearchRepository(
    var onTopics: suspend (keyword: String, content: Int, fids: List<Long>, stid: Long?, page: Int) -> TopicListPage =
        { _, _, _, _, page -> topicPage(page = page, raw = 35, tids = longArrayOf(1001)) },
    var onForums: suspend (keyword: String, page: Int) -> List<ForumSearchItem> = { _, _ -> emptyList() },
    var onUid: suspend (username: String) -> Long = { 0L },
) : SearchRepository {

    val topicsCalls = mutableListOf<SearchCall>()
    val forumCalls = mutableListOf<Pair<String, Int>>()
    val uidCalls = mutableListOf<String>()

    override suspend fun topics(
        keyword: String,
        content: Int,
        fids: List<Long>,
        stid: Long?,
        page: Int,
    ): TopicListPage {
        topicsCalls += SearchCall(keyword, content, fids, stid, page)
        return onTopics(keyword, content, fids, stid, page)
    }

    override suspend fun forums(keyword: String, page: Int): List<ForumSearchItem> {
        forumCalls += keyword to page
        return onForums(keyword, page)
    }

    override suspend fun resolveUidByUsername(username: String): Long {
        uidCalls += username
        return onUid(username)
    }
}

/** 搜索历史假实现：记录三类调用，可预置历史。 */
class FakeSearchHistoryRepository(
    initial: Map<SearchHistoryKind, List<String>> = emptyMap(),
) : SearchHistoryRepository {
    val recorded = mutableListOf<Pair<SearchHistoryKind, String>>()
    val cleared = mutableListOf<SearchHistoryKind>()
    private val store = initial.mapValues { it.value.toMutableList() }.toMutableMap()

    override fun observe(kind: SearchHistoryKind, limit: Int) =
        kotlinx.coroutines.flow.MutableStateFlow(store[kind].orEmpty().take(limit))

    override suspend fun record(kind: SearchHistoryKind, keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        recorded += kind to kw
        val list = store.getOrPut(kind) { mutableListOf() }
        list.remove(kw)
        list.add(0, kw)
        if (list.size > SearchHistoryRepository.MAX_PER_KIND) {
            while (list.size > SearchHistoryRepository.MAX_PER_KIND) list.removeAt(list.lastIndex)
        }
    }

    override suspend fun delete(kind: SearchHistoryKind, keyword: String) {
        store[kind]?.remove(keyword.trim())
    }

    override suspend fun clear(kind: SearchHistoryKind) {
        cleared += kind
        store[kind]?.clear()
    }
}

class FakeFavoriteRepository(
    var onFolders: suspend (page: Int, uid: Long?) -> FavoriteFolderPage =
        { _, _ -> FavoriteFolderPage(listOf(folder())) },
    var onTopics: suspend (favorId: Long, page: Int, uid: Long?) -> TopicListPage =
        { _, page, _ -> topicPage(page = page, raw = 20, tids = longArrayOf(2001)) },
) : FavoriteRepository {

    val folderCalls = mutableListOf<Pair<Int, Long?>>()
    val topicCalls = mutableListOf<Triple<Long, Int, Long?>>()

    override suspend fun folders(page: Int, uid: Long?): FavoriteFolderPage {
        folderCalls += page to uid
        return onFolders(page, uid)
    }

    override suspend fun topics(favorId: Long, page: Int, uid: Long?): TopicListPage {
        topicCalls += Triple(favorId, page, uid)
        return onTopics(favorId, page, uid)
    }

    // --- 写操作（10.3–10.9）：默认成功，记录调用参数 ---

    var onAdd: suspend (folderId: Long, tid: Long, pid: Long) -> String = { _, _, _ -> "操作成功" }
    var onRemove: suspend (folderId: Long, keys: List<String>, page: Int) -> String =
        { _, _, _ -> "操作成功" }
    var onModify: suspend (folderId: Long, name: String, opt: Int) -> String = { _, _, _ -> "操作成功" }
    var onDelete: suspend (folderId: Long) -> String = { "操作成功" }

    data class AddCall(val folderId: Long, val tid: Long, val pid: Long)
    data class RemoveCall(val folderId: Long, val keys: List<String>, val page: Int)
    data class ModifyCall(val folderId: Long, val name: String, val opt: Int)

    val addCalls = mutableListOf<AddCall>()
    val removeCalls = mutableListOf<RemoveCall>()
    val modifyCalls = mutableListOf<ModifyCall>()
    val deleteCalls = mutableListOf<Long>()

    override suspend fun add(folderId: Long, tid: Long, pid: Long): String {
        addCalls += AddCall(folderId, tid, pid)
        return onAdd(folderId, tid, pid)
    }

    override suspend fun remove(folderId: Long, keys: List<String>, page: Int): String {
        removeCalls += RemoveCall(folderId, keys, page)
        return onRemove(folderId, keys, page)
    }

    override suspend fun modifyFolder(folderId: Long, name: String, opt: Int): String {
        modifyCalls += ModifyCall(folderId, name, opt)
        return onModify(folderId, name, opt)
    }

    override suspend fun deleteFolder(folderId: Long): String {
        deleteCalls += folderId
        return onDelete(folderId)
    }
}

class FakeUserRepository(
    var onInfo: suspend (uid: Long) -> UserDetail = { user(it) },
    var onOldNames: suspend (uid: Long) -> List<OldName> = { listOf(OldName(1_700_000_000, "旧名银石")) },
    var onTopics: suspend (uid: Long, page: Int, fid: Long?) -> TopicListPage =
        { _, page, _ -> topicPage(page = page, raw = 20, tids = longArrayOf(3001)) },
    var onReplies: suspend (uid: Long, page: Int, fid: Long?) -> TopicListPage =
        { _, page, _ -> topicPage(page = page, raw = 20, tids = longArrayOf(3002)) },
    var onToggleBlock: suspend (selfUid: Long, targetUid: Long, block: Boolean) -> BlockConfig =
        { _, _, _ -> BlockConfig() },
    var onToggleFollow: suspend (targetUid: Long, follow: Boolean) -> String =
        { _, follow -> if (follow) "关注成功" else "已取消关注" },
    var onSignature: suspend (uid: Long, force: Boolean) -> String? = { _, _ -> null },
    var onIpLocation: suspend (uid: Long, force: Boolean) -> String? = { _, _ -> null },
) : UserRepository {

    val infoCalls = mutableListOf<Long>()
    val oldNameCalls = mutableListOf<Long>()
    val topicsCalls = mutableListOf<Pair<Long, Int>>()
    val repliesCalls = mutableListOf<Pair<Long, Int>>()
    /** 7.17 本版范围：每次主题 / 回复检索透传的 `fid`（null = 全站）。 */
    val topicsForumCalls = mutableListOf<Long?>()
    val topicsDigestCalls = mutableListOf<Boolean>()
    val repliesForumCalls = mutableListOf<Long?>()
    val toggleBlockCalls = mutableListOf<Triple<Long, Long, Boolean>>()
    val toggleFollowCalls = mutableListOf<Pair<Long, Boolean>>()
    val signatureCalls = mutableListOf<Pair<Long, Boolean>>()
    val ipLocationCalls = mutableListOf<Pair<Long, Boolean>>()
    val invalidateCacheCalls = mutableListOf<Long>()

    /** 概要快照接缝（8.15：可钉住 `fromHtml` 标记与快照本体）；默认走 [onInfo]。 */
    var onInfoSnapshot: suspend (uid: Long, force: Boolean) -> UserSnapshot = { uid, _ ->
        UserSnapshot(info(uid), version = System.currentTimeMillis(), fromCache = false)
    }

    override suspend fun infoSnapshot(uid: Long, force: Boolean): UserSnapshot = onInfoSnapshot(uid, force)

    override suspend fun info(uid: Long): UserDetail {
        infoCalls += uid
        return onInfo(uid)
    }

    override suspend fun oldNames(uid: Long): List<OldName> {
        oldNameCalls += uid
        return onOldNames(uid)
    }

    override suspend fun topics(uid: Long, page: Int, fid: Long?, recommend: Boolean): TopicListPage {
        topicsCalls += uid to page
        topicsForumCalls += fid
        topicsDigestCalls += recommend
        return onTopics(uid, page, fid)
    }

    override suspend fun replies(uid: Long, page: Int, fid: Long?): TopicListPage {
        repliesCalls += uid to page
        repliesForumCalls += fid
        return onReplies(uid, page, fid)
    }

    override suspend fun toggleBlock(selfUid: Long, targetUid: Long, block: Boolean): BlockConfig {
        toggleBlockCalls += Triple(selfUid, targetUid, block)
        return onToggleBlock(selfUid, targetUid, block)
    }

    override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String {
        toggleFollowCalls += targetUid to follow
        return onToggleFollow(targetUid, follow)
    }

    override suspend fun signature(uid: Long, force: Boolean): String? {
        signatureCalls += uid to force
        return onSignature(uid, force)
    }

    override suspend fun ipLocationCached(uid: Long, force: Boolean): String? {
        ipLocationCalls += uid to force
        return onIpLocation(uid, force)
    }

    override suspend fun invalidateUserCache(uid: Long) {
        invalidateCacheCalls += uid
    }
}
