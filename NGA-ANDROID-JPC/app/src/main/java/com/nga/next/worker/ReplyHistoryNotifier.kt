package com.nga.next.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.nga.next.app.MainActivity

/** 回复历史任务失败通知：独立渠道与固定 id，不与提醒消息通知互相覆盖；点击进入回复历史页。 */
object ReplyHistoryNotifier {

    const val CHANNEL_ID = "reply_history_task"

    const val NOTIFICATION_ID = 0x4E48

    const val CHANNEL_NAME = "回复历史任务"

    fun notifyFailure(context: Context, taskTitle: String, pageLabel: String, reason: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            data = android.net.Uri.parse("nga://reply-history")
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
        val title = taskTitle.ifBlank { "回复历史任务" }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(resolveSmallIcon(context))
            .setContentTitle("回复历史任务失败")
            .setContentText("「$title」$pageLabel 请求失败，任务已停止")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "「$title」$pageLabel 请求失败，任务已停止：$reason",
                ),
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun resolveSmallIcon(context: Context): Int {
        val res = context.resources.getIdentifier("ic_launcher", "mipmap", context.packageName)
        return if (res != 0) res else android.R.drawable.ic_dialog_info
    }
}