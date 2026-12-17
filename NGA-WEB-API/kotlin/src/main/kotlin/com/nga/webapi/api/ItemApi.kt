package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.InventoryItem
import com.nga.webapi.model.ItemBagParser
import com.nga.webapi.model.ItemListPage
import com.nga.webapi.model.StoreItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * 道具接口：只读查询（B2.8 商店 / B2.9 背包）+ 13.4 / 13.6 写操作。
 *
 * **范围边界**：
 * - 只读：商店列表（`act=store`）、背包列表（`act=list`）；
 * - 13.4 写操作：堆叠/拆分 `stack`、出售 `sell`、挂售 `store_sell`、兑换码 `code`、解锁库存 `unlock`；
 * - 13.6 写操作：创建道具 `act=new`（`type`/`sub_type`/`uid`/`count`/`price`，`price` 缺省补 `0`）；
 * - 13.2 / 13.3 的购买、使用、赠送不在本类提供方法（已裁决排除）。
 *
 * 写操作沿用官方 `userItem._get` 的请求形态：`POST /nuke.php?func=item&act=<ACT>&raw=3`，
 * 业务参数放表单；**不传 `__output`**（ItemApi.md §7–§16 标注的官方口径）。响应按信封解析：
 * `error` 非 0 抛 [NgaApiException.ApiError]，成功取 `data[0]` 文案（无则「操作成功」）。
 *
 * 响应：信封 `data["0"]` 数字键对象（条目 + `itemInfo` 元信息包 + `currentPage` / `morePage`），
 * 解析归一在 [ItemBagParser]。
 */
class ItemApi(private val client: NgaClient) {

