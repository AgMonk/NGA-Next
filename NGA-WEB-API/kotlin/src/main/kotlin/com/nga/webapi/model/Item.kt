package com.nga.webapi.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 道具（商店 / 背包）只读模型，契约见 `NGA-WEB-API/documents/ItemApi.md` §2（`act=store`）/ §3（`act=list`）。
 *
 * 本层**只有只读查询**：购买 / 使用 / 购买并使用 / 赠送 / 堆叠 / 拆分 / 出售 / 挂售 / 兑换码 / 解锁
 * 一律不在接口层提供方法（对应 13.2 / 13.3 / 13.6 等写操作，本轮排除）。
 *
 * 响应形态（§2 / §3 实测）：信封 `data["0"]` 是数字键对象，键为数字的条目是道具，
 * 其余键（`itemInfo` / `currentPage` / `morePage`）是元信息。商店条目字段
 * `id/t_index/uid/count/price/time/trade_bit/bit/type/sub_type`；库存条目字段
 * `id/type/sub_type/bit/count/uid/time/data`。两类条目都在 `itemInfo` 包里按
 * `<type>_<subType>` 内联道具元信息（名称 / 说明 / 图标 / 购买权限）。
 */
object ItemBit {
    /** 是否能对用户使用。 */
    const val USE_ON_USER = 1

    /** 是否能堆叠。 */
    const val STACK = 2

    /** 是否能交易（可赠送）。 */
    const val STORE = 4

    /** 是否能购买。 */
    const val BUY = 8

    /** 是否能对主题使用。 */
    const val USE_ON_TOPIC = 16

    /** 是否能对回复使用。 */
    const val USE_ON_POST = 32

    /** 是否处于锁定状态。 */
    const val LOCK = 64

    /** 使用后是否消耗。 */
    const val CONSUME = 128

    /** 是否处于使用中状态。 */
    const val IN_USE = 256

    /** 使用时会变为使用状态。 */
    const val CAN_IN_USE = 512

    /** 是否在出售状态。 */
    const val IN_SELL = 1024

    /** 是否在生成兑换码状态。 */
    const val IN_CODE = 2048

    /** 是否可以用于其他用户。 */
    const val USE_ON_OTHER = 4096

    /** 只能购买同时使用（不能囤积）。 */
    const val BUY_AND_USE_ONLY = 8192
}

/** 道具大类 ID（官方 `userItem.js:5-25` 的 types 与 bit 注释；web-vite `ItemType` 同源）。 */
object ItemType {
    /** 激活码。 */
    const val ACTIVATION_CODE = 1

    /** 徽章。 */
    const val MEDAL = 2

    /** 对人（头像 / 功能类道具）。 */
    const val TO_USER = 3

    /** 未知 / 其他。 */
    const val UNKNOWN = 4

    /** 对贴（帖子礼物）。 */
    const val TO_REPLY = 5
}

/** 大类中文名（与官方 `_ITEM.list` 分组、web-vite `itemTypeLabel` 一致）。 */
fun itemTypeLabel(type: Int): String = when (type) {
    ItemType.ACTIVATION_CODE -> "激活码"
    ItemType.MEDAL -> "徽章"
    ItemType.TO_USER -> "对人"
    ItemType.UNKNOWN -> "其他"
    ItemType.TO_REPLY -> "对贴"
    else -> "类型$type"
}

/**
 * 道具元信息（`itemInfo` 包内 `<type>_<subType>` 条目）。
 *
 * [iconPath] 是相对站点的静态资源路径（`/static/res/ngabbs/...`），由 App 层按图床规则还原直连；
 * 徽章（type=2）在 `medal/` 目录，其余在 `nga_classic/items/`。
 */
data class ItemMeta(
    val type: Int,
    val subType: Int,
    val name: String,
    /** 说明（已剥离「徽章注释:」前缀）。 */
    val description: String,
    /** 图标文件名（如 `260.gif` / `5_20.png`）；缺省时按 `<type>_<subType>.png` 兜底。 */
    val icon: String,
    /** 购买权限说明（如「用户组为`Titan`」）；无则 null。 */
    val permission: String?,
    val iconPath: String,
)

/** 商店条目（`act=store`，§2 实测字段）。 */
data class StoreItem(
    val id: Long,
    val type: Int,
    val subType: Int,
    /** 库存数量（服务端返回的在售库存）。 */
    val count: Int,
    /** 标价（1/1000 铜币；`tradeBit` 位 0=1 表示以 N 币计价）。 */
    val price: Long,
    /** 交易位掩码：`trade_bit & 1` 为 N 币计价。 */
    val tradeBit: Int,
    /** 道具状态位掩码。 */
    val bit: Int,
    val meta: ItemMeta?,
) {
    /** 标价文案（对齐 web-vite `itemPriceText`）。 */
    val priceText: String get() = itemPriceText(price, tradeBit)
}

/** 背包条目（`act=list`，§3 实测字段）。 */
data class InventoryItem(
    val id: Long,
    val type: Int,
    val subType: Int,
    /** 持有数量。 */
    val count: Int,
    /** 道具状态位掩码。 */
    val bit: Int,
    val time: Long,
    val meta: ItemMeta?,
) {
    /** 状态标记文案（锁定 / 使用中 / 出售中 / 等待兑换）。 */
    val stateFlags: List<String> get() = itemStateFlags(bit)

    /**
     * 是否可用：未命中锁定 / 使用中 / 出售中 / 等待兑换任一标记即视为可用。
     * 只读浏览口径，不代表服务端允许使用。
     */
    val available: Boolean get() = stateFlags.isEmpty()
}

