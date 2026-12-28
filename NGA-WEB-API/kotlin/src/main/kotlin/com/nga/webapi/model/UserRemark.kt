package com.nga.webapi.model

import com.nga.webapi.core.Envelope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 用户备注（`user_remark`，`UserApi.md` §10–12）。
 *
 * ⚠️ 权限与响应口径（实测 2026-12-08 / 2026-12-15）：
 * - 版主/超管专属；普通账号与版主（Old God 组）账号调用均返回
 *   `{"error":{"0":"权限不够"}}`，**成功响应结构未确认**——官方 JS 不解析返回字段，
 *   下面字段名按多键容错读取，合流后真机闭环再收紧。
 *
 * @param rid 备注 ID（删除凭据）；解析不到时为 0：本条不可删（UI 隐藏/禁用删除入口）
 * @param uid 被备注用户；条目内缺该字段时回退调用方传入的 fallbackUid
 * @param remark 备注文本
 * @param pub 是否公开备注
 * @param rawTime 备注时间（unix 秒）；字段名未确认，缺省 0
 */
data class UserRemark(
    val rid: Long,
    val uid: Long,
    val remark: String,
    val pub: Boolean = false,
    val rawTime: Long = 0,
)

/**
 * `user_remark` 响应解析（容错口径见 [UserRemark] Kdoc）。
 *
 * 兼容 data 形态：
 * - 数组 `[{…}, …]`；
 * - 数字键对象 `{"0":{…},"1":{…}}`（键名不限制为数字）；
 * - 单对象 `{…}`；
 * - 数组包一层键对象 `[{"0":{…}}]`（与最近主题端点同构）；
 * - data 为字符串：可能是 HTML/纯文本，整体当一条备注，rid=0 不可删；空串/空白返回空列表。
 *
 * 缺 rid 的对象条目保留、rid=0（不猜序号，避免把错误 ID 发给删除接口）；
 * 备注文本为空的条目直接丢弃。
 */
object UserRemarkParser {

    /** 解析整包响应文本；信封解析失败时返回空列表（调用方已先行 `requireOk` 的话不会走到这里）。 */
    fun parse(raw: String, fallbackUid: Long): List<UserRemark> {
        val element = runCatching { Envelope.parse(raw) }.getOrNull()?.element
        return parseElement(element, fallbackUid)
    }

    /** 解析已取出的 `data` 元素（[UserApi] 完成信封校验后调用，避免二次解析）。 */
    internal fun parseElement(element: JsonElement?, fallbackUid: Long): List<UserRemark> = when (element) {
        null, is JsonNull -> emptyList()
        is JsonPrimitive -> {
            val text = element.content.stripRemarkHtml()
            if (text.isBlank()) emptyList()
            else listOf(UserRemark(rid = 0, uid = fallbackUid, remark = text))
        }
        is JsonArray -> element.flatMap { parseContainer(it, fallbackUid) }
        is JsonObject -> parseContainer(element, fallbackUid)
    }

    /** 单个容器项：本身是备注对象（含 remark/text/content 键）→ 一条；否则当作容器递归展开。 */
    private fun parseContainer(element: JsonElement?, fallbackUid: Long): List<UserRemark> = when (element) {
        null, is JsonNull -> emptyList()
        is JsonArray -> element.flatMap { parseContainer(it, fallbackUid) }
        is JsonObject -> if (element.hasRemarkField()) {
            listOfNotNull(element.toRemark(fallbackUid))
        } else {
            element.values.flatMap { parseContainer(it, fallbackUid) }
        }
        is JsonPrimitive -> {
            val text = element.content.stripRemarkHtml()
            if (text.isBlank()) emptyList()
            else listOf(UserRemark(rid = 0, uid = fallbackUid, remark = text))
        }
    }

    private fun JsonObject.hasRemarkField(): Boolean =
        firstText("remark", "text", "content") != null

    private fun JsonObject.toRemark(fallbackUid: Long): UserRemark? {
        val remark = firstText("remark", "text", "content").orEmpty().trim()
        if (remark.isBlank()) return null
        return UserRemark(
            rid = firstLong("rid", "id") ?: 0,
            uid = firstLong("uid", "authorid") ?: fallbackUid,
            remark = remark,
            pub = firstText("pub")
                ?.let { it == "1" || it.equals("true", true) || it.equals("yes", true) }
                ?: false,
            rawTime = firstLong("time", "postdate", "date", "rawTime") ?: 0,
        )
    }

    private fun JsonObject.firstText(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k ->
            (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        }

    private fun JsonObject.firstLong(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { k ->
            (this[k] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
        }

    private fun String.stripRemarkHtml(): String =
        replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
