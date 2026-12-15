package com.nga.next.ui.user

/**
 * 账号状态位（`__U[uid].bit` / `bit_data`），移植自 web-vite `utils/accountStatus.ts`。
 *
 * 楼层上只需标三种：已注销 / 锁定(注|广|安) / NUKED。判定顺序与 web-vite、用户中心
 * **完全一致**，否则「楼层徽章」和「用户中心状态」会互相打脸：
 * 1. 位 24（已注销）优先——注销账号可能残留其它位；
 * 2. 再看 `0xE00000`（位 21/22/23）这个锁定字段的**精确组合**：
 *    仅 22 → NUKED；(22|23) → 锁定(注)；(21|23) → 锁定(广)；仅 23 → 锁定(安)；
 *    (21|22) → 锁定(安)；其它零散组合不标记。
 *
 * 参考实现用的是「按枚举顺序取第一个命中位」，而 NUKED 排在「锁定(注)」之前，
 * 会把锁定(注)误判成 NUKED，这里按精确组合匹配（`implementation-differences.md` 已登记）。
 */
data class NgaAccountStatus(
    /** 展示文案，与官方一致。 */
    val label: String,
    /** 悬停/长按说明。 */
    val title: String,
    /** NUKED 单独一档，UI 可以用更强的颜色。 */
    val nuked: Boolean = false,
)

private const val DISCARD = 1L shl 24
private const val LOCK_FIELD = (1L shl 21) or (1L shl 22) or (1L shl 23)
private const val NUKE = 1L shl 22
private const val LOCKED = 1L shl 23
private const val LOCK_BIT = 1L shl 21

private val DISCARD_STATUS = NgaAccountStatus("已注销", "此账号已注销")

private val LOCK_STATUS: Map<Long, NgaAccountStatus> = mapOf(
    NUKE to NgaAccountStatus("NUKED", "因违反版规而被禁用（必须使用激活码解除）", nuked = true),
    (NUKE or LOCKED) to NgaAccountStatus("锁定(注)", "因违规注册或发布违规广告等情况而被禁用（不能解锁）"),
    (LOCK_BIT or LOCKED) to NgaAccountStatus("锁定(广)", "因账号被盗或发布违规广告等情况被禁用（只能人工解锁）"),
    LOCKED to NgaAccountStatus("锁定(安)", "因账号安全问题被禁用（邮箱重置密码解锁）"),
    (LOCK_BIT or NUKE) to NgaAccountStatus("锁定(安)", "因账号安全问题被禁用（修改密码解锁）"),
)

/** 正常账号（位 20 已激活、位 29 关联、`-1` 未激活）一律返回 null。 */
fun accountStatusOf(bitData: Long): NgaAccountStatus? {
    if (bitData <= 0L) return null
    if (bitData and DISCARD != 0L) return DISCARD_STATUS
    return LOCK_STATUS[bitData and LOCK_FIELD]
}