/** 列表分页（商店 / 背包共用）。 */
data class ItemListPage<T>(
    val items: List<T>,
    val currentPage: Int,
    /** 服务端是否还有下一页（`morePage`，实测布尔或 1；缺省即无下一页）。 */
    val morePage: Boolean,
)

/**
 * 道具列表包（`data["0"]` 数字键对象）解析。
 *
 * 容错口径：非数字键跳过（`itemInfo` / `currentPage` / `morePage`）；条目缺 `type`/`sub_type`
 * 且无 `t_index` 时按 0 归一；任何解析异常不抛出，坏行丢弃。
 */
object ItemBagParser {

    /** 解析商店列表。 */
    fun parseStore(bag: JsonObject): List<StoreItem> {
        val infos = bag["itemInfo"] as? JsonObject ?: JsonObject(emptyMap())
        return bag.entries.mapNotNull { (key, value) ->
            if (!key.isDigitsOnly()) return@mapNotNull null
            val o = value as? JsonObject ?: return@mapNotNull null
            val type = o.int("type") ?: 0
            val subType = o.int("sub_type") ?: 0
            val meta = parseItemMeta(infos["${type}_${subType}"] as? JsonObject, type, subType)
            StoreItem(
                id = o.long("id") ?: 0L,
                type = type,
                subType = subType,
                count = o.int("count") ?: 0,
                price = o.long("price") ?: 0L,
                tradeBit = o.int("trade_bit") ?: 0,
                bit = o.int("bit") ?: 0,
                meta = meta,
            )
        }.filter { it.id > 0 }
    }

    /** 解析背包列表。 */
    fun parseInventory(bag: JsonObject): List<InventoryItem> {
        val infos = bag["itemInfo"] as? JsonObject ?: JsonObject(emptyMap())
        return bag.entries.mapNotNull { (key, value) ->
            if (!key.isDigitsOnly()) return@mapNotNull null
            val o = value as? JsonObject ?: return@mapNotNull null
            val type = o.int("type") ?: 0
            val subType = o.int("sub_type") ?: 0
            val meta = parseItemMeta(infos["${type}_${subType}"] as? JsonObject, type, subType)
            InventoryItem(
                id = o.long("id") ?: 0L,
                type = type,
                subType = subType,
                count = o.int("count") ?: 0,
                bit = o.int("bit") ?: 0,
                time = o.long("time") ?: 0L,
                meta = meta,
            )
        }.filter { it.id > 0 }
    }

    /** 包内分页字段：当前页缺省回退调用方传入的 [page]；`morePage` 为布尔 true 或数字 1。 */
    fun pageOf(bag: JsonObject, page: Int): ItemListPage<Nothing> = ItemListPage(
        items = emptyList(),
        currentPage = bag.str("currentPage")?.toIntOrNull() ?: page,
        morePage = when (val mp = bag["morePage"]) {
            is JsonPrimitive -> mp.contentOrNull?.let { it == "1" || it == "true" } ?: false
            else -> false
        },
    )

    /**
     * 解析单条元信息。服务端 `itemInfo` 条目偶发带 `{data:[…]}` / `{data:{…}}` 包裹
     * （官方 `userItem.js:1054`），这里先解包再取字段。
     */
    internal fun parseItemMeta(raw: JsonObject?, type: Int, subType: Int): ItemMeta? {
        raw ?: return null
        val inner = unwrapItemInfo(raw) ?: return null
        val name = inner.str("name").orEmpty()
        val dscp = inner.str("dscp")
            ?.replace(Regex("^徽章注释[:：]\\s*"), "")
            ?.trim()
            .orEmpty()
        val icon = inner.str("icon").orEmpty()
        val permission = inner.str("permission_buy_store")
        val dir = if (type == ItemType.MEDAL) "medal" else "nga_classic/items"
        val file = icon.ifEmpty { "${type}_${subType}.png" }
        return ItemMeta(
            type = type,
            subType = subType,
            name = name,
            description = dscp,
            icon = icon,
            permission = permission,
            iconPath = "/static/res/ngabbs/$dir/$file",
        )
    }

    /** 解包 `{data:[…]}` / `{data:{…}}`；裸对象原样返回。 */
    private fun unwrapItemInfo(raw: JsonObject): JsonObject? {
        val data = raw["data"] ?: return raw
        return when (data) {
            is JsonArray -> data.firstOrNull() as? JsonObject
            is JsonObject -> data
            else -> raw
        }
    }
}

/**
 * 标价文案（对齐 web-vite `itemPriceText`，§2 / §15 实测）。
 *
 * `price` 单位是 1/1000 铜币；`tradeBit & 1` 为 1 时以 N 币计价。价格为整数时取整，
 * 否则保留两位小数（如便当 `10248` → `10.25 N币`）。
 */
fun itemPriceText(price: Long, tradeBit: Int): String {
    val unit = if (tradeBit and 1 != 0) "N币" else "铜币"
    val v = price / 1000.0
    val text = if (v == Math.floor(v)) v.toLong().toString() else String.format("%.2f", v)
    return "$text $unit"
}

/** 状态标记文案（对齐 web-vite `stateFlags` / 官方卡片提示，`userItem.js:226-250`）。 */
fun itemStateFlags(bit: Int): List<String> = buildList {
    if (bit and ItemBit.LOCK != 0) add("锁定")
    if (bit and ItemBit.IN_USE != 0) add("使用中")
    if (bit and ItemBit.IN_SELL != 0) add("出售中")
    if (bit and ItemBit.IN_CODE != 0) add("等待兑换")
}

// ---------- JSON 访问器（数字键对象的值可能是裸数字或字符串） ----------

private fun String.isDigitsOnly(): Boolean = isNotEmpty() && all { it.isDigit() }

private fun JsonObject.str(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.contentOrNull
}

private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
