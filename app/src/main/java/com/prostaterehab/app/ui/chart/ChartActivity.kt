package com.prostaterehab.app.ui.chart

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.tabs.TabLayout
import com.prostaterehab.app.ProstateRehabApp
import com.prostaterehab.app.R
import com.prostaterehab.app.databinding.ActivityChartBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ChartActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChartBinding
    private lateinit var app: ProstateRehabApp
    private var userId: Long = -1

    /** 热力图当前月份；始终归一化为该月 1 号，避免月末 add(MONTH) 被钳位而漂移 */
    private val heatmapCalendar = Calendar.getInstance()
    private var chartMode = 0 // 0=周, 1=月

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChartBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as ProstateRehabApp
        userId = app.getCurrentUserId()
        if (userId == -1L) {
            Toast.makeText(this, R.string.login_required, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.chart_title)

        heatmapCalendar.set(Calendar.DAY_OF_MONTH, 1)

        setupTabs()
        setupClickListeners()
        loadHeatmap()
        loadLineChart()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupTabs() {
        binding.tabChartRange.addTab(binding.tabChartRange.newTab().setText(getString(R.string.chart_weekly)))
        binding.tabChartRange.addTab(binding.tabChartRange.newTab().setText(getString(R.string.chart_monthly)))

        binding.tabChartRange.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                chartMode = tab?.position ?: 0
                loadLineChart()
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
    }

    private fun setupClickListeners() {
        binding.btnPrevMonth.setOnClickListener {
            heatmapCalendar.add(Calendar.MONTH, -1)
            loadHeatmap()
        }
        binding.btnNextMonth.setOnClickListener {
            heatmapCalendar.add(Calendar.MONTH, 1)
            loadHeatmap()
        }
    }

    private fun loadHeatmap() {
        val monthFormat = SimpleDateFormat("yyyy年MM月", Locale.CHINA)
        binding.tvHeatmapMonth.text = monthFormat.format(heatmapCalendar.time)

        val year = heatmapCalendar.get(Calendar.YEAR)
        val month = heatmapCalendar.get(Calendar.MONTH)

        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val monthStartCal = Calendar.getInstance().apply {
                    clear()
                    set(year, month, 1, 0, 0, 0)
                }
                val monthStart = monthStartCal.timeInMillis
                val daysInMonth = monthStartCal.getActualMaximum(Calendar.DAY_OF_MONTH)

                // 下月 1 号 00:00，独立 Calendar，避免影响 monthStartCal
                val monthEndCal = (monthStartCal.clone() as Calendar).apply {
                    add(Calendar.MONTH, 1)
                }
                val monthEnd = monthEndCal.timeInMillis

                val records = app.urinationRecordRepository
                    .getRecordsByDateRange(userId, monthStart, monthEnd)

                val dayScores = HashMap<Int, Int>()
                for (record in records) {
                    val dayCal = Calendar.getInstance().apply { timeInMillis = record.recordTime }
                    val day = dayCal.get(Calendar.DAY_OF_MONTH)
                    var score = 0
                    if (record.hasLeakage) score += record.leakageSeverity ?: 1
                    if (record.hasUrgency) score += record.urgencySeverity ?: 1
                    if (record.hasPain) score += record.painSeverity ?: 1
                    if (record.hasWeakStream) score += record.weakStreamSeverity ?: 1
                    if (record.hasIntermittent) score += record.intermittentSeverity ?: 1
                    if (record.hasNocturia) score += record.nocturiaSeverity ?: 1
                    dayScores[day] = (dayScores[day] ?: 0) + score
                }

                // 本月 1 号是星期几（周日=0），用于首行留白。
                // 之前这里复用了已被推进到“下月 1 号”的 Calendar，导致整月错位。
                val firstDayOfWeek = monthStartCal.get(Calendar.DAY_OF_WEEK) - 1

                val dataList = mutableListOf<HeatMapView.DayData>()
                for (i in 0 until firstDayOfWeek) {
                    dataList.add(HeatMapView.DayData(0, 0, false))
                }
                for (day in 1..daysInMonth) {
                    dataList.add(HeatMapView.DayData(day, dayScores[day] ?: 0, true))
                }
                while (dataList.size % 7 != 0) {
                    dataList.add(HeatMapView.DayData(0, 0, false))
                }

                val maxScore = dayScores.values.maxOrNull() ?: 0
                Pair(dataList, maxScore)
            }

            binding.heatmapView.setData(data.first, data.second)
        }
    }

    private fun loadLineChart() {
        val mode = chartMode
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val dayCount = if (mode == 0) WEEK_DAYS else MONTH_DAYS
                val dayFormat = SimpleDateFormat(if (mode == 0) "MM/dd" else "d", Locale.CHINA)
                val labels = mutableListOf<String>()
                val values = mutableListOf<Float>()

                // 从 N 天前开始，逐日推进；dayStart 必须在推进之前取，且不要再回退，
                // 否则每次循环都回到同一天（历史 bug：整条折线是同一个点的重复）。
                cal.add(Calendar.DAY_OF_YEAR, -(dayCount - 1))
                for (i in 0 until dayCount) {
                    val dayStart = cal.timeInMillis
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    val dayEnd = cal.timeInMillis

                    val count = app.urinationRecordRepository
                        .getDailyCount(userId, dayStart, dayEnd)
                    labels.add(dayFormat.format(Date(dayStart)))
                    values.add(count.toFloat())
                }

                val total = values.sum().toInt()
                val avg = String.format(Locale.CHINA, "%.1f", total.toDouble() / dayCount)
                val summary = if (mode == 0) {
                    "本周共排尿${total}次，日均${avg}次"
                } else {
                    "近30天共排尿${total}次，日均${avg}次"
                }
                Triple(labels, values, summary)
            }

            binding.tvLineTitle.text =
                getString(if (mode == 0) R.string.chart_line_weekly_title else R.string.chart_line_monthly_title)
            binding.lineChartView.setData(data.first, data.second)
            binding.tvLineSummary.text = data.third
        }
    }

    private companion object {
        const val WEEK_DAYS = 7
        const val MONTH_DAYS = 30
    }
}
