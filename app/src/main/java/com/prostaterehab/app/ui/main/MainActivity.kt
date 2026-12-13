package com.prostaterehab.app.ui.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.databinding.ActivityMainBinding
import com.prostaterehab.app.reminder.ReminderManager
import com.prostaterehab.app.ui.chart.ChartActivity
import com.prostaterehab.app.ui.export.ExportActivity
import com.prostaterehab.app.ui.history.HistoryActivity
import com.prostaterehab.app.ui.login.LoginActivity
import com.prostaterehab.app.ui.record.AddRecordActivity
import com.prostaterehab.app.ui.survey.SurveyActivity
import kotlinx.coroutines.launch
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: ProstateRehabApp
    private var userId: Long = -1

    /** Android 13+ 的通知权限，不申请的话随访提醒会被系统静默丢弃 */
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                R.string.notification_permission_message,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()

        if (userId == -1L) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        setupUserInfo()
        setupClickListeners()
        ensureReminderPermissions()
    }

    override fun onResume() {
        super.onResume()
        // 每次回到主页都重新取“今天”的边界并统计，避免跨零点后数字不刷新
        refreshTodayCount()
    }

    private fun setupUserInfo() {
        lifecycleScope.launch {
            val user = app.userRepository.getUserById(userId) ?: return@launch
            binding.tvWelcome.text = getString(R.string.welcome, user.nickname)
            binding.tvPatientNumber.text = getString(R.string.patient_number_label, user.patientNumber)
        }
    }

    private fun setupClickListeners() {
        binding.cardQuickRecord.setOnClickListener {
            startActivity(Intent(this, AddRecordActivity::class.java))
        }

        binding.cardSurvey.setOnClickListener {
            startActivity(Intent(this, SurveyActivity::class.java))
        }

        binding.cardHistory.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        binding.cardChart.setOnClickListener {
            startActivity(Intent(this, ChartActivity::class.java))
        }

        binding.cardExport.setOnClickListener {
            startActivity(Intent(this, ExportActivity::class.java))
        }

        binding.btnLogout.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.logout)
                .setMessage(R.string.confirm_logout)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm) { _, _ ->
                    // 退出登录时取消随访提醒，避免给已注销的账号继续推送
                    ReminderManager.cancelAllReminders(this)
                    app.clearCurrentUser()
                    startActivity(Intent(this, LoginActivity::class.java))
                    finish()
                }
                .show()
        }
    }

    private fun refreshTodayCount() {
        if (userId == -1L) return
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = calendar.timeInMillis
        val todayEnd = todayStart + DAY_MILLIS

        lifecycleScope.launch {
            val todayCount = app.urinationRecordRepository.getDailyCount(userId, todayStart, todayEnd)
            binding.tvTodayCount.text = getString(R.string.today_count, todayCount)
        }
    }

    /**
     * 随访提醒依赖两个系统能力：
     * 1. Android 13+ 的通知权限（POST_NOTIFICATIONS），未授予则通知被静默丢弃；
     * 2. Android 12+ 的精确闹钟授权，未授予只能延迟提醒。
     * 两者都只在首次进入主页时引导一次，避免每次打开都弹窗骚扰。
     */
    private fun ensureReminderPermissions() {
        val prefs = getSharedPreferences(ProstateRehabApp.PREF_NAME, Context.MODE_PRIVATE)

        val needNotification = !ReminderManager.hasNotificationPermission(this) &&
            !prefs.getBoolean(KEY_ASKED_NOTIFICATION, false)
        if (needNotification) {
            prefs.edit().putBoolean(KEY_ASKED_NOTIFICATION, true).apply()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val exactAlarmIntent = ReminderManager.exactAlarmSettingsIntent(this)
        val needExactAlarm = exactAlarmIntent != null &&
            !prefs.getBoolean(KEY_ASKED_EXACT_ALARM, false)
        if (needExactAlarm) {
            prefs.edit().putBoolean(KEY_ASKED_EXACT_ALARM, true).apply()
            AlertDialog.Builder(this)
                .setTitle(R.string.exact_alarm_title)
                .setMessage(R.string.exact_alarm_message)
                .setNegativeButton(R.string.later, null)
                .setPositiveButton(R.string.go_settings) { _, _ ->
                    runCatching { startActivity(exactAlarmIntent) }
                }
                .show()
        }
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
        const val KEY_ASKED_NOTIFICATION = "asked_notification_permission"
        const val KEY_ASKED_EXACT_ALARM = "asked_exact_alarm_permission"
    }
}
