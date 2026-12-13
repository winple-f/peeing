package com.prostaterehab.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.data.SurveyTimePoints
import java.util.Calendar

/**
 * 随访提醒管理器
 * 负责设置和取消四个时间点的提醒：基线、1个月、3个月、6个月
 *
 * 说明：
 * - 闹钟在设备重启后会被系统清空，因此 [BootReceiver] 需要在开机/应用更新后重新调用 [setAllReminders]。
 * - Android 12+ 需要“精确闹钟”授权，未授权时自动降级为不精确闹钟（仍会提醒，只是可能延迟）。
 */
object ReminderManager {

    private const val REQUEST_CODE_BASELINE = 1001
    private const val REQUEST_CODE_1MONTH = 1002
    private const val REQUEST_CODE_3MONTH = 1003
    private const val REQUEST_CODE_6MONTH = 1004

    private const val KEY_LAST_SCHEDULED = "reminder_last_scheduled_at"

    /** 一个随访提醒的计划信息，供排期与自检页共用，避免两处各算一遍 */
    data class PlannedReminder(
        val requestCode: Int,
        val label: String,
        val message: String,
        val triggerAt: Long
    )

    /** 通知权限（Android 13+ 为运行时权限）是否已授予 */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 是否允许设置精确闹钟（Android 12+ 需要单独授权） */
    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    /** 跳转到系统“闹钟和提醒”授权页；不需要跳转时返回 null */
    fun exactAlarmSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (canScheduleExactAlarms(context)) return null
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** 提醒请求码 → 对应随访时间点，供通知点击直达对应问卷 */
    fun timePointForRequestCode(requestCode: Int): String? = when (requestCode) {
        REQUEST_CODE_BASELINE -> SurveyTimePoints.T0
        REQUEST_CODE_1MONTH -> SurveyTimePoints.T1
        REQUEST_CODE_3MONTH -> SurveyTimePoints.T2
        REQUEST_CODE_6MONTH -> SurveyTimePoints.T3
        else -> null
    }

    /**
     * 按注册日期推算 4 个提醒的计划触发时间。
     * 只做计算，不落闹钟；自检页需要展示“本该在什么时候响”。
     */
    fun plannedReminders(baselineDate: Long): List<PlannedReminder> = listOf(
        PlannedReminder(
            REQUEST_CODE_BASELINE,
            "基线评估（注册后第 2 天）",
            "请完成基线评估，填写随访问卷",
            atDaysAfter(baselineDate, 1)
        ),
        PlannedReminder(
            REQUEST_CODE_1MONTH,
            "1 个月随访",
            "1个月随访时间到了，请填写随访问卷",
            atMonthsAfter(baselineDate, 1)
        ),
        PlannedReminder(
            REQUEST_CODE_3MONTH,
            "3 个月随访",
            "3个月随访时间到了，请填写随访问卷",
            atMonthsAfter(baselineDate, 3)
        ),
        PlannedReminder(
            REQUEST_CODE_6MONTH,
            "6 个月随访",
            "6个月随访时间到了，请填写随访问卷",
            atMonthsAfter(baselineDate, 6)
        )
    )

    /** 最近一次成功排定的时间（自检页用来判断排期代码是否真的跑过） */
    fun lastScheduledAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SCHEDULED, 0L)

    /**
     * 设置所有随访提醒
     * @param context 上下文
     * @param baselineDate 基线日期（时间戳），默认使用当前时间
     */
    fun setAllReminders(context: Context, baselineDate: Long = System.currentTimeMillis()) {
        plannedReminders(baselineDate).forEach { planned ->
            setReminder(context, planned.requestCode, planned.triggerAt, planned.message)
        }
        prefs(context).edit()
            .putLong(KEY_LAST_SCHEDULED, System.currentTimeMillis())
            .apply()
    }

    /**
     * 设置单个提醒
     */
    private fun setReminder(context: Context, requestCode: Int, triggerTime: Long, message: String) {
        // 如果时间已经过去了，就不设置了
        if (triggerTime <= System.currentTimeMillis()) {
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("message", message)
            putExtra("request_code", requestCode)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            } else {
                // 没有精确闹钟授权：降级为不精确闹钟，避免提醒完全丢失
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }
        } catch (e: SecurityException) {
            // OEM 定制系统仍可能抛 SecurityException，最后兜底为普通闹钟
            runCatching {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
        }
    }

    /**
     * 取消所有提醒（退出登录时调用，避免给已注销用户推送提醒）
     */
    fun cancelAllReminders(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)

        val requestCodes = intArrayOf(
            REQUEST_CODE_BASELINE,
            REQUEST_CODE_1MONTH,
            REQUEST_CODE_3MONTH,
            REQUEST_CODE_6MONTH
        )

        for (code in requestCodes) {
            // FLAG_NO_CREATE：不存在就不创建，避免平白留下一个空 PendingIntent
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                code,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: continue
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }

        prefs(context).edit().remove(KEY_LAST_SCHEDULED).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(ProstateRehabApp.PREF_NAME, Context.MODE_PRIVATE)

    private fun nineAm(calendar: Calendar): Long {
        calendar.set(Calendar.HOUR_OF_DAY, 9)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun atDaysAfter(baselineDate: Long, days: Int): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = baselineDate
            add(Calendar.DAY_OF_MONTH, days)
        }
        return nineAm(calendar)
    }

    private fun atMonthsAfter(baselineDate: Long, months: Int): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = baselineDate
            add(Calendar.MONTH, months)
        }
        return nineAm(calendar)
    }
}
