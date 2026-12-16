package com.nga.next.data

import com.nga.webapi.api.ItemApi
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.StoreItem

/**
 * 道具只读浏览仓库（B2.8 商店 / B2.9 背包）。
 *
 * 只做列表查询的拼装，不持有状态；**不暴露任何购买 / 使用 / 赠送 / 堆叠 / 拆分 / 出售 / 挂售 /
 * 兑换 / 解锁入口**——这些写操作在本轮全部排除，UI 上对应按钮为禁用 +「暂不支持」。
 */
interface ItemRepository {

    /** 商店道具分页；[type] 为 null / 0 表示不筛大类。 */
    suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem>

    /** 背包道具分页（当前登录账号）。 */
    suspend fun inventory(page: Int): ItemListPage<InventoryItem>
}

class DefaultItemRepository(
    private val itemApi: ItemApi,
) : ItemRepository {

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> =
        itemApi.store(page, type)

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> =
        itemApi.inventory(page)
}
