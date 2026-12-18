package com.nga.next.mmkv

import com.nga.next.data.mergeNoticeBox
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import com.tencent.mmkv.MMKV
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 提醒消息本地合并缓存：前台提醒页查询与后台轮询查询共用。
 *
 * 每次拿到接口结果都先与当前已有数据按 [com.nga.next.data.noticeKey] 合并再落盘，
 * 服务端某次返回缺失的旧条目不会被直接丢掉；展示、未读判定与后台通知都读合并后的数据。
 *
 * 抽接口是为了 VM 状态机可测（JVM 单测无 Android/MMKV）。
 */
interface NoticeCacheStore {

    /** 读取某账号已合并的本地缓存；无缓存返回空信箱。 */
    fun load(uid: Long): NoticeBox

    /**
     * 将本次接口结果与当前已有缓存合并并保存，返回合并后的数据。
     * 读改写在同一把锁内完成，避免前台与后台轮询并发写入互相覆盖。
     */
    fun merge(uid: Long, fetched: NoticeBox): NoticeBox

    /** 清空某账号的缓存（用户清空提醒时调用）。 */
    fun clear(uid: Long)
}

/** MMKV 实现：按账号隔离，JSON 持久化。 */
object MmkvNoticeCache : NoticeCacheStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    override fun load(uid: Long): NoticeBox {
        if (uid <= 0) return NoticeBox()
        synchronized(lock) { return loadLocked(uid) }
    }

    override fun merge(uid: Long, fetched: NoticeBox): NoticeBox {
        if (uid <= 0) return fetched
        synchronized(lock) {
            val merged = mergeNoticeBox(loadLocked(uid), fetched)
            saveLocked(uid, merged)
            return merged
        }
    }

    override fun clear(uid: Long) {
        if (uid <= 0) return
        synchronized(lock) {
            kv.removeValueForKey(key(uid))
        }
    }

    private fun loadLocked(uid: Long): NoticeBox {
        val raw = kv.decodeString(key(uid)) ?: return NoticeBox()
        return runCatching {
            val dto = json.decodeFromString(NoticeBoxDto.serializer(), raw)
            dto.toModel()
        }.getOrDefault(NoticeBox())
    }

    private fun saveLocked(uid: Long, box: NoticeBox) {
        if (box.isEmpty) {
            kv.removeValueForKey(key(uid))
            return
        }
        val raw = json.encodeToString(NoticeBoxDto.serializer(), box.toDto())
        kv.encode(key(uid), raw)
    }

    private fun key(uid: Long) = "notice_cache_$uid"
}

@Serializable
internal data class NoticeItemDto(
    val type: Int,
    val fid: Long,
    val uid: Long,
    val actorName: String,
    val actorRef: String,
    val subject: String,
    val tid: Long,
    val pid: Long,
    val relatedPid: Long,
    val time: Long,
    val floor: Long,
    val reason: String,
    val category: String,
    val bit: Int,
) {
    fun toModel(): NoticeItem = NoticeItem(
        type = type,
        fid = fid,
        uid = uid,
        actorName = actorName,
        actorRef = actorRef,
        subject = subject,
        tid = tid,
        pid = pid,
        relatedPid = relatedPid,
        time = time,
        floor = floor,
        reason = reason,
        category = category,
        bit = bit,
    )
}

@Serializable
internal data class NoticeBoxDto(
    val reply: List<NoticeItemDto> = emptyList(),
    val message: List<NoticeItemDto> = emptyList(),
    val system: List<NoticeItemDto> = emptyList(),
    val unread: Int = 0,
    val lasttime: Long = 0L,
) {
    fun toModel(): NoticeBox = NoticeBox(
        reply = reply.map { it.toModel() },
        message = message.map { it.toModel() },
        system = system.map { it.toModel() },
        unread = unread,
        lasttime = lasttime,
    )
}

internal fun NoticeItem.toDto(): NoticeItemDto = NoticeItemDto(
    type = type,
    fid = fid,
    uid = uid,
    actorName = actorName,
    actorRef = actorRef,
    subject = subject,
    tid = tid,
    pid = pid,
    relatedPid = relatedPid,
    time = time,
    floor = floor,
    reason = reason,
    category = category,
    bit = bit,
)

internal fun NoticeBox.toDto(): NoticeBoxDto = NoticeBoxDto(
    reply = reply.map { it.toDto() },
    message = message.map { it.toDto() },
    system = system.map { it.toDto() },
    unread = unread,
    lasttime = lasttime,
)