package com.nga.next.data

import com.nga.webapi.api.TopicListApi
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.model.PrivilegePage
import com.nga.webapi.model.TopicListPage

/**
 * 版面 / 合集主题列表 + 列表内搜索（4.2–4.7）的薄封装。
 *
 * 抽接口是为了让 [com.nga.next.viewmodel.TopicListViewModel] 的状态机能在 JVM 单测里跑，
 * 不依赖真实网络；实现只做参数分流，不加工数据。
 */
interface TopicListRepository {

    /**
     * 列表页。**合集与版面是两套入口**：合集只能 `stid=`，版面只能 `fid=`。
     *
     * @param digestOnly 精华模式：版面走 `recommend=1`，合集走 `key=&content=36`
     *   （`TopicListApi.md` §2 / §11），两者不可互换。
     */
    suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
    ): TopicListPage

    /**
     * 列表内搜索（4.4 版面 / 4.6 合集）：[fid] 与 [stid] 互斥，
     * 服务端同传时 `stid` 会被静默忽略（`TopicListApi.md` §3.1），所以这里按调用方给的范围二选一。
     */
    suspend fun search(
        keyword: String,
        content: Int,
        fid: Long,
        stid: Long?,
        page: Int,
    ): TopicListPage

    /**
     * 版面权限页（`TopicListApi.md` §7）。
     *
     * **带默认实现返回空页**：既有 fake / 未接的实现不用改也能编译，弹窗按「无权限内容」展示；
     * 生产实现覆盖为接口调用。错误由 UI 层兜文案，仓库不吞异常。
     */
    suspend fun privileges(fid: Long): PrivilegePage = PrivilegePage(emptyList())
}

/** 生产实现：转发 [TopicListApi]。 */
class DefaultTopicListRepository(private val api: TopicListApi) : TopicListRepository {

    override suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
    ): TopicListPage = if (stid != null) {
        api.collectionList(stid = stid, page = page, orderBy = orderBy, digestOnly = digestOnly)
    } else {
        api.forumList(fid = fid, page = page, orderBy = orderBy, digestOnly = digestOnly)
    }

    override suspend fun search(
        keyword: String,
        content: Int,
        fid: Long,
        stid: Long?,
        page: Int,
    ): TopicListPage = if (stid != null) {
        api.search(key = keyword, content = content, stid = stid, page = page)
    } else {
        api.search(key = keyword, content = content, fids = listOf(fid), page = page)
    }

    override suspend fun privileges(fid: Long): PrivilegePage = api.viewPrivilege(fid)
}
