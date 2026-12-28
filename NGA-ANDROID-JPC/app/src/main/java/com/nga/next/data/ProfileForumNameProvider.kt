package com.nga.next.data

import com.nga.webapi.api.TopicListApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * 画像分析用的版面名解析器：把记录里的 `fid` 解析为实际版面名。
 *
 * 实现会缓存解析结果，供抓取时写入 [ActivityRecord.forumName] 以及旧报告回填复用。
 */
fun interface ProfileForumNameProvider {
    /** 返回可展示的版面名；未知 / 解析失败时可返回空串（调用方按 `版面 <fid>` 兜底）。 */
    suspend fun nameOf(fid: Long): String

    companion object {
        val NONE: ProfileForumNameProvider = ProfileForumNameProvider { "" }
    }
}

/**
 * 旧版解析失败时写入的兜底文案（`版面 <fid>` / `个人版面 <stid>` / `未知版面`）不是真实版面名：
 * 旧报告回填时遇到它们要继续尝试解析，新抓取也不应把兜底文案当作成功结果。
 */
internal fun isUnresolvedForumName(fid: Long, name: String): Boolean {
    val n = name.trim()
    if (n.isEmpty()) return true
    return n == "未知版面" || n == "版面 $fid" || (fid < 0L && n == "个人版面 ${-fid}")
}

/**
 * 生产实现：
 * 1. 先用 `nga_index` 全部版面索引构建 `fid → 名称` 与 `stid → 名称` 映射（12h 缓存复用）；
 * 2. 索引缺失的 fid（合集内子版面如 510495 国服 / 510552 提问求助、专区负 fid 如 -195362
 *    少前2：追放都不在索引里）按 `thread.php?fid=<fid>` 的 `__F.name` 解析并缓存，
 *    **正负 fid 一视同仁**（负 fid 是版面，不要先当 stid 查）；
 * 3. 仅当 `fid < 0` 且 `thread.php?fid=` 也失败时，再按 `stid = -fid` 兜底查一次合集名；
 *    仍失败则回退「个人版面 <stid>」/「版面 <fid>」（兜底值不写入成功缓存）。
 */
class NgaProfileForumNameProvider(
    private val forumIndexRepository: ForumIndexRepository,
    private val topicListApi: TopicListApi,
) : ProfileForumNameProvider {

    private val mutex = Mutex()

    @Volatile
    private var indexLoaded: Boolean = false

    @Volatile
    private var fidNames: Map<Long, String> = emptyMap()

    @Volatile
    private var stidNames: Map<Long, String> = emptyMap()

    /** 已解析出的最终名称（含合集 / 个人版面兜底）。 */
    private val resolved = ConcurrentHashMap<Long, String>()

    /** 按 stid 单查得到的合集名。 */
    private val fetchedStidNames = ConcurrentHashMap<Long, String>()

    override suspend fun nameOf(fid: Long): String {
        resolved[fid]?.takeIf { it.isNotBlank() }?.let { return it }
        ensureIndexLoaded()

        val direct = fidNames[fid]?.takeIf { it.isNotBlank() }
        if (direct != null) {
            resolved[fid] = direct
            return direct
        }

        // 索引缺失：按 fid 单查版面信息（正负 fid 都是版面；__F.name 为实际版面名）
        val fetched = fetchForumName(fid)
        if (!fetched.isNullOrBlank()) {
            resolved[fid] = fetched
            return fetched
        }

        if (fid < 0L) {
            // 真正的合集（−stid）兜底：thread.php?fid=-stid 失败后再按 stid 查合集名
            val stid = -fid
            val collection = stidNames[stid]?.takeIf { it.isNotBlank() }
                ?: fetchedStidNames[stid]?.takeIf { it.isNotBlank() }
                ?: fetchStidName(stid)
            if (!collection.isNullOrBlank()) {
                resolved[fid] = collection
                return collection
            }
            return "个人版面 $stid"
        }

        return if (fid == 0L) "未知版面" else "版面 $fid"
    }

    /** 单查版面名；请求失败 / `__F.name` 为空时返回 null（不缓存失败结果，后续可重试）。 */
    private suspend fun fetchForumName(fid: Long): String? {
        val name = runCatching {
            topicListApi.forumList(fid, page = 1).forumName?.takeIf { it.isNotBlank() }
        }.getOrNull()
        return name?.takeIf { it.isNotBlank() }
    }

    private suspend fun ensureIndexLoaded() {
        if (indexLoaded) return
        mutex.withLock {
            if (indexLoaded) return
            val groups = runCatching { forumIndexRepository.load() }.getOrNull() ?: return
            val fidMap = HashMap<Long, String>()
            val stidMap = HashMap<Long, String>()
            for (group in groups) {
                for (sub in group.subGroups) {
                    for (entry in sub.forums) {
                        val name = entry.name.takeIf { it.isNotBlank() } ?: continue
                        entry.fid?.let { fid -> if (fidMap[fid].isNullOrBlank()) fidMap[fid] = name }
                        entry.stid?.let { stid -> if (stidMap[stid].isNullOrBlank()) stidMap[stid] = name }
                    }
                }
            }
            fidNames = fidMap
            stidNames = stidMap
            indexLoaded = true
        }
    }

    /** 单查合集名；`thread.php?stid=` 返回空 `__F`（个人版面）或请求失败时返回 null。 */
    private suspend fun fetchStidName(stid: Long): String? {
        val name = runCatching {
            val page = topicListApi.collectionList(stid, page = 1)
            page.collectionName?.takeIf { it.isNotBlank() }
                ?: page.forumName?.takeIf { it.isNotBlank() }
        }.getOrNull()
        if (!name.isNullOrBlank()) fetchedStidNames[stid] = name
        return name
    }
}