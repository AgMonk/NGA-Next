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

            val code: Int
            val detail: String?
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
            return Envelope(code = code, message = detail ?: msg, element = root["data"])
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
