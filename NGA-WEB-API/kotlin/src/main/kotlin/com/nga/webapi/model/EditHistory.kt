package com.nga.webapi.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 一条编辑历史（`nuke.php?__lib=edit_history&__act=edit_history` 的 `data["0"]` 子项）。
 *
 * `[实测]` 形态（`TopicReadApi.md` §12）：**数字键对象**
 * `{"0":<backupId>,"1":<unix_seconds>,"2":"./read.php?tid=…&view_edit_bakup=<backupId>"}`。
 * 方括号数组形态与「带名字字段」的形态历史上都出现过，所以解析按「能取到 backupId」为准，
 * 键名与下标两种写法都试（与 `TopicUserTables` 的宽松口径一致）。
 *
 * 备份**只在距发布/上次编辑超过约 5 分钟后才产生**（§12 实测），所以「查得到空列表」
 * 与「没有编辑过」不是同一件事，UI 文案要区分「无备份」而不是「未编辑」。
 */
data class EditHistoryItem(
    val backupId: Long,
    /** 该版本的保存时间（unix 秒）。 */
    val time: Long,
    /** 服务端给的版本链接（`./read.php?…view_edit_bakup=…`），仅作展示/兜底。 */
    val url: String = "",
) {
    companion object {
        /** 解析单个版本条目；取不到 `backupId` 时返回 null（空对象 `{}` 就是这种）。 */
        fun parse(el: JsonElement?): EditHistoryItem? {
            if (el == null || el is JsonNull) return null
            return when (el) {
                is JsonObject -> {
                    val backupId = num(el["0"]) ?: num(el["backup_id"]) ?: num(el["id"]) ?: return null
                    EditHistoryItem(
                        backupId = backupId,
                        time = num(el["1"]) ?: num(el["time"]) ?: 0L,
                        url = text(el["2"]) ?: text(el["url"]).orEmpty(),
                    )
                }
                is JsonArray -> {
                    val backupId = num(el.getOrNull(0)) ?: return null
                    EditHistoryItem(
                        backupId = backupId,
                        time = num(el.getOrNull(1)) ?: 0L,
                        url = text(el.getOrNull(2)).orEmpty(),
                    )
                }
                else -> null
            }
        }

        /** 整个 `data["0"]` 容器（数字键对象）→ 按时间**倒序**的版本列表。 */
        fun list(holder: JsonObject?): List<EditHistoryItem> =
            holder?.values.orEmpty().mapNotNull { parse(it) }.sortedByDescending { it.time }

        private fun num(el: JsonElement?): Long? =
            (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.toLongOrNull()

        private fun text(el: JsonElement?): String? =
            (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    }
}
