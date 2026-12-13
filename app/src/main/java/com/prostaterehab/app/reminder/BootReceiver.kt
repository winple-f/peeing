package com.prostaterehab.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.prostaterehab.app.ProstateRehabApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 开机 / 应用升级后重建随访提醒。
 *
 * AlarmManager 里的闹钟在设备重启后会被系统清空，而本项目需要覆盖 1、3、6 个月这种长周期，
 * 不重建就等于随访提醒全部失效，因此这里必须从数据库取回注册日期并重新排期。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val app = context.applicationContext as? ProstateRehabApp ?: return
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val userId = app.getCurrentUserId()
                if (userId == -1L) return@launch
                val user = app.userRepository.getUserById(userId) ?: return@launch
                ReminderManager.setAllReminders(appContext, user.registerDate)
                Log.i(TAG, "已重建随访提醒，基线时间 ${user.registerDate}")
            } catch (e: Exception) {
                Log.w(TAG, "重建随访提醒失败", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BootReceiver"
    }
}
