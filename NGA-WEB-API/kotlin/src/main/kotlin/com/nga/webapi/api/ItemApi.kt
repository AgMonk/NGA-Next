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
 * 道具接口：只读查询（B2.8 商店 / B2.9 背包）+ 购买 / 使用 / 购买并使用。
 *
 * **范围边界**：
 * - 只读：商店列表（`act=store`）、背包列表（`act=list`）；
 * - 写操作仅提供购买 / 使用 / 购买并使用：`buy`、`use`、`buy_and_use`（§4 / §5 / §15）；
 * - 其它写操作（堆叠/拆分、出售、挂售、兑换码、解锁库存、创建道具、赠送等）不提供方法。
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

    // ------------------------------------------------------------ 写操作：仅购买 / 使用 / 购买并使用

    /**
     * 购买道具（§4，`act=buy`，`userItem.js:911-917`）：`id` 为商店条目 ID，`count` 缺省补 `1`。
     *
     * 对人 / 对贴道具只能走 [buyAndUse]；单独 buy 会被服务端拒绝「只能购买时当场使用」。
     */
    suspend fun buy(id: Long, count: Int = 1): String = postWrite(
        act = "buy",
        form = mapOf("id" to id.toString(), "count" to count.coerceAtLeast(1).toString()),
    )

    /**
     * 使用库存道具（§5，`act=use`，`userItem.js:879-882`）：`id` 为库存道具 ID。
     *
     * [arg] 由道具大类决定：对人 / 激活码 / 徽章为目标 uid；对贴为 `<tid>\t<pid>\t<recommend>`。
     */
    suspend fun use(id: Long, arg: String): String = postWrite(
        act = "use",
        form = mapOf("id" to id.toString(), "arg" to arg),
    )

    /**
     * 购买并使用（§15，`act=buy_and_use`，`userItem.js:919-924`）：`id` 为商店条目 ID。
     *
     * [arg] 形态同 [use]；成功后直接消耗不入背包。
     */
    suspend fun buyAndUse(id: Long, arg: String): String = postWrite(
        act = "buy_and_use",
        form = mapOf("id" to id.toString(), "arg" to arg),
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
