package com.prostaterehab.app.ui.export

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.databinding.ActivityExportBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ExportActivity : AppCompatActivity() {

    private lateinit var binding: ActivityExportBinding
    private lateinit var app: ProstateRehabApp
    private var userId: Long = -1
    private var exportRange = RANGE_ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityExportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()
        if (userId == -1L) {
            Toast.makeText(this, R.string.login_required, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.export_title)

        setupClickListeners()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupClickListeners() {
        binding.rangeGroup.setOnCheckedChangeListener { _, checkedId ->
            exportRange = when (checkedId) {
                R.id.range_all -> RANGE_ALL
                R.id.range_30 -> RANGE_LAST_30
                R.id.range_90 -> RANGE_LAST_90
                else -> RANGE_ALL
            }
        }

        binding.btnExport.setOnClickListener {
            exportData()
        }
    }

    private fun exportData() {
        binding.btnExport.isEnabled = false
        binding.btnExport.text = getString(R.string.exporting)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { createCsvFile() }
            }

            binding.btnExport.isEnabled = true
            binding.btnExport.text = getString(R.string.export_excel)

            val file = result.getOrNull()
            if (file != null && file.exists()) {
                shareFile(file)
            } else {
                result.exceptionOrNull()?.printStackTrace()
                Toast.makeText(
                    this@ExportActivity,
                    R.string.export_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun shareFile(file: File) {
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.export_share_title)))
    }

    private suspend fun createCsvFile(): File {
        val user = app.userRepository.getUserById(userId)
            ?: throw IllegalStateException("用户不存在")

        val endTime = System.currentTimeMillis()
        val startTime = when (exportRange) {
            RANGE_LAST_30 -> endTime - 30L * DAY_MILLIS
            RANGE_LAST_90 -> endTime - 90L * DAY_MILLIS
            else -> 0L
        }

        val urinationRecords = if (startTime > 0) {
            app.urinationRecordRepository.getRecordsByDateRange(userId, startTime, endTime)
        } else {
            app.urinationRecordRepository.getRecordsListByUserId(userId)
        }

        val allSurveyRecords = app.surveyRecordRepository.getRecordsListByUserId(userId)
        // 量表记录也按导出范围过滤：只导出该时间段内填写的量表
        val surveyRecords = if (startTime > 0) {
            allSurveyRecords.filter { it.surveyDate >= startTime && it.surveyDate < endTime }
        } else {
            allSurveyRecords
        }

        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA)
        val fileName = "康复数据_${user.patientNumber}_${sdf.format(Date())}.csv"

        val dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
        val file = File(dir, fileName)

        OutputStreamWriter(file.outputStream(), Charsets.UTF_8).use { writer ->
            writer.write("\uFEFF")

            writer.write("患者信息\n")
            writer.write("患者编号,${escapeCsv(user.patientNumber)}\n")
            writer.write("昵称,${escapeCsv(user.nickname)}\n")
            writer.write("用户名,${escapeCsv(user.username)}\n")
            writer.write("注册日期,${formatDate(user.registerDate)}\n")
            writer.write("\n")

            writer.write("排尿记录\n")
            writer.write(
                "序号,记录时间,尿量,漏尿,漏尿评分,尿急,尿急评分,尿痛,尿痛评分," +
                    "尿线变细,尿线变细评分,间断排尿,间断排尿评分,夜间排尿,夜间排尿评分,备注\n"
            )
            for ((idx, record) in urinationRecords.sortedBy { it.recordTime }.withIndex()) {
                writer.write("${idx + 1},")
                writer.write("${formatDateTime(record.recordTime)},")
                writer.write("${volumeText(record.volumeLevel)},")
                writer.write("${yesNo(record.hasLeakage)},")
                writer.write("${record.leakageSeverity ?: ""},")
                writer.write("${yesNo(record.hasUrgency)},")
                writer.write("${record.urgencySeverity ?: ""},")
                writer.write("${yesNo(record.hasPain)},")
                writer.write("${record.painSeverity ?: ""},")
                writer.write("${yesNo(record.hasWeakStream)},")
                writer.write("${record.weakStreamSeverity ?: ""},")
                writer.write("${yesNo(record.hasIntermittent)},")
                writer.write("${record.intermittentSeverity ?: ""},")
                writer.write("${yesNo(record.hasNocturia)},")
                writer.write("${record.nocturiaSeverity ?: ""},")
                writer.write("${escapeCsv(record.note ?: "")}\n")
            }
            writer.write("\n")

            writer.write("量表评估\n")
            writer.write(
                "时间点,评估日期,ICIQ-Q1,ICIQ-Q2,ICIQ-Q3,ICIQ-Q4,ICIQ总分," +
                    "IPSS-Q1,IPSS-Q2,IPSS-Q3,IPSS-Q4,IPSS-Q5,IPSS-Q6,IPSS-Q7,IPSS总分," +
                    "QoL评分,24h尿垫数,并发症,并发症说明,失访（研究者填写）,备注\n"
            )
            for (record in surveyRecords.sortedBy { it.surveyDate }) {
                writer.write("${escapeCsv(record.timePoint)},")
                // 同一时间点可能有多条评估（保留历史版本），因此精确到分钟以便区分
                writer.write("${formatDateTimeMinute(record.surveyDate)},")
                writer.write("${record.iciqQ1 ?: ""},")
                writer.write("${record.iciqQ2 ?: ""},")
                writer.write("${record.iciqQ3 ?: ""},")
                writer.write("${escapeCsv(record.iciqQ4 ?: "")},")
                writer.write("${record.iciqTotalScore ?: ""},")
                writer.write("${record.ipssQ1 ?: ""},")
                writer.write("${record.ipssQ2 ?: ""},")
                writer.write("${record.ipssQ3 ?: ""},")
                writer.write("${record.ipssQ4 ?: ""},")
                writer.write("${record.ipssQ5 ?: ""},")
                writer.write("${record.ipssQ6 ?: ""},")
                writer.write("${record.ipssQ7 ?: ""},")
                writer.write("${record.ipssTotalScore ?: ""},")
                writer.write("${record.qolScore ?: ""},")
                writer.write("${record.padCount24h ?: ""},")
                writer.write("${yesNo(record.hasComplication == true)},")
                writer.write("${escapeCsv(record.complicationNote ?: "")},")
                // 失访由研究者拿到数据后判定，App 端不再采集，列保留为空以免打乱研究模板
                writer.write(",")
                writer.write("${escapeCsv(record.note ?: "")}\n")
            }
        }

        return file
    }

    private fun volumeText(level: Int): String = when (level) {
        0 -> "少量"
        1 -> "中量"
        2 -> "大量"
        else -> "未知"
    }

    private fun yesNo(value: Boolean): String = if (value) "是" else "否"

    /** 逗号、引号、换行都可能让 CSV 列错位，必须转义 */
    private fun escapeCsv(text: String): String {
        return if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            "\"${text.replace("\"", "\"\"")}\""
        } else {
            text
        }
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA)
        return sdf.format(Date(timestamp))
    }

    private fun formatDateTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.CHINA)
        return sdf.format(Date(timestamp))
    }

    /** 评估日期精确到分钟：同一时间点允许多次评估，便于区分历史版本 */
    private fun formatDateTimeMinute(timestamp: Long): String = formatDateTime(timestamp)

    private companion object {
        const val RANGE_ALL = 0
        const val RANGE_LAST_30 = 1
        const val RANGE_LAST_90 = 2
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
