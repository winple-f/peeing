package com.prostaterehab.app.ui.record

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.data.entity.UrinationRecord
import com.prostaterehab.app.databinding.ActivityAddRecordBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class AddRecordActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddRecordBinding
    private lateinit var app: ProstateRehabApp
    private var userId: Long = -1
    private var recordId: Long = -1
    private val calendar = Calendar.getInstance()
    private var volumeLevel = VOLUME_MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddRecordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()
        if (userId == -1L) {
            Toast.makeText(this, R.string.login_required, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.add_record)

        recordId = intent.getLongExtra(EXTRA_RECORD_ID, -1)

        // 旋转屏幕后恢复用户选择的记录时间与尿量档位
        if (savedInstanceState != null) {
            calendar.timeInMillis = savedInstanceState.getLong(
                STATE_RECORD_TIME,
                System.currentTimeMillis()
            )
            volumeLevel = savedInstanceState.getInt(STATE_VOLUME_LEVEL, VOLUME_MEDIUM)
        }

        setupClickListeners()
        setupSymptomSliders()
        updateVolumeSelection()
        updateTimeDisplay()

        // 放在监听器之后加载：确保症状勾选能正确展开/收起滑块、并回填评分文案
        if (recordId != -1L) {
            loadRecordData()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_RECORD_TIME, calendar.timeInMillis)
        outState.putInt(STATE_VOLUME_LEVEL, volumeLevel)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupClickListeners() {
        binding.tvTime.setOnClickListener {
            showDateTimePicker()
        }

        binding.volumeLow.setOnClickListener {
            volumeLevel = VOLUME_LOW
            updateVolumeSelection()
        }
        binding.volumeMedium.setOnClickListener {
            volumeLevel = VOLUME_MEDIUM
            updateVolumeSelection()
        }
        binding.volumeHigh.setOnClickListener {
            volumeLevel = VOLUME_HIGH
            updateVolumeSelection()
        }

        binding.btnSave.setOnClickListener {
            saveRecord()
        }
    }

    private fun setupSymptomSliders() {
        setupSymptomSlider(binding.cbLeakage, binding.sliderLeakage, binding.seekbarLeakage, binding.tvLeakageScore)
        setupSymptomSlider(binding.cbUrgency, binding.sliderUrgency, binding.seekbarUrgency, binding.tvUrgencyScore)
        setupSymptomSlider(binding.cbPain, binding.sliderPain, binding.seekbarPain, binding.tvPainScore)
        setupSymptomSlider(binding.cbWeakStream, binding.sliderWeakStream, binding.seekbarWeakStream, binding.tvWeakStreamScore)
        setupSymptomSlider(binding.cbIntermittent, binding.sliderIntermittent, binding.seekbarIntermittent, binding.tvIntermittentScore)
        setupSymptomSlider(binding.cbNocturia, binding.sliderNocturia, binding.seekbarNocturia, binding.tvNocturiaScore)
    }

    private fun setupSymptomSlider(
        checkBox: com.google.android.material.checkbox.MaterialCheckBox,
        sliderLayout: View,
        seekBar: SeekBar,
        scoreText: android.widget.TextView
    ) {
        checkBox.setOnCheckedChangeListener { _, isChecked ->
            sliderLayout.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                scoreText.text = "${progress + 1}分"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateVolumeSelection() {
        val selectedColor = ContextCompat.getColor(this, R.color.primary_light)
        val normalColor = ContextCompat.getColor(this, R.color.white)

        binding.volumeLow.setCardBackgroundColor(if (volumeLevel == VOLUME_LOW) selectedColor else normalColor)
        binding.volumeMedium.setCardBackgroundColor(if (volumeLevel == VOLUME_MEDIUM) selectedColor else normalColor)
        binding.volumeHigh.setCardBackgroundColor(if (volumeLevel == VOLUME_HIGH) selectedColor else normalColor)
    }

    private fun showDateTimePicker() {
        val datePicker = DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month)
                calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)

                TimePickerDialog(
                    this,
                    { _, hourOfDay, minute ->
                        calendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
                        calendar.set(Calendar.MINUTE, minute)
                        updateTimeDisplay()
                    },
                    calendar.get(Calendar.HOUR_OF_DAY),
                    calendar.get(Calendar.MINUTE),
                    true
                ).show()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        datePicker.show()
    }

    private fun updateTimeDisplay() {
        val sdf = SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.CHINA)
        binding.tvTime.text = sdf.format(calendar.time)
    }

    private fun loadRecordData() {
        lifecycleScope.launch {
            val record = app.urinationRecordRepository.getRecordById(recordId) ?: return@launch
            // 防越权：只能编辑自己的记录
            if (record.userId != userId) {
                Toast.makeText(this@AddRecordActivity, R.string.login_required, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }

            calendar.timeInMillis = record.recordTime
            volumeLevel = record.volumeLevel

            binding.cbLeakage.isChecked = record.hasLeakage
            binding.cbUrgency.isChecked = record.hasUrgency
            binding.cbPain.isChecked = record.hasPain
            binding.cbWeakStream.isChecked = record.hasWeakStream
            binding.cbIntermittent.isChecked = record.hasIntermittent
            binding.cbNocturia.isChecked = record.hasNocturia
            binding.etNote.setText(record.note ?: "")

            record.leakageSeverity?.let { binding.seekbarLeakage.progress = it - 1 }
            record.urgencySeverity?.let { binding.seekbarUrgency.progress = it - 1 }
            record.painSeverity?.let { binding.seekbarPain.progress = it - 1 }
            record.weakStreamSeverity?.let { binding.seekbarWeakStream.progress = it - 1 }
            record.intermittentSeverity?.let { binding.seekbarIntermittent.progress = it - 1 }
            record.nocturiaSeverity?.let { binding.seekbarNocturia.progress = it - 1 }

            updateTimeDisplay()
            updateVolumeSelection()
        }
    }

    private fun saveRecord() {
        val record = UrinationRecord(
            id = if (recordId != -1L) recordId else 0,
            userId = userId,
            recordTime = calendar.timeInMillis,
            volumeLevel = volumeLevel,
            hasLeakage = binding.cbLeakage.isChecked,
            hasUrgency = binding.cbUrgency.isChecked,
            hasPain = binding.cbPain.isChecked,
            hasWeakStream = binding.cbWeakStream.isChecked,
            hasIntermittent = binding.cbIntermittent.isChecked,
            hasNocturia = binding.cbNocturia.isChecked,
            note = binding.etNote.text?.toString()?.trim()?.ifEmpty { null },
            leakageSeverity = if (binding.cbLeakage.isChecked) binding.seekbarLeakage.progress + 1 else null,
            urgencySeverity = if (binding.cbUrgency.isChecked) binding.seekbarUrgency.progress + 1 else null,
            painSeverity = if (binding.cbPain.isChecked) binding.seekbarPain.progress + 1 else null,
            weakStreamSeverity = if (binding.cbWeakStream.isChecked) binding.seekbarWeakStream.progress + 1 else null,
            intermittentSeverity = if (binding.cbIntermittent.isChecked) binding.seekbarIntermittent.progress + 1 else null,
            nocturiaSeverity = if (binding.cbNocturia.isChecked) binding.seekbarNocturia.progress + 1 else null
        )

        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            try {
                if (recordId != -1L) {
                    app.urinationRecordRepository.update(record)
                } else {
                    app.urinationRecordRepository.insert(record)
                }
                Toast.makeText(
                    this@AddRecordActivity,
                    R.string.record_saved,
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            } catch (e: Exception) {
                binding.btnSave.isEnabled = true
                Toast.makeText(
                    this@AddRecordActivity,
                    R.string.save_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_RECORD_ID = "record_id"

        private const val STATE_RECORD_TIME = "state_record_time"
        private const val STATE_VOLUME_LEVEL = "state_volume_level"

        private const val VOLUME_LOW = 0
        private const val VOLUME_MEDIUM = 1
        private const val VOLUME_HIGH = 2
    }
}
