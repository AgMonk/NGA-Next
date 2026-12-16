package com.nga.next.data

import com.nga.webapi.api.TopicReadApi

/**
 * 版头主题（6.18）：列表接口的 `__F.topped_topic` 只给一个 tid，
 * 标题和正文要再取一次 `read.php?tid=<tid>` 的主楼（web-vite `TopicListView.vue` 同款口径）。
 */
data class ForumHeaderInfo(
    val tid: Long,
    val subject: String,
    /** 主楼 BBCode 原文（渲染交给 `ui/forum/ForumHeaderCard.kt`）。 */
    val content: String,
)

/** 版头取数（只读）。抽接口便于 VM 状态机在 JVM 单测里跑。 */
interface ForumHeaderRepository {
    /**
     * 取版头主题的主楼。失败向上抛（由 VM 决定「静默隐藏」还是「保留旧缓存」）。
     *
     * 版头是附加信息：**调用方不能因为版头失败就让整页列表报错**。
     */
    suspend fun load(tid: Long): ForumHeaderInfo?
}

/**
 * 生产实现：一次 `read.php?tid=&page=1`，取 `lou == 0`（没有就取第一条）。
 *
 * 版头主题通常只有主楼，不跟随分页。
 */
class DefaultForumHeaderRepository(
    private val api: TopicReadApi,
) : ForumHeaderRepository {

    override suspend fun load(tid: Long): ForumHeaderInfo? {
        if (tid <= 0) return null
        val page = api.readTopic(tid = tid, page = "1")
        val main = page.posts.firstOrNull { it.lou == 0 } ?: page.posts.firstOrNull() ?: return null
        val subject = page.header?.subject?.takeIf { it.isNotBlank() } ?: "主题 $tid"
        return ForumHeaderInfo(tid = tid, subject = subject, content = main.content)
    }
}

/**
 * 版头内容内存缓存（tid → 标题正文 + 写入时刻）。
 *
 * 版头是**版面级配置**：翻页、切排序都不会变，而 `read.php?tid=` 是一次完整楼层请求。
 * 所以翻页只复用缓存，用户点刷新（`force = true`）才重取。
 *
 * 只存内存（进程结束即丢），TTL [ttlMillis] 默认 6 小时（对齐 `开发计划.md` §5 的版头缓存口径）。
 * 抽成普通类而非 Compose 状态，便于 JVM 单测直接验证过期/覆盖语义。
 */
class ForumHeaderCache(
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
) {
    private data class Entry(val info: ForumHeaderInfo, val at: Long)

    private val entries = HashMap<Long, Entry>()

    /** 命中且未过期返回内容；过期条目会被顺手清掉。 */
    fun get(tid: Long, now: Long): ForumHeaderInfo? {
        val e = entries[tid] ?: return null
        if (now - e.at >= ttlMillis) {
            entries.remove(tid)
            return null
        }
        return e.info
    }

    fun put(info: ForumHeaderInfo, now: Long) {
        entries[info.tid] = Entry(info, now)
    }

    /** 切版面时清掉（避免上一版的版头短暂留在新版面列表上）。 */
    fun clear() = entries.clear()

    fun size(): Int = entries.size

    companion object {
        const val DEFAULT_TTL_MILLIS: Long = 6L * 60 * 60 * 1000
    }
}