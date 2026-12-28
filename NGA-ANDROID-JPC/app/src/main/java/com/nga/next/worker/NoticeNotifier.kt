package com.nga.next.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.nga.next.app.MainActivity
import com.nga.next.data.NoticeNotifyEntry
import com.nga.next.data.buildNoticeDigest

/**
 * 提醒消息的系统通知出口。
 *
 * 一批新未读提醒**只发一条**汇总通知，固定使用 [NOTIFICATION_ID]：
 * 已有该类通知时再次 `notify` 会原地覆盖旧内容，不会在通知栏堆叠多条。
 */
object NoticeNotifier {

    /** 通知渠道 id（与系统通知设置里的渠道标识对应）。 */
    const val CHANNEL_ID = "notice_notify"

    /** 固定通知 id：同类提醒通知共用，保证后续新未读覆盖已有通知。 */
    const val NOTIFICATION_ID = 0x4E47

    const val CHANNEL_NAME = "NGA 提醒"

    /**
     * 把一批新未读提醒合并成一条系统通知发出。
     *
     * 固定 [NOTIFICATION_ID] + 固定 PendingIntent requestCode，已有通知会被覆盖更新。
     * 空列表直接忽略，避免空通知。
     */
    fun notifyNewUnread(context: Context, entries: List<NoticeNotifyEntry>) {
        if (entries.isEmpty()) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)
        }

        val digest = buildNoticeDigest(entries)
        val intent = Intent(context, MainActivity::class.java).apply {
            data = android.net.Uri.parse("nga://notices")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(resolveSmallIcon(context))
            .setContentTitle(digest.title)
            .setContentText(digest.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(digest.bigText))
            .setNumber(entries.size)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .build()
        // 固定 id：通知栏已有提醒通知时覆盖原通知，不新增条目。
        manager.notify(NOTIFICATION_ID, notification)
    }

    /** 移除提醒汇总通知：当前所有提醒已读/清空或后台轮询确认无未读时调用。 */
    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        manager.cancel(NOTIFICATION_ID)
    }

    /** 复用应用既有 launcher 图标；资源解析不到时兜底系统信息图标。 */
    private fun resolveSmallIcon(context: Context): Int {
        val res = context.resources.getIdentifier("ic_launcher", "mipmap", context.packageName)
        return if (res != 0) res else android.R.drawable.ic_dialog_info
    }
}