    /**
     * 商店道具列表（§2，实测全量 51 条/页、`morePage` 为真；`type` 不传即全量）。
     *
     * @param page 页码（正整数，从 1 起）
     * @param type 大类筛选（[ItemType] 常量）；null / 0 表示不筛选
     */
    suspend fun store(page: Int = 1, type: Int? = null): ItemListPage<StoreItem> = withContext(Dispatchers.IO) {
        val form = buildMap {
            put("page", page.coerceAtLeast(1).toString())
            if (type != null && type > 0) put("type", type.toString())
            put("actDscp", "buy")
        }
        val raw = client.postRaw(
            PATH,
            params = mapOf(
                "func" to "item",
                "act" to "store",
                "raw" to "3",
                "__output" to "8",
            ),
            form = form,
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val bag = (env.element as? JsonObject)?.let { it["0"] as? JsonObject ?: it }
            ?: throw NgaApiException.ParseError("store data 不是对象：${raw.take(120)}")
        val meta = ItemBagParser.pageOf(bag, page)
        ItemListPage(
            items = ItemBagParser.parseStore(bag),
            currentPage = meta.currentPage,
            morePage = meta.morePage,
        )
    }

    /**
     * 背包道具列表（§3，实测一页约 14 条；默认无 `morePage` 即到底）。
     *
     * @param page 页码（正整数，从 1 起）
     */
    suspend fun inventory(page: Int = 1): ItemListPage<InventoryItem> = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf(
                "func" to "item",
                "act" to "list",
                "raw" to "3",
                "__output" to "8",
            ),
            form = mapOf(
                "page" to page.coerceAtLeast(1).toString(),
                "actDscp" to "list",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val bag = (env.element as? JsonObject)?.let { it["0"] as? JsonObject ?: it }
            ?: throw NgaApiException.ParseError("list data 不是对象：${raw.take(120)}")
        val meta = ItemBagParser.pageOf(bag, page)
        ItemListPage(
            items = ItemBagParser.parseInventory(bag),
            currentPage = meta.currentPage,
            morePage = meta.morePage,
        )
    }

    // ------------------------------------------------------------ 13.4 写操作

    /**
     * 堆叠 / 拆分（§12，`act=stack`，`userItem.js:884-890,1002-1016`）。
     *
     * @param id 目标库存道具 ID
     * @param count `0` = 全库同类合并到 [id]；`> 0` = 从 [id] 拆出 [count] 张新独立 ID
     */
    suspend fun stack(id: Long, count: Int = 0): String = postWrite(
        act = "stack",
        form = mapOf("id" to id.toString(), "count" to count.coerceAtLeast(0).toString()),
    )

    /** 拆分（`stack` 的 `count > 0` 形态，§12 实测 `count=k` 拆出 k 张 count=1）。 */
    suspend fun split(id: Long, count: Int): String = stack(id, count.coerceAtLeast(1))

    /** 出售道具（§13，`act=sell`，`userItem.js:896-902`；`price` 缺省补 `0`）。 */
    suspend fun sell(id: Long, price: Int = 0): String = postWrite(
        act = "sell",
        form = mapOf("id" to id.toString(), "price" to price.coerceAtLeast(0).toString()),
    )

    /**
     * 挂售道具到商店（§9，`act=store_sell`，`userItem.js:856-863`）。
     *
     * @param useRepu 对应官方 `use_repu`：真值传 `1`，否则传空串 `''`
     */
    suspend fun storeSell(id: Long, price: Int = 0, useRepu: Boolean = false): String = postWrite(
        act = "store_sell",
        form = mapOf(
            "id" to id.toString(),
            "price" to price.coerceAtLeast(0).toString(),
            "use_repu" to if (useRepu) "1" else "",
        ),
    )

    /**
     * 兑换码使用形态（§8 `codeUse`，`userItem.js:817-821`）：表单 `code` + `use=1` + 可选 `arg`。
     */
    suspend fun codeUse(code: String, arg: String? = null): String = postWrite(
        act = "code",
        form = buildMap {
            put("code", code)
            put("use", "1")
            if (arg != null) put("arg", arg)
        },
    )

    /**
     * 兑换码操作形态（§8，`userItem.js:825-844`）：`id`（短数字 ID）与 `code` 二选一；
     * `multi` 为真时连同 `count` 一起传。
     */
    suspend fun codeExchange(id: String? = null, code: String? = null, multi: Int? = null, count: Int? = null): String {
        require(!id.isNullOrBlank() || !code.isNullOrBlank()) { "codeExchange 需要 id 或 code" }
        return postWrite(
            act = "code",
            form = buildMap {
                if (!id.isNullOrBlank()) put("id", id)
                if (!code.isNullOrBlank()) put("code", code)
                if (multi != null) {
                    put("multi", multi.toString())
                    if (count != null) put("count", count.toString())
                }
            },
        )
    }

    /** 解锁库存（§16，`act=unlock`，`userItem.js:960-962`）：JS 有 `uid` 传 `uid`，否则不传。 */
    suspend fun unlock(uid: Long? = null): String = postWrite(
        act = "unlock",
        form = if (uid != null && uid > 0L) mapOf("uid" to uid.toString()) else emptyMap(),
    )

    // ------------------------------------------------------------ 13.6 写操作

    /**
     * 创建道具（§7，`act=new`，`userItem.js:803-815`）：
     * `type`/`sub_type`/`uid`/`count`/`price`，`price` 缺省补 `0`。
     */
    suspend fun create(type: Int, subType: Int, uid: Long, count: Int, price: Int = 0): String = postWrite(
        act = "new",
        form = mapOf(
            "type" to type.toString(),
            "sub_type" to subType.toString(),
            "uid" to uid.toString(),
            "count" to count.toString(),
            "price" to price.coerceAtLeast(0).toString(),
        ),
    )

    /** 写请求统一形态：`func=item&act=<ACT>&raw=3`，业务参数放表单，响应按信封解析。 */
    private suspend fun postWrite(act: String, form: Map<String, String>): String {
        val raw = client.postRaw(
            PATH,
            params = mapOf(
                "func" to "item",
                "act" to act,
                "raw" to "3",
            ),
            form = form,
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        return env.textAt(0)?.takeIf { it.isNotBlank() } ?: "操作成功"
    }

    private companion object {
        const val PATH = "/nuke.php"
    }
}
