package com.nga.next.mmkv

import com.tencent.mmkv.MMKV

/**
 * 提醒消息的唯一水位（9.1「未读水位」/ 9.2「只清本地」，`00-conventions.md` §9.24）。
 *
 * 服务端 `noti get_all` 恒返回全量且拉取即把 `unread` 归零——「清空」只能由客户端承担：
 * 水位 = 清空瞬间已有条目的**最大时间戳（field 9，unix 秒）**，之后展示层与后台通知都过滤
 * `time <= 水位` 的条目。服务端时间戳单调递增，旧消息被永久滤除。
 *
 * 水位按账号隔离（key 含 uid，§9.24.3 web-vite 口径 `notices-cleared:<uid>` 的对应物）。
 * 抽接口是为了 VM 状态机可测（JVM 单测无 Android/MMKV）。
 *
 * **唯一水位，只在用户执行「清空」时推进**；任何查询/轮询/通知操作都不得推进它。
 */
interface NoticeWatermarkStore {

    /** 取某账号的清空水位；无记录返回 0（= 不过滤，全部展示）。 */
    fun get(uid: Long): Long

    /**
     * 推进水位：取 `max(当前, maxTime)`。
     * **空列表时调用方不要调用**（§9.24.1：无消息可清时水位保持原值，归零会让旧消息重新冒出）。
     */
    fun advance(uid: Long, maxTime: Long)
}

/** MMKV 实现；独立成 store 不塞 [SettingsStore]，避免与其它会话在该共享文件上撞车。 */
object MmkvNoticeWatermark : NoticeWatermarkStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    override fun get(uid: Long): Long =
        if (uid <= 0) 0L else kv.decodeLong(key(uid), 0L)

    override fun advance(uid: Long, maxTime: Long) {
        if (uid <= 0 || maxTime <= 0) return
        val k = key(uid)
        val cur = kv.decodeLong(k, 0L)
        if (maxTime > cur) kv.encode(k, maxTime)
    }

    /**
     * 使用新 key，避开旧版 `notice_watermark_<uid>`：旧版被后台通知 Worker 误写过，
     * 继续沿用会把接口已返回的提醒永久过滤掉。
     */
    private fun key(uid: Long) = "notice_cleared_watermark_$uid"
}

