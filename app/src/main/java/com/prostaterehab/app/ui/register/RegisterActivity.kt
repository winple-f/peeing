package com.prostaterehab.app.ui.register

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.databinding.ActivityRegisterBinding
import com.prostaterehab.app.reminder.ReminderManager
import com.prostaterehab.app.ui.main.MainActivity
import kotlinx.coroutines.launch

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private lateinit var app: ProstateRehabApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.register_title)

        setupClickListeners()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupClickListeners() {
        binding.btnRegister.setOnClickListener {
            val username = binding.etUsername.text.toString().trim()
            val nickname = binding.etNickname.text.toString().trim()
            // 密码不 trim，同时限制最小长度（旧版本允许 1 位密码）
            val password = binding.etPassword.text.toString()
            val confirmPassword = binding.etConfirmPassword.text.toString()

            if (username.isEmpty()) {
                binding.etUsername.error = getString(R.string.please_enter_username)
                return@setOnClickListener
            }
            if (nickname.isEmpty()) {
                binding.etNickname.error = getString(R.string.please_enter_nickname)
                return@setOnClickListener
            }
            if (password.length < MIN_PASSWORD_LENGTH) {
                binding.etPassword.error = getString(R.string.password_too_short)
                return@setOnClickListener
            }
            if (password != confirmPassword) {
                binding.etConfirmPassword.error = getString(R.string.password_not_match)
                return@setOnClickListener
            }

            register(username, password, nickname)
        }

        binding.tvLogin.setOnClickListener {
            finish()
        }
    }

    private fun register(username: String, password: String, nickname: String) {
        binding.btnRegister.isEnabled = false
        lifecycleScope.launch {
            val user = app.userRepository.register(username, password, nickname)
            binding.btnRegister.isEnabled = true
            if (user != null) {
                // 注册即建立提醒排期（以注册日期为基线）
                ReminderManager.setAllReminders(this@RegisterActivity, user.registerDate)
                // 注册后直接登录，省掉“注册完还要再输一次密码”的环节
                app.setCurrentUserId(user.id)
                Toast.makeText(
                    this@RegisterActivity,
                    "注册成功！您的编号：${user.patientNumber}",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(Intent(this@RegisterActivity, MainActivity::class.java))
                finish()
            } else {
                Toast.makeText(
                    this@RegisterActivity,
                    getString(R.string.username_exists),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 6
    }
}
