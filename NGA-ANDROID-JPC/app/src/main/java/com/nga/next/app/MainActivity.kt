package com.nga.next.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.nga.next.mmkv.SettingsStore
import com.nga.next.routes.NgaAppRoot
import com.nga.next.ui.theme.NgaTheme

/**
 * 单 Activity 宿主：Compose 根 [NgaAppRoot] + A14 深链入口分发。
 *
 * 深链（`read.php?tid=` / `thread.php?fid=` / `nga://topic|forum/…`）由 manifest 的 VIEW
 * intent-filter 接住，这里解析成 [DeepLinkTarget] 放进 [pendingDeepLink]，由 [NgaAppRoot] 消费成站内路由；
 * 冷启动（onCreate）与运行中（onNewIntent）都走 [consumeDeepLink]，同一条 dataString 只消费一次。
 */
class MainActivity : ComponentActivity() {

    /** 待 NgaAppRoot 消费的深链目标；HomeScreen 应用后置 null。 */
    private val pendingDeepLink = mutableStateOf<DeepLinkTarget?>(null)

    /** 上一条已解析的 intent.dataString，避免配置变更 / 重复投递触发二次跳转。 */
    private var lastConsumedData: String? = null

    /** Android 13+ 通知运行时权限请求（仅在开启提醒通知且尚未授权时触发一次）。 */
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        // 冷启动：从 LAUNCHER 打开的 intent 没有 data，parseDeepLink 返回 null，不产生跳转。
        consumeDeepLink(intent)
        val container = (application as NgaApp).container
        setContent {
            NgaTheme {
                NgaAppRoot(container = container, pendingDeepLink = pendingDeepLink)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeDeepLink(intent, force = true)
    }

    /** Android 13+ 未授予通知权限时请求一次，保证新提醒系统通知能展示。 */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!SettingsStore.noticeNotifyEnabled) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** 解析 intent.dataString → 待处理深链；解析失败不覆盖已有待处理状态。 */
    private fun consumeDeepLink(intent: Intent?, force: Boolean = false) {
        val data = intent?.dataString?.trim().orEmpty()
        if (data.isEmpty()) return
        // 运行中再次点击同一条通知/深链（onNewIntent）应重新跳转；仅冷启动重建时按 dataString 去重
        if (!force && data == lastConsumedData) return
        val target = parseDeepLink(data) ?: return
        lastConsumedData = data
        pendingDeepLink.value = target
    }
}