package com.nga.next.data

import com.nga.webapi.api.ItemApi
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.StoreItem

/**
 * 道具仓库（B2.8 商店 / B2.9 背包 + 写操作）。
 *
 * 只读：商店分页、背包分页。
 * 写操作仅：购买 [buy]、使用 [use]、购买并使用 [buyAndUse]；其它写操作不提供方法。
 *
 * 接口写操作保留默认空实现：既有只读测试替身（只覆盖 store/inventory）可继续编译；
 * 默认实现不发起请求、返回「操作成功」，业务路径必须由 [DefaultItemRepository] 转发到 [ItemApi]。
 */
interface ItemRepository {

    /** 商店道具分页；[type] 为 null / 0 表示不筛大类。 */
    suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem>

    /** 背包道具分页（当前登录账号）。 */
    suspend fun inventory(page: Int): ItemListPage<InventoryItem>

    /** 购买道具（§4，`act=buy`）：[id] 商店条目 ID，[count] 正整数。 */
    suspend fun buy(id: Long, count: Int = 1): String = "操作成功"

    /** 使用库存道具（§5，`act=use`）：[id] 库存道具 ID，[arg] 见 ItemUseLogic 口径。 */
    suspend fun use(id: Long, arg: String): String = "操作成功"

    /** 购买并使用（§15，`act=buy_and_use`）：[id] 商店条目 ID，[arg] 同 [use]。 */
    suspend fun buyAndUse(id: Long, arg: String): String = "操作成功"
}

class DefaultItemRepository(
    private val itemApi: ItemApi,
) : ItemRepository {

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> =
        itemApi.store(page, type)

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> =
        itemApi.inventory(page)

    override suspend fun buy(id: Long, count: Int): String = itemApi.buy(id, count)

    override suspend fun use(id: Long, arg: String): String = itemApi.use(id, arg)

    override suspend fun buyAndUse(id: Long, arg: String): String = itemApi.buyAndUse(id, arg)
}
