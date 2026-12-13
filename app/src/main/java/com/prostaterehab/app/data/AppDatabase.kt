package com.prostaterehab.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.prostaterehab.app.data.dao.SurveyRecordDao
import com.prostaterehab.app.data.dao.UrinationRecordDao
import com.prostaterehab.app.data.dao.UserDao
import com.prostaterehab.app.data.entity.SurveyRecord
import com.prostaterehab.app.data.entity.UrinationRecord
import com.prostaterehab.app.data.entity.User

@Database(
    entities = [
        User::class,
        UrinationRecord::class,
        SurveyRecord::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun userDao(): UserDao
    abstract fun urinationRecordDao(): UrinationRecordDao
    abstract fun surveyRecordDao(): SurveyRecordDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * v2 -> v3：补充索引（user 查询、按用户+时间范围查询、按用户+时间点查询）。
         * 只增索引，不动数据，且全部使用 IF NOT EXISTS，升级失败风险为零。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_users_username ON users (username)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_users_patientNumber ON users (patientNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_urination_records_userId ON urination_records (userId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_urination_records_userId_recordTime ON urination_records (userId, recordTime)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_survey_records_userId ON survey_records (userId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_survey_records_userId_timePoint ON survey_records (userId, timePoint)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "prostate_rehab_db"
                )
                    // 刻意不使用 fallbackToDestructiveMigration：
                    // 临床随访数据丢失不可恢复，宁可升级时暴露问题也不静默清库。
                    .addMigrations(MIGRATION_2_3)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
