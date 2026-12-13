package com.prostaterehab.app.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 用户实体
 *
 * 注意：password 字段存储的是 PBKDF2 派生值（旧版本为无盐 MD5，登录成功时自动升级），
 * 不保存明文。
 */
@Entity(
    tableName = "users",
    indices = [
        Index(value = ["username"]),
        Index(value = ["patientNumber"])
    ]
)
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientNumber: String, // 患者编号，系统自动生成
    val username: String, // 用户名/手机号
    val password: String, // 密码（PBKDF2 派生值，兼容旧 MD5）
    val nickname: String, // 昵称
    val registerDate: Long, // 注册时间（时间戳）
    val baselineDate: Long? = null // 基线评估日期
)
