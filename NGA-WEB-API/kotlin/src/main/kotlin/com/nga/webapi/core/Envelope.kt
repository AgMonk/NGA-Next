package com.nga.webapi.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * NGA 响应信封：`{"error":0,"data":{...},"time":...}`、
 * `{"error":{"code":2048,"message":"..."}}`，或 `{"error":{"0":"你今天已经签到了..."}}`。
 *
 * `data` 可能是对象（大多数 `.php` 接口）**也可能是数组**（`check_in` 的 `__output=11`），
 * 所以这里保留原始 [element]，业务层按需取 [data]（对象）或 [array]（数组）。
 */
data class Envelope(
    val code: Int,
    val message: String?,
    val element: JsonElement?,
) {
    val isOk: Boolean get() = code == 0

    /** `data` 是对象时的视图；数组形态请用 [array]。 */
    val data: JsonObject? get() = element as? JsonObject

    /** `data` 是数组时的视图。 */
    val array: List<JsonElement>? get() = element as? kotlinx.serialization.json.JsonArray

    /** 取 `data[k]` 的字符串值（数字键对象与数组都按索引取）；`null` / 缺字段都返回 null。 */
    fun textAt(index: Int): String? = when (val e = element) {
        is kotlinx.serialization.json.JsonArray -> e.getOrNull(index).textOrNull()
        is JsonObject -> e[index.toString()].textOrNull()
        else -> null
    }

    /** 取 `data[k]` 的对象值（数组下标或数字键）。 */
    fun objectAt(index: Int): JsonObject? = when (val e = element) {
        is kotlinx.serialization.json.JsonArray -> e.getOrNull(index) as? JsonObject
        is JsonObject -> e[index.toString()] as? JsonObject
        else -> null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * @throws NgaApiException.ParseError 当响应既不是 JSON 也不是可修复的裸字面量。
         *         文案里带 body 前 80 字符：线上出这种错基本都是「打到了不返 JSON 的节点」
         *         或「反代返回 HTML 错误页」，没有摘要就只能盲猜。
         */
        fun parse(raw: String): Envelope {
            val normalized = LooseJson.normalize(raw)
            val root = try {
                json.parseToJsonElement(normalized).jsonObject
            } catch (e: Exception) {
                val head = normalized.take(80).replace(Regex("\\s+"), " ")
                val tail = normalized.takeLast(40).replace(Regex("\\s+"), " ")
                throw NgaApiException.ParseError("envelope(len=${normalized.length}, head=$head, tail=$tail)", e)
            }
            return of(root)
        }

        /** 从已解析的 JSON 根对象构造（`data` 已被上游转成 `JsonObject` 时用这个）。 */
        fun of(root: JsonObject): Envelope {
            val errorEl = root["error"]
            val msg = (root["__MESSAGE"] ?: root["message"])?.jsonPrimitive?.content

            var code: Int
            var detail: String?
            when (errorEl) {
                null -> { code = 0; detail = null }
                is JsonObject -> {
                    // `error:{"code":2048,"message":...}` 是标准形态；
                    // `error:{"0":"你今天已经签到了(...)"}` 是业务错误文案形态，没有 code。
                    code = errorEl["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
                    detail = errorEl["message"]?.jsonPrimitive?.content
                        ?: errorEl["0"]?.jsonPrimitive?.content
                        ?: errorEl["1"]?.jsonPrimitive?.content
                }
                is kotlinx.serialization.json.JsonArray -> {
                    // `error:["1:未登录","<br/><a ...>[登录]</a>"]`：HTTP 403 的未登录形态，
                    // 首元素是「码:文案」，后面是给浏览器点的链接，客户端只留前两段文字。
                    val first = errorEl.firstOrNull()?.jsonPrimitive?.content.orEmpty()
                    code = first.substringBefore(':', "").toIntOrNull()
                        ?: first.toIntOrNull()
                        ?: -1
                    detail = first.substringAfter(':', first).trim().ifEmpty { first }.stripNgaHtml()
                }
                else -> {
                    val text = (errorEl as? JsonPrimitive)?.content
                    code = text?.toIntOrNull() ?: -1
                    detail = if (code == 0) null else msg
                }
            }
            // 部分 `__output=8` 响应只在 `data.__MESSAGE` 里给业务码：
            // `{"0":59,"1":"此回复正等待审核","3":403}`（数字键对象或数组），
            // 而顶层 `error` 缺失 / 为 0。对齐 web-vite 的 `replyDiagnosis`：
            // `[0]` 既可能是 `59:文案`，也可能只是纯数字码，文案在 `[1]`。
            if (code == 0) {
                val lines = dataMessageLines(root["data"])
                val head = lines.firstOrNull()?.trim().orEmpty()
                if (head.isNotEmpty()) {
                    val parsed = parseMessageHead(head, lines.getOrNull(1))
                    // `0` / 空串仍是成功态；只有非 0 才升级成错误信封。
                    if (parsed.first != 0) {
                        code = parsed.first
                        detail = parsed.second
                    }
                }
            }
            return Envelope(code = code, message = detail ?: msg, element = root["data"])
        }

        /** `data.__MESSAGE` 可能为数字键对象或数组；按 `0/1/2…` 顺序取可读文案。 */
        private fun dataMessageLines(data: JsonElement?): List<String> {
            val message = (data as? JsonObject)?.get("__MESSAGE") ?: return emptyList()
            return when (message) {
                is kotlinx.serialization.json.JsonArray -> message.map { it.textOrNull().orEmpty() }
                is JsonObject -> message.entries
                    .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
                    .map { it.value.textOrNull().orEmpty() }
                else -> emptyList()
            }
        }

        private val MESSAGE_HEAD_REGEX = Regex("""^\s*(\d+)\s*:\s*([\s\S]*)$""")

        /**
         * 解析 `__MESSAGE[0]`：既支持 `59:此回复正等待审核`，也支持纯数字码 `59`
         * + `__MESSAGE[1]="此回复正等待审核"`（前者实测于 post.php prepare 错误）。
         */
        private fun parseMessageHead(head: String, next: String?): Pair<Int, String> {
            val m = MESSAGE_HEAD_REGEX.matchEntire(head)
            val nextText = next?.trim().orEmpty()
            if (m != null) {
                val code = m.groupValues[1].toIntOrNull() ?: -1
                val text = m.groupValues[2].trim().ifEmpty { nextText }
                    .ifEmpty { if (code > 0) "服务端错误码 $code" else head }
                return code to text
            }
            val numeric = head.toIntOrNull()
            if (numeric != null) {
                val text = nextText.ifEmpty { head }
                return numeric to text
            }
            return -1 to nextText.ifEmpty { head }
        }
    }
}

/** 业务侧断言：非 0 一律抛 [NgaApiException.ApiError]，避免各处重复判断。 */
fun Envelope.requireOk(raw: String = ""): Envelope {
    if (!isOk) throw NgaApiException.ApiError(httpCode = null, code = code, detail = message)
    return this
}

/** 错误文案里常夹 `<br/>` 与 `<a>` 链接，客户端只留文字。 */
internal fun String.stripNgaHtml(): String =
    replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/** `JsonNull` 也当「没有值」；直接 `.jsonPrimitive.content` 会拿到字符串 "null"。 */
internal fun JsonElement?.textOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
