package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import com.nga.webapi.model.isPrivateMessageEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 提醒消息（9.1–9.4），契约见 `NoticeApi.md` + `00-conventions.md` §9.21/§9.24。
 *
 * - `get_all` 用 `__output=8`（官方 JS 只传 `raw=3`，但实测无 `__output` 时返回站点首页
 *   HTML，只有加 `__output=8` 才可达；不默认 11）。响应是**裸 JS 对象字面量**（键名无引号），
 *   [Envelope.parse] 的 LooseJson 会修。
 * - 分组结构：`data["0"]` 的数字键 `0/1/2` 是分组（回复/私信/系统），同层的
 *   `unread`/`lasttime` 是**标量不是分组**（遍历时按「值为数组或对象」过滤）。
 *   空提醒时 `data["0"]` 是**空串**。
 * - `time_limit` 无增量过滤（§9.21.1），未读判定由客户端本地水位承担（§9.24.1）。
 * - `clear`（`__act=del`）**不可逆**，维持 P3 不实测；客户端只按「发请求 + 报错透传」。
 */
class NoticeApi(private val client: NgaClient) {

    /** 拉取全量提醒并按官方 tab 规则归并成三分类。 */
    suspend fun getAll(): NoticeBox = withContext(Dispatchers.IO) {
        val raw = client.getRaw(
            PATH,
            params = mapOf(
                "__lib" to LIB,
                "__act" to "get_all",
                "__output" to "8",
                // 官方 JS「主动打开」传 1；实测与 lastgettime 一样都全量返回
                "time_limit" to "1",
            ),
            decode = DecodeMode.GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val data = env.element as? JsonObject
            ?: throw NgaApiException.ParseError("notice data 不是对象：${raw.take(120)}")

        // 空提醒：{"data":{"0":""}} → data["0"] 是空串，不是分组容器
        val groups = data["0"] as? JsonObject
        // unread/lasttime 与分组同层（在 data["0"] 容器里，§1 分组结构实测）
        val unread = (groups?.get("unread") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        val lasttime = (groups?.get("lasttime") as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L

        val reply = mutableListOf<NoticeItem>()
        val message = mutableListOf<NoticeItem>()
        val system = mutableListOf<NoticeItem>()

        for (groupKey in listOf("0", "1", "2")) {
            val g = groups?.get(groupKey) ?: continue
            // 组值双形态（§1 附带发现 2）：直接数组，或数字键包裹的对象；标量（unread/lasttime）跳过
            val entries: List<JsonObject> = when (g) {
                is JsonArray -> g.mapNotNull { it as? JsonObject }
                is JsonObject -> g.keys.mapNotNull { k -> g[k] as? JsonObject }
                else -> continue
            }
            for (item in entries) {
                // 分组键即 bit（0=回复 / 1=私信 / 2=系统）；条目上保留 bit，避免 tab 归并后丢失
                val notice = item.toNotice(bit = groupKey.toInt()) ?: continue
                // 官方 tab 归并（notification.js:238）：私信组中的 10/11/12 并入回复栏
                val bucket = when (groupKey) {
                    "0" -> reply
                    "1" -> if (notice.isPrivateMessageEvent()) reply else message
                    else -> system
                }
                bucket.add(notice)
            }
        }
        // 服务端组内按时间倒序（新在前）不稳定，客户端统一按时间倒序排
        val byTimeDesc: (MutableList<NoticeItem>) -> Unit = { it.sortByDescending { n -> n.time } }
        byTimeDesc(reply); byTimeDesc(message); byTimeDesc(system)
        NoticeBox(reply = reply, message = message, system = system, unread = unread, lasttime = lasttime)
    }

    /**
     * 清空提醒消息（9.2「清空远程」）：本地水位之上再发 `__act=del`。
     * **不可逆**且成功响应形态未实测（P3）——只透传错误，不解析返回内容。
     */
    suspend fun clear(): String = withContext(Dispatchers.IO) {
        val raw = client.postRaw(
            PATH,
            params = mapOf("__lib" to LIB),
            form = mapOf("__act" to "del", "__output" to "8"),
            decode = DecodeMode.GB18030,
        )
        Envelope.parse(raw).requireOk(raw)
        "操作成功"
    }

    /**
     * 单条回复提醒开关（9.4）：`no_hint=1` 关闭 / `0` 开启，tid 必填、pid=0 即主题级。
     * **无读状态接口**（`get_post_tag` 不存在，`NoticeApi.md` §4）——当前状态由调用方自行记忆
     * （或从楼层 `type` 位 6 按位与 64 读回）。
     */
    suspend fun setPostNotice(tid: Long, pid: Long = 0, noHint: Boolean): String =
        withContext(Dispatchers.IO) {
            val raw = client.postRaw(
                PATH,
                params = mapOf("__lib" to LIB, "__act" to "set_post_tag", "__output" to "3"),
                form = mapOf(
                    "no_hint" to if (noHint) "1" else "0",
                    "tid" to tid.toString(),
                    "pid" to pid.toString(),
                ),
                decode = DecodeMode.GB18030,
            )
            val env = Envelope.parse(raw).requireOk(raw)
            env.textAt(0) ?: "操作成功"
        }

    private companion object {
        const val PATH = "/nuke.php"
        const val LIB = "noti"
    }
}

// ---------- 解析细节（文件顶层私有） ----------

/** 条目：数字键取字段；type 缺失/非法的行丢弃（服务端有 `0:""` 形态的脏行）。 */
private fun JsonObject.toNotice(bit: Int): NoticeItem? {
    val type = longAt(0)?.toInt() ?: return null
    if (type <= 0) return null
    return NoticeItem(
        type = type,
        fid = longAt(1) ?: 0L,
        uid = longAt(3) ?: 0L,
        actorName = strAt(2),
        actorRef = strAt(4),
        subject = strAt(5),
        tid = longAt(6) ?: 0L,
        pid = longAt(7) ?: 0L,
        relatedPid = longAt(8) ?: 0L,
        time = longAt(9) ?: 0L,
        floor = longAt(10) ?: 0L,
        reason = strAt(11),
        category = strAt(13),
        bit = bit,
    )
}
