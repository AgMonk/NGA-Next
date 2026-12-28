package com.nga.next.viewmodel

import com.nga.webapi.model.ItemBit
import com.nga.webapi.model.ItemType

/** 道具使用参数组装与商店动作判定（纯逻辑，对齐 web-vite `ItemStoreView` / `api/item.ts`）。 */
object ItemUseLogic {

    /** 商店条目动作：能囤积的直接购买；对人 / 对贴只能购买并使用。 */
    enum class StoreAction { BUY, BUY_AND_USE }

    /** 商店条目动作文案：对人 / 对贴「购买并使用」，其余「购买」。 */
    fun storeAction(type: Int): StoreAction =
        if (type == ItemType.TO_USER || type == ItemType.TO_REPLY) StoreAction.BUY_AND_USE else StoreAction.BUY

    /** 商店条目按钮 / 弹窗动作文案。 */
    fun storeActionLabel(type: Int): String =
        if (storeAction(type) == StoreAction.BUY_AND_USE) "购买并使用" else "购买"

    /** 当前只覆盖激活码 / 徽章 / 对人 / 对贴四类使用入口（与 web-vite `canUse` 一致）。 */
    fun canUse(type: Int): Boolean =
        type == ItemType.ACTIVATION_CODE ||
            type == ItemType.MEDAL ||
            type == ItemType.TO_USER ||
            type == ItemType.TO_REPLY

    /** 该大类使用是否需要填写目标 uid（激活码 / 对人）。 */
    fun needsTargetUid(type: Int): Boolean =
        type == ItemType.TO_USER || type == ItemType.ACTIVATION_CODE

    /** 该大类是否只能对自己使用（徽章）。 */
    fun useSelfOnly(type: Int): Boolean = type == ItemType.MEDAL

    /** 该大类是否需要主题 / 回复目标（对贴）。 */
    fun needsReplyTarget(type: Int): Boolean = type == ItemType.TO_REPLY

    /** 使用后是否消耗（`if_consume`）。 */
    fun willConsume(bit: Int): Boolean = bit and ItemBit.CONSUME != 0

    /** 对人 / 激活码 / 徽章：`arg` 直接是目标 uid。 */
    fun userArg(uid: Long): String = uid.toString()

    /** 对贴：`arg` 是 `<tid>\t<pid>\t<recommend>`（tab 分隔，recommend：1 支持 / 0 中立 / -1 反对）。 */
    fun replyArg(tid: Long, pid: Long, recommend: Int): String = "$tid\t$pid\t${recommend.coerceIn(-1, 1)}"

    /**
     * 按大类校验输入并拼出 `act=use` / `act=buy_and_use` 的 `arg`。
     *
     * 返回 [UseArgResult.arg]（成功）或 [UseArgResult.error]（本地校验失败，不发请求）。
     */
    fun resolveArg(
        type: Int,
        selfUid: Long?,
        uidInput: String = "",
        tidInput: String = "",
        pidInput: String = "",
        recommend: Int = 0,
    ): UseArgResult {
        if (!canUse(type)) return UseArgResult(error = "该道具暂无使用入口")
        if (needsTargetUid(type)) {
            val uid = uidInput.trim().toLongOrNull()
            if (uid == null || uid <= 0L) return UseArgResult(error = "请填写目标用户的数字 uid")
            return UseArgResult(arg = userArg(uid))
        }
        if (useSelfOnly(type)) {
            if (selfUid == null || selfUid <= 0L) return UseArgResult(error = "请先登录自己的账号")
            return UseArgResult(arg = userArg(selfUid))
        }
        // TO_REPLY
        val tid = tidInput.trim().toLongOrNull()
        if (tid == null || tid <= 0L) return UseArgResult(error = "请填写主题 ID（数字）")
        val pidText = pidInput.trim()
        val pid = if (pidText.isEmpty()) 0L else pidText.toLongOrNull()
        if (pid == null || pid < 0L) {
            return UseArgResult(error = "回复 ID 需为数字（留空表示只对主题使用）")
        }
        return UseArgResult(arg = replyArg(tid, pid, recommend))
    }
}

/** 参数组装结果：[arg] 与 [error] 二者恰有一个非空。 */
data class UseArgResult(
    val arg: String? = null,
    val error: String? = null,
)