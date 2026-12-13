package com.prostaterehab.app.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.data.AppDatabase
import com.prostaterehab.app.data.SurveyTimePoints
import com.prostaterehab.app.databinding.ActivityDiagnosticsBinding
import com.prostaterehab.app.reminder.ReminderManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 自检页（仅调试版可见）。
 *
 * 目的：让非开发人员在不接电脑、不用 adb 的前提下，判断三件事是否正常：
 * 1. 通知权限与准点提醒权限拿到了没有；
 * 2. 4 个随访提醒是否被真正排定过（系统不允许回读闹钟，用“最近一次排定”+计划时间佐证）；
 * 3. 本机数据是否真的写进库了（记录数、各时间点评估次数）。
 *
 * 本页文案为开发自检用途，直接内联中文字符串，不进 strings.xml 翻译流程。
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding
    private lateinit var app: ProstateRehabApp
    private var userId = -1L
    private var baselineDate = 0L

    private val report = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.self_check_title)

        setupActions()
        render()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupActions() {
        binding.btnOpenNotificationSettings.setOnClickListener {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
            runCatching { startActivity(intent) }
                .onFailure { Toast.makeText(this, "无法打开系统通知设置", Toast.LENGTH_SHORT).show() }
        }

        binding.btnOpenExactAlarmSettings.setOnClickListener {
            val intent = ReminderManager.exactAlarmSettingsIntent(this)
            if (intent == null) {
                Toast.makeText(this, "当前系统不需要（或已允许）准点提醒授权", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            runCatching { startActivity(intent) }
                .onFailure { Toast.makeText(this, "无法打开该设置页", Toast.LENGTH_SHORT).show() }
        }

        binding.btnTestNotification.setOnClickListener {
            if (!ReminderManager.hasNotificationPermission(this)) {
                Toast.makeText(this, "尚未授予通知权限，请先点上方按钮开启", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "3 秒后会收到一条通知…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                delay(3_000)
                sendTestNotification()
            }
        }

        binding.btnReschedule.setOnClickListener {
            if (baselineDate <= 0L) {
                Toast.makeText(this, "缺少注册日期，无法排定", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            ReminderManager.setAllReminders(this, baselineDate)
            Toast.makeText(this, R.string.self_check_rescheduled, Toast.LENGTH_SHORT).show()
            render()
        }

        binding.btnCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("自检信息", report.toString()))
            Toast.makeText(this, R.string.self_check_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun render() {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val versionName = runCatching {
                    packageManager.getPackageInfo(packageName, 0).versionName
                }.getOrNull() ?: "-"

                val dbVersion = runCatching {
                    AppDatabase.getDatabase(this@DiagnosticsActivity).openHelper.readableDatabase.version
                }.getOrDefault(-1)

                val user = if (userId == -1L) null else app.userRepository.getUserById(userId)
                val urinationCount = if (userId == -1L) 0
                else app.urinationRecordRepository.countByUserId(userId)
                val surveyCount = if (userId == -1L) 0
                else app.surveyRecordRepository.countByUserId(userId)
                val perPoint = SurveyTimePoints.ALL.map { point ->
                    val count = if (userId == -1L) 0
                    else app.surveyRecordRepository.countByTimePoint(userId, point)
                    point to count
                }

                Snapshot(versionName, dbVersion, user?.nickname, user?.patientNumber, user?.registerDate ?: 0L,
                    urinationCount, surveyCount, perPoint)
            }

            baselineDate = snapshot.registerDate
            report.clear()

            val env = buildString {
                appendLine("【环境】")
                appendLine("App 版本：${snapshot.versionName}（debug）")
                appendLine("数据库版本：v${snapshot.dbVersion}")
                appendLine("系统：Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
                append("机型：${Build.MANUFACTURER} ${Build.MODEL}")
            }
            binding.tvEnv.text = env
            report.appendLine(env).appendLine()

            val notificationOk = ReminderManager.hasNotificationPermission(this@DiagnosticsActivity)
            val exactOk = ReminderManager.canScheduleExactAlarms(this@DiagnosticsActivity)
            val permission = buildString {
                appendLine("【权限】")
                appendLine("通知权限：${if (notificationOk) "✅ 已开启" else "❌ 未开启（Android 13+ 必须手动允许）"}")
                append("准点提醒：${if (exactOk) "✅ 已允许" else "⚠️ 未允许（提醒会延迟，不会丢失）"}")
            }
            binding.tvPermission.text = permission
            report.appendLine(permission).appendLine()

            val reminder = buildString {
                appendLine("【随访提醒】")
                if (userId == -1L) {
                    append("未登录，无提醒计划")
                } else {
                    val last = ReminderManager.lastScheduledAt(this@DiagnosticsActivity)
                    appendLine(
                        "最近一次排定：${
                            if (last > 0) formatDateTime(last) else "从未排定（异常）"
                        }"
                    )
                    appendLine("注册日期：${formatDateTime(snapshot.registerDate)}")
                    val now = System.currentTimeMillis()
                    ReminderManager.plannedReminders(snapshot.registerDate).forEachIndexed { index, planned ->
                        val status = if (planned.triggerAt <= now) "已过期（不再排定）" else "待触发"
                        append("${index + 1}. ${planned.label}：${formatDateTime(planned.triggerAt)} · $status")
                        if (index < 3) appendLine()
                    }
                }
            }
            binding.tvReminder.text = reminder
            report.appendLine(reminder).appendLine()

            val data = buildString {
                appendLine("【本机数据】")
                if (userId == -1L) {
                    append("未登录")
                } else {
                    appendLine("用户：${snapshot.nickname ?: "-"}（${snapshot.patientNumber ?: "-"}）")
                    appendLine("排尿记录：${snapshot.urinationCount} 条")
                    append("量表评估：${snapshot.surveyCount} 条（")
                    append(snapshot.perPointCounts.joinToString(" / ") { "${it.first} ${it.second} 次" })
                    append("）")
                }
            }
            binding.tvData.text = data
            report.appendLine(data)
        }
    }

    private fun sendTestNotification() {
        val notification = NotificationCompat.Builder(this, ProstateRehabApp.CHANNEL_ID_REMINDER)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(getString(R.string.self_check_notification_title))
            .setContentText(getString(R.string.self_check_notification_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(TEST_NOTIFICATION_ID, notification)
        }.onFailure {
            Toast.makeText(this, "发送失败：${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun formatDateTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        return sdf.format(Date(timestamp))
    }

    private data class Snapshot(
        val versionName: String?,
        val dbVersion: Int,
        val nickname: String?,
        val patientNumber: String?,
        val registerDate: Long,
        val urinationCount: Int,
        val surveyCount: Int,
        val perPointCounts: List<Pair<String, Int>>
    )

    private companion object {
        const val TEST_NOTIFICATION_ID = 9001
    }
}
