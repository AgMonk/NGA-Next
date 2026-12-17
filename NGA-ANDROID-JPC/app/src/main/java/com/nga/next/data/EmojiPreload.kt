package com.nga.next.data

import com.nga.next.ui.bbcode.Smiles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * A08 WiFi（不计费网络）下预加载官方表情图的纯逻辑。
 *
 * 不触 Android / MMKV / WorkManager，便于 JVM 单测覆盖；实际下载由 Worker 注入
 * [preloadEmojiImages] 的 `fetch` 动作（Coil 单例或 OkHttp 兜底），本文件只做清单过滤、
 * 门控判定与并发调度（单张失败不中断其余）。
 */

/** 默认并发：4 路拉取，避免一次性 260+ 张图打满连接池。 */
const val EMOJI_PRELOAD_DEFAULT_CONCURRENCY = 4

/**
 * 取表情表全部图片地址：去重保序，只保留 http/https；空表返回空。
 *
 * 来源 [Smiles.entries]（官方 265 条表情码 → 图片 URL）；空白 / 非网络协议地址一律丢弃。
 */
fun emojiPreloadUrls(): List<String> {
    val out = LinkedHashSet<String>()
    for (url in Smiles.entries.values) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) continue
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            out.add(trimmed)
        }
    }
    return out.toList()
}

/**
 * 仅当开关开且处于 WiFi / 不计费网络才预加载。纯判定，供 Worker 注释与单测覆盖。
 *
 * @param enabled 对应 `SettingsStore.emojiPreloadWifi`（默认关）。
 * @param networkUnmetered 当前活动网络是否不计费（WorkManager `UNMETERED` 约束 + Worker 内二次复核）。
 */
fun shouldPreloadEmoji(enabled: Boolean, networkUnmetered: Boolean): Boolean =
    enabled && networkUnmetered

/**
 * 按 URL 逐个下载（有界并发）；单张失败不中断其余。
 *
 * @param urls 待预载地址（调用方已去重、过滤协议）。
 * @param existing 命中已存在（如磁盘缓存已有）的判定；命中直接跳过，不调 [fetch]。
 * @param fetch 下载一张图片，返回是否成功；抛异常按失败处理，不向外抛。
 * @param onDone 每处理完一张（成功 / 跳过 / 失败均回调），便于测试与统计。
 * @param concurrency 最大并发数，至少为 1。
 * @return 处理成功的张数（命中已存在 + [fetch] 返回成功）。
 */
suspend fun preloadEmojiImages(
    urls: List<String>,
    existing: (String) -> Boolean,
    fetch: suspend (String) -> Boolean,
    onDone: (String) -> Unit = {},
    concurrency: Int = EMOJI_PRELOAD_DEFAULT_CONCURRENCY,
): Int {
    if (urls.isEmpty()) return 0
    val semaphore = Semaphore(concurrency.coerceAtLeast(1))
    val results = coroutineScope {
        urls.map { url ->
            async {
                semaphore.withPermit {
                    val ok = runCatching {
                        if (existing(url)) true else fetch(url)
                    }.getOrDefault(false)
                    onDone(url)
                    ok
                }
            }
        }.awaitAll()
    }
    return results.count { it }
}
