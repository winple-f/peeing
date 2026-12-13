package com.prostaterehab.app.data.repository

import com.prostaterehab.app.data.dao.UserDao
import com.prostaterehab.app.data.entity.User
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class UserRepository(private val userDao: UserDao) {

    /**
     * 密码派生：PBKDF2-HMAC-SHA256 + 随机盐。
     * 存储格式：pbkdf2:<迭代次数>:<salt Base64>:<hash Base64>
     * （java.util.Base64 需要 API 26+，与 minSdk 一致）
     */
    private fun hashPassword(password: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(password, salt, ITERATIONS)
        val encoder = Base64.getEncoder()
        return "$PREFIX$SEPARATOR$ITERATIONS$SEPARATOR" +
            "${encoder.encodeToString(salt)}$SEPARATOR${encoder.encodeToString(hash)}"
    }

    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** 校验密码；返回 true 表示匹配。 */
    private fun verifyPassword(password: String, stored: String): Boolean {
        if (stored.startsWith("$PREFIX$SEPARATOR")) {
            val parts = stored.split(SEPARATOR)
            if (parts.size != 4) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            val decoder = Base64.getDecoder()
            val salt = runCatching { decoder.decode(parts[2]) }.getOrNull() ?: return false
            val expected = runCatching { decoder.decode(parts[3]) }.getOrNull() ?: return false
            val actual = pbkdf2(password, salt, iterations)
            return MessageDigest.isEqual(expected, actual)
        }
        // 兼容 alpha-1.2.2 及更早版本写入的无盐 MD5
        return MessageDigest.isEqual(
            stored.toByteArray(Charsets.UTF_8),
            legacyMd5(password).toByteArray(Charsets.UTF_8)
        )
    }

    private fun legacyMd5(password: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(password.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun isLegacyHash(stored: String): Boolean = !stored.startsWith("$PREFIX$SEPARATOR")

    /**
     * 生成患者编号：PR + 年份 + 4位序号。
     * 旧实现直接用 COUNT(*)+1，一旦历史数据被清理就会重号；这里改为“生成后校验+自增重试”。
     */
    private suspend fun generatePatientNumber(): String {
        val year = SimpleDateFormat("yyyy", Locale.CHINA).format(Date())
        var seq = userDao.getUserCount() + 1
        repeat(MAX_PATIENT_NUMBER_ATTEMPTS) {
            val candidate = "PR$year" + String.format(Locale.CHINA, "%04d", seq)
            if (userDao.findByPatientNumber(candidate) == null) return candidate
            seq++
        }
        // 极端情况下（手工导入数据等）退化为时间戳后缀，保证不重复
        return "PR$year" + System.currentTimeMillis().toString().takeLast(4)
    }

    suspend fun register(username: String, password: String, nickname: String): User? {
        // 检查用户名是否已存在
        if (userDao.findByUsername(username) != null) {
            return null
        }
        val patientNumber = generatePatientNumber()
        val user = User(
            patientNumber = patientNumber,
            username = username,
            password = hashPassword(password),
            nickname = nickname,
            registerDate = System.currentTimeMillis()
        )
        val id = userDao.insert(user)
        return user.copy(id = id)
    }

    suspend fun login(username: String, password: String): User? {
        val user = userDao.findByUsername(username) ?: return null
        if (!verifyPassword(password, user.password)) return null
        // 旧 MD5 密码在登录成功后静默升级为 PBKDF2
        return if (isLegacyHash(user.password)) {
            val upgraded = user.copy(password = hashPassword(password))
            userDao.update(upgraded)
            upgraded
        } else {
            user
        }
    }

    suspend fun getUserById(userId: Long): User? {
        return userDao.getUserById(userId)
    }

    suspend fun updateUser(user: User) {
        userDao.update(user)
    }

    private companion object {
        const val PREFIX = "pbkdf2"
        const val SEPARATOR = ":"
        const val ALGORITHM = "PBKDF2WithHmacSHA256"
        const val ITERATIONS = 100_000
        const val SALT_BYTES = 16
        const val KEY_BITS = 256
        const val MAX_PATIENT_NUMBER_ATTEMPTS = 50
    }
}
