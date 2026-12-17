package com.nga.next.mmkv

import com.tencent.mmkv.MMKV

/**
 * 提醒消息的本地已读记录（§9.21.1：服务端 `noti get_all` 拉取即已读，未读只能由客户端本地判定）。
 *
 * 口径对齐 web-vite `stores/notices.ts`：
 * - 按账号隔离（uid），记录「已读条目 key → 消息时间戳（权重）」；
 * - 未读 = 展示中的条目里 key 不在已读表中的那些；
 * - 上限 [NOTICE_MAX_READ_KEYS] 条，超出时按权重降序保留最新的记录（权重小 = 消息旧 = 先丢），
 *   否则裁剪后最新消息的标记被丢掉会「假未读」。
 *
 * 抽接口是为了 VM 状态机可测（JVM 单测无 Android/MMKV）。
 */
interface NoticeReadStore {

    /** 某账号的已读记录：key → 消息时间戳；无记录返回空表（全部未读）。 */
    fun load(uid: Long): Map<String, Long>

    /** 覆盖保存某账号的已读记录（内部按上限裁剪）。 */
    fun save(uid: Long, read: Map<String, Long>)

    /** 清空某账号的已读记录（本地清空提醒时一并清掉）。 */
    fun clear(uid: Long)
}

/** 已读记录上限（对齐 web-vite `MAX_READ_KEYS`）。 */
const val NOTICE_MAX_READ_KEYS: Int = 500

/** 裁剪已读记录：按消息时间倒序保留最新 [max] 条（权重小 = 消息旧 = 先丢）。 */
fun trimNoticeReadMap(read: Map<String, Long>, max: Int = NOTICE_MAX_READ_KEYS): Map<String, Long> {
    if (read.size <= max) return read
    return read.entries.sortedByDescending { it.value }.take(max).associate { it.key to it.value }
}

/** MMKV 实现；独立成 store 不塞 [SettingsStore]，避免与其它会话在该共享文件上撞车。 */
object MmkvNoticeReadStore : NoticeReadStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    override fun load(uid: Long): Map<String, Long> {
        if (uid <= 0) return emptyMap()
        val raw = kv.decodeString(key(uid)) ?: return emptyMap()
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        raw.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) {
                val time = line.substring(0, tab).toLongOrNull() ?: return@forEach
                val notice = line.substring(tab + 1)
                if (notice.isNotEmpty()) out[notice] = time
            }
        }
        return out
    }

    override fun save(uid: Long, read: Map<String, Long>) {
        if (uid <= 0) return
        val kept = trimNoticeReadMap(read)
        if (kept.isEmpty()) {
            kv.removeValueForKey(key(uid))
            return
        }
        // 条目 key 形如 `type-time-tid-pid`，不含制表符/换行，可直接用「time\tkey」逐行存。
        kv.encode(key(uid), kept.entries.joinToString("\n") { "${it.value}\t${it.key}" })
    }

    override fun clear(uid: Long) {
        if (uid <= 0) return
        kv.removeValueForKey(key(uid))
    }

    private fun key(uid: Long) = "notice_read_$uid"
}