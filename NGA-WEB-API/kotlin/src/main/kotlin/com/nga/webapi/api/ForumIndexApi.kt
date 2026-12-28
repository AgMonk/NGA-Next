package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.Envelope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import com.nga.webapi.model.ForumEntry
import com.nga.webapi.model.ForumGroup
import com.nga.webapi.model.ForumSubGroup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 首页版面索引（`ResourceApi.md` §1，D21）。
 *
 * `GET /nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`。三个容易踩的点：
 *
 * 1. **编码是 GBK**：与 `__output=11` 的真 UTF-8 不同，`__output=1` 这条实际回 GBK
 *    （2026-12-14 抓 43308 B 实测：按 UTF-8 解出 5058 个替换字符），所以走
 *    [DecodeMode.UTF8_STRICT_THEN_GB18030]——先按 UTF-8 严格解，失败再退 GB18030，
 *    两种节点都能吃下。
 * 2. **整体被 `window.script_muti_get_var_store=` 包着**，剥壳交给 `LooseJson`。
 * 3. **层级不稳**：`data["0"].all` 可能是对象（键=分组 id）也可能是数组；子组、
 *    版面项同样两种形态都可能出现；版面项的字段可能来自具名键，也可能来自数字键
 *    （`0`=fid、`1`=name）。
 *
 * 合集条目只有 `stid`、没有 `fid`，且**不带 `bit`**——判合集只能用 `stid`。
 */
class ForumIndexApi(private val client: NgaClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun index(): List<ForumGroup> {
        val raw = client.getRaw(
            path = NUKE_PATH,
            params = mapOf(
                "__lib" to "nga_index",
                "__act" to "get_all_forums",
                "__output" to "1",
            ),
            decode = DecodeMode.UTF8_STRICT_THEN_GB18030,
        )
        val env = Envelope.parse(raw).requireOk(raw)
        val root = env.data ?: throw NgaApiException.ParseError("nga_index data")
        // 正常形态是 data["0"].all；个别镜像会直接给 data.all
        val all = (root["0"] as? JsonObject)?.get("all") ?: root["all"]
        return parseAll(all)
    }

    /** 供缓存复用：把 [ForumGroup] 列表序列化回字符串（`ForumIndexRepository` 用）。 */
    fun encode(groups: List<ForumGroup>): String = json.encodeToString(groups)

    fun decode(payload: String): List<ForumGroup> =
        runCatching { json.decodeFromString<List<ForumGroup>>(payload) }.getOrDefault(emptyList())

    companion object {

        private const val NUKE_PATH = "/nuke.php"

        /** `all` 子树 → 分组列表。对象形态的键当分组 id 兜底。 */
        fun parseAll(all: JsonElement?): List<ForumGroup> =
            entriesOf(all).mapNotNull { (key, value) -> groupOf(key, value) }

        private fun entriesOf(element: JsonElement?): List<Pair<String, JsonElement>> = when (element) {
            null, JsonNull -> emptyList()
            is JsonObject -> element.entries.map { it.key to it.value }
            is JsonArray -> element.mapIndexed { index, value -> index.toString() to value }
            else -> emptyList()
        }

        private fun groupOf(key: String, element: JsonElement): ForumGroup? {
            val obj = element as? JsonObject ?: return null
            val subGroups = entriesOf(obj["content"]).mapNotNull { (_, sub) -> subGroupOf(sub) }
            val id = str(obj["id"]) ?: key
            val name = str(obj["name"]).orEmpty()
            if (name.isEmpty() && subGroups.isEmpty()) return null
            return ForumGroup(id = id, name = name, subGroups = subGroups)
        }

        private fun subGroupOf(element: JsonElement): ForumSubGroup? {
            val obj = element as? JsonObject ?: return null
            val forums = entriesOf(obj["content"]).mapNotNull { (_, item) -> entryOf(item) }
            if (forums.isEmpty()) return null
            return ForumSubGroup(name = str(obj["name"]).orEmpty(), forums = forums)
        }

        private fun entryOf(element: JsonElement): ForumEntry? {
            val obj = element as? JsonObject ?: return null
            val fid = long(obj["fid"]) ?: long(obj["0"])
            val stid = long(obj["stid"])
            val name = str(obj["name"]) ?: str(obj["1"]).orEmpty()
            if (fid == null && stid == null) return null
            return ForumEntry(
                fid = fid,
                stid = stid,
                name = name,
                nameS = str(obj["nameS"]),
                info = str(obj["info"]),
                bit = long(obj["bit"])?.toInt(),
            )
        }

        private fun str(element: JsonElement?): String? =
            (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }

        private fun long(element: JsonElement?): Long? =
            (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.toLongOrNull()
    }
}
