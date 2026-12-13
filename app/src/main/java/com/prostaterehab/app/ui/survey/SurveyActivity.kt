package com.prostaterehab.app.ui.survey

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.checkbox.MaterialCheckBox
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.data.SurveyTimePoints
import com.prostaterehab.app.data.entity.SurveyRecord
import com.prostaterehab.app.databinding.ActivitySurveyBinding
import kotlinx.coroutines.launch

/**
 * 随访问卷：时间点 → ICIQ-SF → IPSS → QoL → 补充信息 → 结果。
 *
 * 关键行为：
 * 1. 同一用户 + 同一时间点只保留一条记录：进入时加载已有内容，提交时更新而不是重复插入。
 * 2. 旋转屏幕/系统回收后恢复已选答案。
 * 3. 未登录（userId == -1）不允许录入，避免产生孤儿数据。
 */
class SurveyActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySurveyBinding
    private lateinit var app: ProstateRehabApp

    private var userId: Long = -1L
    private var currentStep = STEP_TIME_POINT
    private var selectedTimePoint = SurveyTimePoints.T0

    /**
     * 该时间点已有的历史评估次数。
     * 产品决策（alpha-1.2.4）：同一时间点重填**不再覆盖**，每次提交都留一条版本，
     * 保证研究数据可溯源；这里只用来在提交前提示"这是第几次"。
     */
    private var previousVersionCount = 0

    /** 已经完成“载入/清空”的时间点；用于避免用户来回切步骤时把刚填的内容冲掉 */
    private var prefilledTimePoint: String? = null

    // ICIQ-SF
    private var iciqQ1 = -1
    private var iciqQ2 = -1
    private var iciqQ3 = -1
    private val iciqQ4 = linkedSetOf<String>()

    // IPSS
    private val ipssAnswers = IntArray(IPSS_QUESTION_COUNT) { -1 }

    // QoL
    private var qolScore = -1

    // 补充信息
    private var padCount: Int? = null
    private var hasComplication = false
    private var complicationNote: String? = null
    private var note: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySurveyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()
        if (userId == -1L) {
            Toast.makeText(this, R.string.login_required, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.survey_title)

        setupClickListeners()

        if (savedInstanceState != null) {
            restoreState(savedInstanceState)
            updateTimePointSelection()
            showStep(currentStep)
        } else {
            // 从随访提醒通知进入时，直接落到对应时间点的第一个量表步骤
            val timePoint = intent.getStringExtra(EXTRA_TIME_POINT)
            if (timePoint != null && timePoint in SurveyTimePoints.ALL) {
                selectedTimePoint = timePoint
                updateTimePointSelection()
                enterIciqStepWithPrefill()
            } else {
                updateTimePointSelection()
                showStep(STEP_TIME_POINT)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, currentStep)
        outState.putString(STATE_TIME_POINT, selectedTimePoint)
        outState.putInt(STATE_PREVIOUS_COUNT, previousVersionCount)
        outState.putInt(STATE_ICIQ_Q1, iciqQ1)
        outState.putInt(STATE_ICIQ_Q2, iciqQ2)
        outState.putInt(STATE_ICIQ_Q3, iciqQ3)
        outState.putStringArrayList(STATE_ICIQ_Q4, ArrayList(iciqQ4))
        outState.putIntArray(STATE_IPSS, ipssAnswers)
        outState.putInt(STATE_QOL, qolScore)
        outState.putInt(STATE_PAD, padCount ?: -1)
        outState.putBoolean(STATE_COMPLICATION, hasComplication)
        outState.putString(STATE_COMPLICATION_NOTE, complicationNote)
        outState.putString(STATE_NOTE, note)
    }

    override fun onSupportNavigateUp(): Boolean {
        // 结果页的数据已经保存，返回时直接退出，避免回退后重复提交
        if (currentStep in STEP_ICIQ..STEP_EXTRA) {
            showStep(currentStep - 1)
            return true
        }
        finish()
        return true
    }

    // ---------------------------------------------------------------- 交互

    private fun setupClickListeners() {
        binding.timepointT0.setOnClickListener { selectTimePoint(SurveyTimePoints.T0) }
        binding.timepointT1.setOnClickListener { selectTimePoint(SurveyTimePoints.T1) }
        binding.timepointT2.setOnClickListener { selectTimePoint(SurveyTimePoints.T2) }
        binding.timepointT3.setOnClickListener { selectTimePoint(SurveyTimePoints.T3) }

        binding.cbComplication.setOnCheckedChangeListener { _, isChecked ->
            binding.layoutComplicationNote.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        binding.btnNext.setOnClickListener {
            if (currentStep == STEP_RESULT) {
                finish()
                return@setOnClickListener
            }
            if (currentStep == STEP_TIME_POINT) {
                enterIciqStepWithPrefill()
                return@setOnClickListener
            }
            if (!validateCurrentStep()) return@setOnClickListener
            if (currentStep == STEP_EXTRA) {
                submitSurvey()
            } else {
                showStep(currentStep + 1)
            }
        }

        binding.btnPrev.setOnClickListener {
            if (currentStep > STEP_TIME_POINT) {
                showStep(currentStep - 1)
            }
        }
    }

    private fun selectTimePoint(timePoint: String) {
        if (selectedTimePoint == timePoint) return
        selectedTimePoint = timePoint
        updateTimePointSelection()
    }

    private fun updateTimePointSelection() {
        val selectedColor = ContextCompat.getColor(this, R.color.primary_light)
        val normalColor = ContextCompat.getColor(this, R.color.white)

        binding.timepointT0.setCardBackgroundColor(if (selectedTimePoint == SurveyTimePoints.T0) selectedColor else normalColor)
        binding.timepointT1.setCardBackgroundColor(if (selectedTimePoint == SurveyTimePoints.T1) selectedColor else normalColor)
        binding.timepointT2.setCardBackgroundColor(if (selectedTimePoint == SurveyTimePoints.T2) selectedColor else normalColor)
        binding.timepointT3.setCardBackgroundColor(if (selectedTimePoint == SurveyTimePoints.T3) selectedColor else normalColor)
    }

    private fun showStep(step: Int) {
        currentStep = step

        binding.stepTimepoint.visibility = View.GONE
        binding.stepIciq.visibility = View.GONE
        binding.stepIpss.visibility = View.GONE
        binding.stepQol.visibility = View.GONE
        binding.stepExtra.visibility = View.GONE
        binding.stepResult.visibility = View.GONE

        binding.btnPrev.visibility = if (step in STEP_ICIQ..STEP_EXTRA) View.VISIBLE else View.GONE
        binding.btnNext.isEnabled = true

        when (step) {
            STEP_TIME_POINT -> {
                binding.stepTimepoint.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.next)
            }
            STEP_ICIQ -> {
                binding.stepIciq.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.next)
            }
            STEP_IPSS -> {
                binding.stepIpss.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.next)
            }
            STEP_QOL -> {
                binding.stepQol.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.next)
            }
            STEP_EXTRA -> {
                binding.stepExtra.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.submit)
            }
            STEP_RESULT -> {
                binding.stepResult.visibility = View.VISIBLE
                binding.btnNext.text = getString(R.string.back_home)
                showResults()
            }
        }

        (binding.root as? View)?.scrollTo(0, 0)
    }

    // ---------------------------------------------------------- 加载既有数据

    /**
     * 进入 ICIQ 步骤前，先用该时间点已存在的记录填充界面。
     * 没有记录则清空上一轮答案，避免把 T0 的答案带进 T1。
     */
    private fun enterIciqStepWithPrefill() {
        // 同一时间点再次进入（例如“上一步→下一步”）时保留当前已填内容
        if (prefilledTimePoint == selectedTimePoint) {
            showStep(STEP_ICIQ)
            return
        }

        binding.btnNext.isEnabled = false
        lifecycleScope.launch {
            val repository = app.surveyRecordRepository
            val latest = runCatching {
                repository.getRecordByTimePoint(userId, selectedTimePoint)
            }.getOrNull()
            previousVersionCount = runCatching {
                repository.countByTimePoint(userId, selectedTimePoint)
            }.getOrDefault(0)

            if (latest == null) {
                clearAnswers()
            } else {
                applyRecord(latest)
            }
            prefilledTimePoint = selectedTimePoint
            binding.btnNext.isEnabled = true
            showStep(STEP_ICIQ)

            if (previousVersionCount > 0) {
                Toast.makeText(
                    this@SurveyActivity,
                    getString(R.string.survey_existing_loaded, previousVersionCount),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun applyRecord(record: SurveyRecord) {
        iciqQ1 = record.iciqQ1 ?: -1
        iciqQ2 = record.iciqQ2 ?: -1
        iciqQ3 = record.iciqQ3 ?: -1
        iciqQ4.clear()
        record.iciqQ4
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.let { iciqQ4.addAll(it) }

        ipssRecordValues(record).forEachIndexed { index, value ->
            ipssAnswers[index] = value ?: -1
        }

        qolScore = record.qolScore ?: -1
        padCount = record.padCount24h
        hasComplication = record.hasComplication == true
        complicationNote = record.complicationNote
        note = record.note

        applyAnswersToViews()
    }

    private fun ipssRecordValues(record: SurveyRecord): List<Int?> = listOf(
        record.ipssQ1, record.ipssQ2, record.ipssQ3, record.ipssQ4,
        record.ipssQ5, record.ipssQ6, record.ipssQ7
    )

    private fun clearAnswers() {
        iciqQ1 = -1
        iciqQ2 = -1
        iciqQ3 = -1
        iciqQ4.clear()
        ipssAnswers.fill(-1)
        qolScore = -1
        padCount = null
        hasComplication = false
        complicationNote = null
        note = null

        allRadioGroups().forEach { it.clearCheck() }
        q4CheckBoxes().forEach { it.isChecked = false }
        binding.etPadCount.setText("")
        binding.cbComplication.isChecked = false
        binding.etComplicationNote.setText("")
        binding.etSurveyNote.setText("")
        binding.layoutComplicationNote.visibility = View.GONE
    }

    private fun applyAnswersToViews() {
        checkIndex(binding.rgIciqQ1, ICIQ_Q1_SCORES.indexOf(iciqQ1))
        checkIndex(binding.rgIciqQ2, ICIQ_Q2_SCORES.indexOf(iciqQ2))
        checkIndex(binding.rgIciqQ3, ICIQ_Q3_SCORES.indexOf(iciqQ3))

        ipssGroups().forEachIndexed { index, group ->
            checkIndex(group, IPSS_SCORES.indexOf(ipssAnswers.getOrElse(index) { -1 }))
        }

        checkIndex(binding.rgQol, QOL_SCORES.indexOf(qolScore))

        q4CheckBoxes().forEach { checkBox ->
            checkBox.isChecked = checkBox.text.toString() in iciqQ4
        }

        binding.etPadCount.setText(padCount?.toString().orEmpty())
        binding.cbComplication.isChecked = hasComplication
        binding.etComplicationNote.setText(complicationNote.orEmpty())
        binding.etSurveyNote.setText(note.orEmpty())
        binding.layoutComplicationNote.visibility = if (hasComplication) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------ 校验与提交

    private fun validateCurrentStep(): Boolean {
        when (currentStep) {
            STEP_ICIQ -> {
                val q1 = selectedIndex(binding.rgIciqQ1)
                val q2 = selectedIndex(binding.rgIciqQ2)
                val q3 = selectedIndex(binding.rgIciqQ3)
                if (q1 < 0 || q2 < 0 || q3 < 0) {
                    return showError(R.string.survey_all_required)
                }
                // Q2 漏尿量按官方计分 0/2/4/6，Q3 影响程度 0-10，保证 ICIQ-SF 总分范围为 0-21
                iciqQ1 = ICIQ_Q1_SCORES[q1]
                iciqQ2 = ICIQ_Q2_SCORES[q2]
                iciqQ3 = ICIQ_Q3_SCORES[q3]
                iciqQ4.clear()
                q4CheckBoxes().filter { it.isChecked }.forEach { iciqQ4.add(it.text.toString()) }
                return true
            }

            STEP_IPSS -> {
                for (index in ipssGroups().indices) {
                    val selected = selectedIndex(ipssGroups()[index])
                    if (selected < 0) {
                        return showError(R.string.survey_all_required)
                    }
                    ipssAnswers[index] = IPSS_SCORES.getOrElse(selected) { 0 }
                }
                return true
            }

            STEP_QOL -> {
                val selected = selectedIndex(binding.rgQol)
                if (selected < 0) {
                    return showError(R.string.survey_all_required)
                }
                qolScore = QOL_SCORES.getOrElse(selected) { 0 }
                return true
            }

            STEP_EXTRA -> {
                val padText = binding.etPadCount.text?.toString()?.trim().orEmpty()
                if (padText.isNotEmpty()) {
                    val parsed = padText.toIntOrNull()
                    if (parsed == null || parsed !in 0..MAX_PAD_COUNT) {
                        return showError(R.string.survey_pad_invalid)
                    }
                    padCount = parsed
                } else {
                    padCount = null
                }
                hasComplication = binding.cbComplication.isChecked
                complicationNote = binding.etComplicationNote.text
                    ?.toString()?.trim()?.ifEmpty { null }
                note = binding.etSurveyNote.text?.toString()?.trim()?.ifEmpty { null }
                return true
            }

            else -> return true
        }
    }

    private fun showError(messageRes: Int): Boolean {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun showResults() {
        val repository = app.surveyRecordRepository
        val iciqTotal = repository.calculateIciqScore(
            iciqQ1.coerceAtLeast(0),
            iciqQ2.coerceAtLeast(0),
            iciqQ3.coerceAtLeast(0)
        )
        val ipssTotal = repository.calculateIpssScore(
            ipssAnswers[0].coerceAtLeast(0),
            ipssAnswers[1].coerceAtLeast(0),
            ipssAnswers[2].coerceAtLeast(0),
            ipssAnswers[3].coerceAtLeast(0),
            ipssAnswers[4].coerceAtLeast(0),
            ipssAnswers[5].coerceAtLeast(0),
            ipssAnswers[6].coerceAtLeast(0)
        )

        binding.tvIciqScore.text = "$iciqTotal 分"
        binding.tvIpssScore.text = "$ipssTotal 分"
        binding.tvQolScore.text = "${qolScore.coerceAtLeast(0)} 分"
        binding.tvIpssSeverity.text = "症状程度：${repository.getIpssSeverity(ipssTotal)}"
    }

    private fun submitSurvey() {
        val repository = app.surveyRecordRepository
        val iciqTotal = repository.calculateIciqScore(iciqQ1, iciqQ2, iciqQ3)
        val ipssTotal = repository.calculateIpssScore(
            ipssAnswers[0], ipssAnswers[1], ipssAnswers[2], ipssAnswers[3],
            ipssAnswers[4], ipssAnswers[5], ipssAnswers[6]
        )

        val record = SurveyRecord(
            userId = userId,
            timePoint = selectedTimePoint,
            surveyDate = System.currentTimeMillis(),
            iciqQ1 = iciqQ1,
            iciqQ2 = iciqQ2,
            iciqQ3 = iciqQ3,
            iciqQ4 = iciqQ4.takeIf { it.isNotEmpty() }?.joinToString(","),
            iciqTotalScore = iciqTotal,
            ipssQ1 = ipssAnswers[0],
            ipssQ2 = ipssAnswers[1],
            ipssQ3 = ipssAnswers[2],
            ipssQ4 = ipssAnswers[3],
            ipssQ5 = ipssAnswers[4],
            ipssQ6 = ipssAnswers[5],
            ipssQ7 = ipssAnswers[6],
            ipssTotalScore = ipssTotal,
            qolScore = qolScore,
            padCount24h = padCount,
            hasComplication = hasComplication,
            complicationNote = complicationNote,
            note = note
        )

        // 该时间点已有历史评估时，先确认再新增版本（不覆盖旧记录）
        if (previousVersionCount > 0) {
            AlertDialog.Builder(this)
                .setTitle(R.string.survey_version_title)
                .setMessage(
                    getString(
                        R.string.survey_version_message,
                        previousVersionCount + 1
                    )
                )
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm) { _, _ -> persistRecord(record) }
                .show()
            return
        }

        persistRecord(record)
    }

    private fun persistRecord(record: SurveyRecord) {
        // 防止重复点击造成重复入库
        binding.btnNext.isEnabled = false
        binding.btnNext.text = getString(R.string.saving)

        lifecycleScope.launch {
            try {
                app.surveyRecordRepository.insert(record)
                previousVersionCount += 1
                Toast.makeText(
                    this@SurveyActivity,
                    R.string.survey_submitted,
                    Toast.LENGTH_SHORT
                ).show()
                showStep(STEP_RESULT)
            } catch (e: Exception) {
                binding.btnNext.isEnabled = true
                binding.btnNext.text = getString(R.string.submit)
                Toast.makeText(
                    this@SurveyActivity,
                    R.string.save_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // -------------------------------------------------------------- 状态恢复

    private fun restoreState(state: Bundle) {
        currentStep = state.getInt(STATE_STEP, STEP_TIME_POINT)
        selectedTimePoint = state.getString(STATE_TIME_POINT) ?: SurveyTimePoints.T0
        previousVersionCount = state.getInt(STATE_PREVIOUS_COUNT, 0)
        iciqQ1 = state.getInt(STATE_ICIQ_Q1, -1)
        iciqQ2 = state.getInt(STATE_ICIQ_Q2, -1)
        iciqQ3 = state.getInt(STATE_ICIQ_Q3, -1)
        iciqQ4.clear()
        state.getStringArrayList(STATE_ICIQ_Q4)?.let { iciqQ4.addAll(it) }
        state.getIntArray(STATE_IPSS)?.let { saved ->
            for (i in ipssAnswers.indices) {
                ipssAnswers[i] = saved.getOrElse(i) { -1 }
            }
        }
        qolScore = state.getInt(STATE_QOL, -1)
        padCount = state.getInt(STATE_PAD, -1).takeIf { it >= 0 }
        hasComplication = state.getBoolean(STATE_COMPLICATION, false)
        complicationNote = state.getString(STATE_COMPLICATION_NOTE)
        note = state.getString(STATE_NOTE)

        // 旋转恢复后视为已载入，避免回退到时间点页再进来时清空答案
        prefilledTimePoint = selectedTimePoint
        applyAnswersToViews()
    }

    // ------------------------------------------------------------------ 工具

    /** 读取 RadioGroup 当前选中项下标；未选中返回 -1 */
    private fun selectedIndex(group: RadioGroup): Int {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is RadioButton && child.isChecked) return index
        }
        return -1
    }

    /** 按下标选中；index 非法时什么也不做 */
    private fun checkIndex(group: RadioGroup, index: Int) {
        if (index in 0 until group.childCount) {
            (group.getChildAt(index) as? RadioButton)?.isChecked = true
        }
    }

    private fun ipssGroups(): List<RadioGroup> = listOf(
        binding.rgIpssQ1, binding.rgIpssQ2, binding.rgIpssQ3, binding.rgIpssQ4,
        binding.rgIpssQ5, binding.rgIpssQ6, binding.rgIpssQ7
    )

    private fun q4CheckBoxes(): List<MaterialCheckBox> = listOf(
        binding.cbQ4Cough, binding.cbQ4Urgency, binding.cbQ4Sleep,
        binding.cbQ4Activity, binding.cbQ4AfterVoid, binding.cbQ4NoReason
    )

    private fun allRadioGroups(): List<RadioGroup> =
        listOf(
            binding.rgIciqQ1, binding.rgIciqQ2, binding.rgIciqQ3, binding.rgQol
        ) + ipssGroups()

    companion object {
        const val EXTRA_TIME_POINT = "extra_time_point"

        private const val STEP_TIME_POINT = 0
        private const val STEP_ICIQ = 1
        private const val STEP_IPSS = 2
        private const val STEP_QOL = 3
        private const val STEP_EXTRA = 4
        private const val STEP_RESULT = 5

        private const val IPSS_QUESTION_COUNT = 7
        private const val MAX_PAD_COUNT = 50

        private val ICIQ_Q1_SCORES = intArrayOf(0, 1, 2, 3, 4, 5)
        private val ICIQ_Q2_SCORES = intArrayOf(0, 2, 4, 6)
        private val ICIQ_Q3_SCORES = intArrayOf(0, 2, 4, 6, 8, 10)
        private val IPSS_SCORES = intArrayOf(0, 1, 2, 3, 4, 5)
        private val QOL_SCORES = intArrayOf(0, 1, 2, 3, 4, 5, 6)

        private const val STATE_STEP = "state_step"
        private const val STATE_TIME_POINT = "state_time_point"
        private const val STATE_PREVIOUS_COUNT = "state_previous_count"
        private const val STATE_ICIQ_Q1 = "state_iciq_q1"
        private const val STATE_ICIQ_Q2 = "state_iciq_q2"
        private const val STATE_ICIQ_Q3 = "state_iciq_q3"
        private const val STATE_ICIQ_Q4 = "state_iciq_q4"
        private const val STATE_IPSS = "state_ipss"
        private const val STATE_QOL = "state_qol"
        private const val STATE_PAD = "state_pad"
        private const val STATE_COMPLICATION = "state_complication"
        private const val STATE_COMPLICATION_NOTE = "state_complication_note"
        private const val STATE_NOTE = "state_note"

        /** 供提醒通知跳转使用 */
        fun newIntent(context: Context, timePoint: String? = null): Intent =
            Intent(context, SurveyActivity::class.java).apply {
                if (timePoint != null) putExtra(EXTRA_TIME_POINT, timePoint)
            }
    }
}
