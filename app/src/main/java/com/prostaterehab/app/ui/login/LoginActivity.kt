package com.prostaterehab.app.ui.login

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.databinding.ActivityLoginBinding
import com.prostaterehab.app.reminder.ReminderManager
import com.prostaterehab.app.ui.main.MainActivity
import com.prostaterehab.app.ui.register.RegisterActivity
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var app: ProstateRehabApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        setupClickListeners()
        restoreSessionIfValid()
    }

    /**
     * 已登录时直接进主页；但必须先确认用户仍然存在。
     * 旧实现只判断 userId != -1，数据库被清空（例如破坏性迁移）后会带着一个不存在的
     * userId 进入主页，后续记录全部挂成孤儿数据。
     */
    private fun restoreSessionIfValid() {
        val savedUserId = app.getCurrentUserId()
        if (savedUserId == -1L) return

        lifecycleScope.launch {
            val user = app.userRepository.getUserById(savedUserId)
            if (user != null) {
                goToMain()
            } else {
                app.clearCurrentUser()
            }
        }
    }

    private fun setupClickListeners() {
        binding.btnLogin.setOnClickListener {
            val username = binding.etUsername.text.toString().trim()
            // 密码不做 trim：前后空格也是用户设定的密码的一部分
            val password = binding.etPassword.text.toString()

            if (username.isEmpty()) {
                binding.etUsername.error = getString(R.string.please_enter_username)
                return@setOnClickListener
            }
            if (password.isEmpty()) {
                binding.etPassword.error = getString(R.string.please_enter_password)
                return@setOnClickListener
            }

            login(username, password)
        }

        binding.tvRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }

    private fun login(username: String, password: String) {
        binding.btnLogin.isEnabled = false
        lifecycleScope.launch {
            val user = app.userRepository.login(username, password)
            binding.btnLogin.isEnabled = true
            if (user != null) {
                app.setCurrentUserId(user.id)
                // 重新登录时补一次提醒排期：注销登录会取消提醒，重装/清数据后闹钟也会丢失
                ReminderManager.setAllReminders(this@LoginActivity, user.registerDate)
                Toast.makeText(this@LoginActivity, "登录成功", Toast.LENGTH_SHORT).show()
                goToMain()
            } else {
                Toast.makeText(
                    this@LoginActivity,
                    getString(R.string.login_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
