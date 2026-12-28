package com.nga.next.data

import com.nga.webapi.api.FavoriteApi
import com.nga.webapi.model.FavoriteFolderPage
import com.nga.webapi.model.TopicListPage

/**
 * 收藏仓库（10.1–10.9）：夹列表、夹内分页，以及新增的写操作。
 *
 * 抽成接口只为可测：VM 的状态机（空夹 / 未登录 / 翻页边界 / 收藏后刷新）用假实现就能覆盖，
 * 不必起 HTTP 服务。生产实现见 [DefaultFavoriteRepository]。
 */
interface FavoriteRepository {

    /** 收藏夹列表（当前账号；查他人传 uid）。 */
    suspend fun folders(page: Int = 1, uid: Long? = null): FavoriteFolderPage

    /** 夹内主题列表（分页）。`uid` 非空 = 看别人的公开夹（8.10）。 */
    suspend fun topics(favorId: Long, page: Int = 1, uid: Long? = null): TopicListPage

    /**
     * 收藏主题/楼层（10.3 / 10.9）。`folderId = -1` 表示随收藏新建夹；
     * `pid = 0` 是主楼，非 0 是该主题下的楼层。
     */
    suspend fun add(folderId: Long, tid: Long, pid: Long = 0): String

    /**
     * 批量取消收藏（10.4）。键与 add 同构：裸 `tid` 删主楼那条、`<tid>_<pid>` 删楼层那条。
     */
    suspend fun remove(folderId: Long, keys: List<String>, page: Int = 1): String

    /** 改夹（10.5）：`opt` 位掩码 1=公开、2=默认；`name` 空串=不改名。 */
    suspend fun modifyFolder(folderId: Long, name: String = "", opt: Int): String

    /** 删除夹（10.6），不可逆。 */
    suspend fun deleteFolder(folderId: Long): String
}

/**
 * 直接转发 [FavoriteApi]。
 *
 * 写操作成功后不主动刷 `favor` 缓存：夹内列表与主题页都由界面显式重载（D20 每个展示页都有手动刷新），
 * 且 `tpcurl` 里的 `fav=` 标记是随列表请求下发的，重载一次就同步了。
 */
class DefaultFavoriteRepository(private val api: FavoriteApi) : FavoriteRepository {

    override suspend fun folders(page: Int, uid: Long?): FavoriteFolderPage = api.folderList(page, uid)

    override suspend fun topics(favorId: Long, page: Int, uid: Long?): TopicListPage =
        api.favorTopics(favorId, page, uid)

    override suspend fun add(folderId: Long, tid: Long, pid: Long): String = api.addTopic(folderId, tid, pid)

    override suspend fun remove(folderId: Long, keys: List<String>, page: Int): String =
        api.removeTopics(folderId, keys, page)

    override suspend fun modifyFolder(folderId: Long, name: String, opt: Int): String =
        api.modifyFolder(folderId, name, opt)

    override suspend fun deleteFolder(folderId: Long): String = api.deleteFolder(folderId)
}