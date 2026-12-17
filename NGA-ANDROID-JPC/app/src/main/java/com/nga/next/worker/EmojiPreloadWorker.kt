package com.nga.next.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import com.nga.next.data.emojiPreloadUrls
import com.nga.next.data.preloadEmojiImages
import com.nga.next.mmkv.SettingsStore
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A08 WiFi（不计费网络）下预加载官方表情图 Worker。
 *
 * 跑法：应用启动时由 `NgaApp.onCreate` 调 [enqueueOnStart] 排队一次；WorkManager 约束
 * `NetworkType.UNMETERED` 保证只在 WiFi / 不计费网络执行。开关 [SettingsStore.emojiPreloadWifi]
 * 默认关，关闭时 Worker 内部直接收尾（与 [NoticeNotifyWorker] 同口径：companion 排队方法不读开关）。
 *
 * 预加载走界面同一个 [SingletonImageLoader]（UA / 大写 SNI 已在 `NgaApp` 装配），`Size.ORIGINAL`
 * 解码一次并写入 Coil 磁盘缓存；单张失败吞掉，不返回 `Result.retry()`——离线 / 图床故障反复重放
 * 只会空耗流量，整段 `runCatching` 兜底，异常以成功收尾。
 *
 * 节流：成功跑完写一份独立 MMKV 标记（key 不碰 [SettingsStore]），7 天内冷启动不再全量请求；
 * 表情表新增条目由下一次周期 / 手动开启时补齐。
 */
class EmojiPreloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 开关门控放在 Worker 内部：排队方法本身不读开关。
        if (!SettingsStore.emojiPreloadWifi) return Result.success()

        val urls = emojiPreloadUrls()
        if (urls.isEmpty()) return Result.success()

        // 执行时复核网络是否不计费；WorkManager 的 UNMETERED 约束已是排队条件，这里是二次保险。
        // 探测失败（无网络 / 取不到 capabilities）时兜底放行，实际拦截仍由约束承担。
        if (!isUnmeteredNetwork(applicationContext)) return Result.success()

        // 7 天内已成功跑完一次则跳过，避免每次冷启动全量回源。
        if (isRecentlyCompleted()) return Result.success()

        return runCatching {
            withContext(Dispatchers.IO) {
                val loader = SingletonImageLoader.get(applicationContext)
                preloadEmojiImages(
                    urls = urls,
                    // 磁盘缓存命中由 Coil `execute` 内部处理；这里不做二次查询，避免重复打开索引。
                    existing = { false },
                    fetch = { url -> preloadOne(loader, url) },
                )
            }
            markCompleted()
            Result.success()
        }.getOrElse { Result.success() }
    }

    /** 拉一张表情图写入磁盘缓存；任何失败（含取消外的异常）都吞成 false，不向外抛。 */
    private suspend fun preloadOne(loader: ImageLoader, url: String): Boolean {
        return try {
            val request = ImageRequest.Builder(applicationContext)
                .data(url)
                .size(Size.ORIGINAL)
                .build()
            when (val result = loader.execute(request)) {
                is SuccessResult -> true
                else -> false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 当前活动网络是否不计费（`NET_CAPABILITY_NOT_METERED`）。
     *
     * 权限：`ACCESS_NETWORK_STATE` 已在 `AndroidManifest.xml` 声明；探测全程 `runCatching` 兜底，
     * 取不到 `ConnectivityManager` / 活动网络 / capabilities 时返回 true，把判定交给 WorkManager 约束。
     */
    private fun isUnmeteredNetwork(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching true
        val network = cm.activeNetwork ?: return@runCatching true
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching true
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(true)

    private fun isRecentlyCompleted(): Boolean {
        val lastDone = kv.decodeLong(KEY_LAST_DONE, 0L)
        return lastDone > 0L && System.currentTimeMillis() - lastDone < REPEAT_INTERVAL_MS
    }

    private fun markCompleted() {
        kv.encode(KEY_LAST_DONE, System.currentTimeMillis())
    }

    companion object {
        /** Worker 唯一任务名；`KEEP` 避免冷启动重复排队。 */
        const val NAME = "emoji-preload"

        /** 独立 MMKV key，不进 [SettingsStore]；0 = 从未跑完。 */
        private const val KEY_LAST_DONE = "emoji_preload_last_done"

        /** 重复预加载间隔：7 天。 */
        private const val REPEAT_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

        private val kv: MMKV by lazy { MMKV.defaultMMKV() }

        /** 仅在不计费网络执行：离线 / 流量网络排队没有意义。 */
        private val constraints: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()

        /** 应用启动时补跑一次：KEEP 避免冷启动重复排队；开关在 Worker 内部门控。 */
        fun enqueueOnStart(context: Context) {
            val request = OneTimeWorkRequestBuilder<EmojiPreloadWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
