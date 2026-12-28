package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 游戏资料（`authYs4funGameInfo`，`UserApi.md` §13 / `ResourceApi.md` §9）。
 *
 * ⚠️ 成功响应结构未实测：官方 JS `bbscodeSpec.js:239-287` 只从 `d.data[0]` 读取下列字段，
 * 字段全集待确认。容错口径：已知字段具名承载，`data[0]` 原始 JSON 留在 [raw]，
 * 缺字段 / 多键 / 非预期形态都不抛解析错。
 *
 * @param currentHeroInfoList 当前角色列表（原始 JSON；数组或数字键对象都吃，JS 端会按
 *   `level` / `hero_id` 排序，排序口径由客户端侧决定）
 * @param userAvatar 玩家头像（JS `prof.user_avatar`）
 * @param nickName 玩家昵称（JS `prof.nick_name`）
 * @param currentLevel 当前等级（JS `prof.current_level`）
 * @param skzyUid 游戏内账号（JS `prof.skzy_uid`）
 * @param gameDayCount 游戏天数（JS `prof.game_day_count`）
 * @param currentAchievement 当前成就（JS `prof.current_achievement`）
 * @param raw `data[0]` 原始对象，未知字段兜底；解析失败时为 null
 */
@Serializable
data class GameInfo(
    @SerialName("current_hero_info_list") val currentHeroInfoList: JsonElement? = null,
    @SerialName("user_avatar") val userAvatar: String = "",
    @SerialName("nick_name") val nickName: String = "",
    @SerialName("current_level") val currentLevel: Long = 0,
    @SerialName("skzy_uid") val skzyUid: String = "",
    @SerialName("game_day_count") val gameDayCount: Long = 0,
    @SerialName("current_achievement") val currentAchievement: Long = 0,
    val raw: JsonElement? = null,
) {

    /** 角色列表归一为条目列表（对象 / 数组两形态；坏条目忽略）。 */
    fun heroes(): List<GameHero> = when (val list = currentHeroInfoList) {
        null, is JsonNull -> emptyList()
        is JsonArray -> list.mapNotNull { GameHero.parse(it) }
        is JsonObject -> list.values.mapNotNull { GameHero.parse(it) }
        else -> emptyList()
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /** 从 `data[0]` JSON 元素容错解析；元素为 null / 坏对象时返回 null。 */
        fun parse(element: JsonElement?): GameInfo? {
            if (element == null || element is JsonNull) return null
            return runCatching {
                json.decodeFromJsonElement(serializer(), element).copy(raw = element)
            }.getOrNull()
        }
    }
}

/**
 * 单个角色（`current_hero_info_list` 条目，`bbscodeSpec.js:249-256` 使用
 * `level` / `hero_id` / `hero_avatar`）。
 *
 * 字段全集待确认；缺字段给默认值，不抛解析错。
 */
@Serializable
data class GameHero(
    @SerialName("hero_id") val heroId: Long = 0,
    @SerialName("hero_avatar") val heroAvatar: String = "",
    val level: Long = 0,
) {
    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /** 容错解析单个条目；null / 坏对象 / 全默认空条目返回 null。 */
        fun parse(element: JsonElement?): GameHero? {
            if (element == null || element is JsonNull) return null
            return runCatching { json.decodeFromJsonElement(serializer(), element) }
                .getOrNull()
                ?.takeIf { it.heroId != 0L || it.heroAvatar.isNotBlank() || it.level != 0L }
        }
    }
}
