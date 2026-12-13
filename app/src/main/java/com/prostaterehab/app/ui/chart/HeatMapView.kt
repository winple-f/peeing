package com.prostaterehab.app.ui.chart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.prostaterehab.app.R

class HeatMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class DayData(
        val day: Int,
        val score: Int,
        val inMonth: Boolean
    )

    private var dayDataList: List<DayData> = emptyList()
    private var maxScore = 0

    // 注意：Paint 的字号单位是 px，直接写 28f 在 xxhdpi 上只有约 9sp，
    // 与“适老化”要求相悖，这里统一按 sp/dp 换算。
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(16f)
        textAlign = Paint.Align.CENTER
    }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(13f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_secondary)
    }
    private val rect = RectF()
    private val weekdays = arrayOf("日", "一", "二", "三", "四", "五", "六")

    private val padding = dp(16f)
    private val headerHeight = dp(24f)

    // 按基线居中所需的偏移，避免硬编码 +10f 在不同字号下偏移
    private fun baselineCentered(top: Float, bottom: Float, paint: Paint): Float {
        val metrics = paint.fontMetrics
        return (top + bottom) / 2f - (metrics.ascent + metrics.descent) / 2f
    }

    fun setData(data: List<DayData>, max: Int) {
        dayDataList = data
        maxScore = max
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        val availableW = w - padding * 2
        val availableH = h - headerHeight - padding * 2
        if (availableW <= 0f || availableH <= 0f) return

        val rows = ((dayDataList.size + 6) / 7).coerceAtLeast(1)
        val cellSize = Math.min(availableW / 7f, availableH / rows)
        val startX = (w - cellSize * 7) / 2
        val startY = padding + headerHeight

        for (i in weekdays.indices) {
            val cx = startX + cellSize * i + cellSize / 2
            canvas.drawText(weekdays[i], cx, padding + sp(13f), headerPaint)
        }

        val emptyColor = ContextCompat.getColor(context, R.color.divider)
        val filledBaseColor = ContextCompat.getColor(context, R.color.accent)
        val filledTextDark = ContextCompat.getColor(context, R.color.text_primary)
        val filledTextLight = ContextCompat.getColor(context, R.color.white)
        val emptyTextColor = ContextCompat.getColor(context, R.color.text_hint)

        for (index in dayDataList.indices) {
            val row = index / 7
            val col = index % 7
            val left = startX + col * cellSize + dp(2f)
            val top = startY + row * cellSize + dp(2f)
            val right = left + cellSize - dp(4f)
            val bottom = top + cellSize - dp(4f)

            val dayData = dayDataList[index]
            if (!dayData.inMonth) continue

            rect.set(left, top, right, bottom)

            if (dayData.score > 0 && maxScore > 0) {
                val ratio = dayData.score.toFloat() / maxScore.toFloat()
                val alpha = (60 + ratio * 195).toInt().coerceIn(0, 255)
                cellPaint.color = Color.argb(
                    alpha,
                    Color.red(filledBaseColor),
                    Color.green(filledBaseColor),
                    Color.blue(filledBaseColor)
                )
                canvas.drawRoundRect(rect, dp(6f), dp(6f), cellPaint)
                textPaint.color = if (ratio > 0.5f) filledTextLight else filledTextDark
            } else {
                cellPaint.color = emptyColor
                canvas.drawRoundRect(rect, dp(6f), dp(6f), cellPaint)
                textPaint.color = emptyTextColor
            }

            canvas.drawText(
                dayData.day.toString(),
                left + (right - left) / 2,
                baselineCentered(top, bottom, textPaint),
                textPaint
            )
        }
    }
}
