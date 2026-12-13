package com.prostaterehab.app.reminder

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.ui.survey.SurveyActivity

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Android 13+ 未授予通知权限时 notify() 会被系统静默丢弃，这里直接返回并记录日志
        if (!ReminderManager.hasNotificationPermission(context)) {
            Log.w(TAG, "缺少 POST_NOTIFICATIONS 权限，本次随访通知被跳过")
            return
        }

        val message = intent.getStringExtra("message") ?: context.getString(R.string.reminder_content)
        val requestCode = intent.getIntExtra("request_code", 0)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 点击通知直接进入对应时间点的量表页面
        val timePoint = ReminderManager.timePointForRequestCode(requestCode)
        val openIntent = SurveyActivity.newIntent(context, timePoint).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ProstateRehabApp.CHANNEL_ID_REMINDER)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.reminder_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching { notificationManager.notify(requestCode, notification) }
            .onFailure { Log.w(TAG, "发送随访通知失败", it) }
    }

    private companion object {
        const val TAG = "ReminderReceiver"
    }
}
