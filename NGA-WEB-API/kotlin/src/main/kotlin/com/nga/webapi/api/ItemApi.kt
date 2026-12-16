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
 * 道具只读查询（B2.8 商店 / B2.9 背包），契约见 `ItemApi.md` §2（`act=store`）/ §3（`act=list`）。
 *
 * **只读边界**：本类只提供商店列表与背包列表两个 GET 形态查询；购买、使用、购买并使用、赠送、
 * 堆叠、拆分、出售、挂售、兑换码、解锁等写操作**一律不提供方法**（对应 13.2 / 13.3 / 13.6 等，
 * 本轮排除）。调用方也不应经由本类发起任何会扣银币或改变道具状态的请求。
 *
 * 请求形态（官方 `userItem._get`，`userItem.js:767-769`）：
 * `POST /nuke.php?func=item&act=<ACT>&raw=3&__output=8`，业务参数放表单；
 * `__output=8` 为纯 JSON（GBK 字节直出，见 §1 输出形态实测）。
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

    private companion object {
        const val PATH = "/nuke.php"
    }
}
