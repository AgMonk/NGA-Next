package com.nga.next.ui.user

/**
 * 8.7 BUFF 明细卡（用户页「道具效果」区块）：`BuffMap` → 可展示条目的纯函数映射。
 *
 * 语义来源（web-vite `buffAvatar.ts` + `UserApi.md` #3 实测）：
 * - `bid=131` 换脸头像：`v0` 是 `FACE_AVATARS` 表键（文件名即效果）；
 * - `bid=111` 隐藏头像：无效果值，把头像藏起来本身就是效果；
 * - `bid=120` 头像特效：效果形态未还原（web-vite 也未还原动效），降级展示参数；
 * - 其它 bid：道具名需 `item info`（13.x 未接），统一降级「未知效果」**不崩**（main 要求）。
 *
 * 输入是 `BuffAvatar.normalize` 的产物（两形态已归一、过期已丢弃），
 * 所以这里不再处理 form A/B 差异——两形态覆盖由 BuffAvatarTest + 本文件 normalize 链路测试保证。
 */

data class BuffDetail(
    val bid: Int,
    /** 展示名：已知 bid 给语义名，未知给「道具 #bid」。 */
    val title: String,
    /** 效果值（131=换脸文件名；未知 bid=「未知效果」）。 */
    val effect: String,
    /** 到期时间文本；null = 永久/服务端未给。 */
    val endText: String?,
)

fun buffDetails(buffs: BuffAvatar.BuffMap): List<BuffDetail> =
    buffs.values
        .flatten() // Map<Int, List<Buff>> → 全部生效记录
        .sortedBy { it.bid }
        .map { b ->
            BuffDetail(
                bid = b.bid,
                title = when (b.bid) {
                    BuffAvatar.BID_FACE -> "换脸头像"
                    BuffAvatar.BID_HIDE_PORTRAIT -> "隐藏头像"
                    BID_PORTRAIT_FX -> "头像特效"
                    else -> "道具 #${b.bid}"
                },
                effect = when (b.bid) {
                    BuffAvatar.BID_FACE ->
                        BuffAvatar.faceNameOf(b.v0) ?: "样式 #${b.v0}"
                    BuffAvatar.BID_HIDE_PORTRAIT -> "头像不可见"
                    BID_PORTRAIT_FX -> "特效参数 ${b.v0}（动效未还原）"
                    else -> "未知效果"
                },
                endText = b.end?.let { epoch: Long -> formatBuffTime(epoch) },
            )
        }

/** 头像特效 bid（web-vite `buffAvatar.ts` 120；动效未还原，明细只给参数）。 */
const val BID_PORTRAIT_FX = 120

private fun formatBuffTime(epochSec: Long): String =
    java.time.Instant.ofEpochSecond(epochSec)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
