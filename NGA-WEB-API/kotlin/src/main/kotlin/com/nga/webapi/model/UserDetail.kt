package com.nga.webapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 声望明细（`reputation` 数字键对象的一项：`{0:名称, 1:数值, 2?:描述}`）。 */
data class UserReputation(
    val name: String,
    val value: Long,
    val description: String?,
)

/**
 * 用户中心概要（`UserApi.md` #3 实测：`ucp get` 的 `data["0"]`，约 39 字段取核心）。
 *
 * 字段语义实测要点：
 * - `money` 单位是**铜币**（金币=floor/10000、银币=floor/100%100、铜币=%100），
 *   **不是 N 币**（N 币是道具商店计价，两不相干）；
 * - `rvrc` = 威望×10（展示时 /10 保留一位小数，与楼层卡口径一致）；
 * - `medal` 是**逗号分隔的徽章 sub_type id**（`"423,260"`），名称/图标需另查 `item info`；
 * - `newpm` 是 0/1「是否有新私信」标志位，**不是未读数**（00-conventions §9.19）；
 * - `ipLoc` 省级属地；缺失=无数据；
 * - `avatar` `|` 分隔多图，`.a/` 变体文件名在同目录；
 * - `reputation` 是数字键对象（web-vite 同形态），每项 `{0:名,1:值,2?:描述}`。
 */
@Serializable
data class UserDetail(
    val uid: Long = 0,
    val username: String = "",
    /** 账号状态位（注销/锁定/NUKED 判定，App 侧 NgaAccountStatus 复用）。 */
    val bit: Long = 0,
    val verified: Int = 0,
    val memberid: Long = 0,
    /** 用户组名（如「助手」「学徒」「平民」），`ucp get` 的 `group`。 */
    val group: String = "",
    val regdate: Long = 0,
    val posts: Long = 0,
    val money: Long = 0,
    /** 威望×10。 */
    val rvrc: Int = 0,
    val medal: String = "",
    val avatar: String = "",
    /** BBCode 签名（空串=未设置）。 */
    val sign: String = "",
    @SerialName("ipLoc") val ipLoc: String = "",
    @SerialName("usernameChanged") val usernameChanged: Int = 0,
    val newpm: Int = 0,
    /** **当前登录者是否已关注该用户**：1=已关注、0=未关注；**查看自己时字段缺失**（§9.41 ⑤）。 */
    val follow: Int = 0,
    val reputation: JsonElement? = null,
    val buffs: JsonElement? = null,
    @SerialName("more_info") val moreInfo: JsonElement? = null,
    @SerialName("follow_num") val followNum: Int = 0,
    @SerialName("follow_by_num") val followByNum: Int = 0,
    /** 个人版面：`{0:fid, 1:名}`（fid 可能为负，如个人版面 -993945）。 */
    @SerialName("userForum") val userForum: JsonElement? = null,
) {
    val medalIds: List<Long>
        get() = medal.split(',').mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 }

    val reputations: List<UserReputation>
        get() = (reputation as? JsonObject)?.values.orEmpty().mapNotNull { el ->
            (el as? JsonObject)?.let { o ->
                val name = o["0"]?.jsonPrimitive?.content ?: return@mapNotNull null
                UserReputation(
                    name = name,
                    value = o["1"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                    description = o["2"]?.jsonPrimitive?.content,
                )
            }
        }

    /** money 换算：金币 / 银币 / 铜币（官方 calc_money 口径）。 */
    val moneyGold: Long get() = money / 10000
    val moneySilver: Long get() = money / 100 % 100
    val moneyCopper: Long get() = money % 100

    /** 总赞数（more_info type=8）。 */
    val totalAgree: Long?
        get() = moreInfoByType(8)

    /** 本年度获赠礼物数（more_info type=9）。 */
    val totalGifts: Long?
        get() = moreInfoByType(9)

    private fun moreInfoByType(type: Int): Long? = (moreInfo as? JsonObject)?.values
        ?.mapNotNull { it as? JsonObject }
        ?.firstOrNull { it["type"]?.jsonPrimitive?.content?.toIntOrNull() == type }
        ?.get("data")?.jsonPrimitive?.content?.toLongOrNull()

    /** 个人版面 fid（未创建/字段缺失为 null）。 */
    val personalForumFid: Long?
        get() = (userForum as? JsonObject)?.get("0")?.jsonPrimitive?.content?.toLongOrNull()

    /** 个人版面名。 */
    val personalForumName: String?
        get() = (userForum as? JsonObject)?.get("1")?.jsonPrimitive?.content?.ifEmpty { null }

    /** 当前登录者是否已关注该用户（`follow==1`；查看自己时字段缺失 → false，由 UI 按 uid 比对隐藏按钮）。 */
    val isFollowed: Boolean
        get() = follow == 1
}

/** 曾用名（`ucp oldname` 实测：`time` 是该名字的截止时间，unix 秒）。 */
@Serializable
data class OldName(
    val time: Long = 0,
    val username: String = "",
)
