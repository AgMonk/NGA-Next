package com.nga.next.data

import com.nga.webapi.api.ItemApi
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.StoreItem

/**
 * 道具仓库（B2.8 商店 / B2.9 背包 + 13.4 写操作）。
 *
 * 只读：商店分页、背包分页。
 * 13.4 写操作：堆叠/拆分 [stack]/[split]、出售 [sell]、挂售 [storeSell]、
 * 兑换码 [codeUse]/[codeExchange]、解锁库存 [unlock]。
 * 13.2 / 13.3 的购买、使用、赠送不在本仓库提供方法（已裁决排除）。
 *
 * 接口写操作保留默认空实现：既有只读测试替身（只覆盖 store/inventory）可继续编译；
 * 默认实现不发起请求、返回「操作成功」，业务路径必须由 [DefaultItemRepository] 转发到 [ItemApi]。
 */
interface ItemRepository {

    /** 商店道具分页；[type] 为 null / 0 表示不筛大类。 */
    suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem>

    /** 背包道具分页（当前登录账号）。 */
    suspend fun inventory(page: Int): ItemListPage<InventoryItem>

    /**
     * 堆叠 / 拆分（§12，`act=stack`）。
     *
     * @param id 目标库存道具 ID
     * @param count `0` = 全库同类合并到 [id]；`> 0` = 从 [id] 拆出 [count] 张新独立 ID
     */
    suspend fun stack(id: Long, count: Int = 0): String = "操作成功"

    /** 拆分（`stack` 的 `count > 0` 形态，§12）：从 [id] 拆出 [count] 张新独立 ID。 */
    suspend fun split(id: Long, count: Int): String = stack(id, count)

    /** 出售道具（§13，`act=sell`）；[price] 缺省补 `0`。 */
    suspend fun sell(id: Long, price: Int = 0): String = "操作成功"

    /**
     * 挂售道具到商店（§9，`act=store_sell`）。
     *
     * @param useRepu 对应官方 `use_repu`：真值传 `1`，否则传空串 `''`
     */
    suspend fun storeSell(id: Long, price: Int = 0, useRepu: Boolean = false): String = "操作成功"

    /** 兑换码使用形态（§8 `codeUse`）：表单 `code` + `use=1` + 可选 [arg]。 */
    suspend fun codeUse(code: String, arg: String? = null): String = "操作成功"

    /**
     * 兑换码操作形态（§8）：[id]（短数字 ID）与 [code] 二选一；
     * [multi] 为真时连同 [count] 一起传。
     */
    suspend fun codeExchange(
        id: String? = null,
        code: String? = null,
        multi: Int? = null,
        count: Int? = null,
    ): String = "操作成功"

    /** 解锁库存（§16，`act=unlock`）：[uid] 非空且 > 0 时带上，否则不传。 */
    suspend fun unlock(uid: Long? = null): String = "操作成功"
}

class DefaultItemRepository(
    private val itemApi: ItemApi,
) : ItemRepository {

    override suspend fun store(page: Int, type: Int?): ItemListPage<StoreItem> =
        itemApi.store(page, type)

    override suspend fun inventory(page: Int): ItemListPage<InventoryItem> =
        itemApi.inventory(page)

    override suspend fun stack(id: Long, count: Int): String = itemApi.stack(id, count)

    override suspend fun split(id: Long, count: Int): String = itemApi.split(id, count)

    override suspend fun sell(id: Long, price: Int): String = itemApi.sell(id, price)

    override suspend fun storeSell(id: Long, price: Int, useRepu: Boolean): String =
        itemApi.storeSell(id, price, useRepu)

    override suspend fun codeUse(code: String, arg: String?): String =
        itemApi.codeUse(code, arg)

    override suspend fun codeExchange(
        id: String?,
        code: String?,
        multi: Int?,
        count: Int?,
    ): String = itemApi.codeExchange(id, code, multi, count)

    override suspend fun unlock(uid: Long?): String = itemApi.unlock(uid)
}
