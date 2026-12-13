package com.prostaterehab.app.data.dao

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.prostaterehab.app.data.entity.SurveyRecord

@Dao
interface SurveyRecordDao {

    @Insert
    suspend fun insert(record: SurveyRecord): Long

    @Update
    suspend fun update(record: SurveyRecord)

    @Delete
    suspend fun delete(record: SurveyRecord)

    @Query("SELECT * FROM survey_records WHERE userId = :userId ORDER BY surveyDate DESC")
    fun getRecordsByUserId(userId: Long): LiveData<List<SurveyRecord>>

    @Query("SELECT * FROM survey_records WHERE userId = :userId ORDER BY surveyDate DESC")
    suspend fun getRecordsListByUserId(userId: Long): List<SurveyRecord>

    @Query("SELECT * FROM survey_records WHERE id = :recordId")
    suspend fun getRecordById(recordId: Long): SurveyRecord?

    /** 取该时间点最近一次填写记录；同一时间点允许多次评估（历史版本保留） */
    @Query("SELECT * FROM survey_records WHERE userId = :userId AND timePoint = :timePoint ORDER BY surveyDate DESC LIMIT 1")
    suspend fun getRecordByTimePoint(userId: Long, timePoint: String): SurveyRecord?

    @Query("SELECT COUNT(*) FROM survey_records WHERE userId = :userId AND timePoint = :timePoint")
    suspend fun countByTimePoint(userId: Long, timePoint: String): Int

    @Query("SELECT COUNT(*) FROM survey_records WHERE userId = :userId")
    suspend fun countByUserId(userId: Long): Int
}
