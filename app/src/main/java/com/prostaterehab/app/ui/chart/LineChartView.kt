package com.prostaterehab.app.ui.chart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.prostaterehab.app.R

class LineChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var labels: List<String> = emptyList()
    private var values: List<Float> = emptyList()
    private var maxValue = 0f

    // 字号/间距/线宽一律按 sp、dp 换算：Canvas 的单位是 px，
    // 直接写 24f 在 xxhdpi 上只有约 8sp，适老用户看不清。
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private val lineColor = ContextCompat.getColor(context, R.color.primary)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        strokeWidth = dp(2.5f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(50, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor))
        style = Paint.Style.FILL
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.FILL
    }
    private val pointStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.white)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_secondary)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_primary)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.divider)
        strokeWidth = dp(0.5f)
    }

    fun setData(labels: List<String>, values: List<Float>) {
        this.labels = labels
        this.values = values
        val max = values.maxOrNull() ?: 0f
        this.maxValue = if (max > 0f) max + 1f else 5f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val padLeft = dp(40f)
        val padRight = dp(16f)
        val padTop = dp(28f)
        val padBottom = dp(36f)
        val chartW = w - padLeft - padRight
        val chartH = h - padTop - padBottom
        if (chartW <= 0f || chartH <= 0f) return

        val axisPaint = labelPaint.apply { textAlign = Paint.Align.RIGHT }
        val steps = 4
        for (i in 0..steps) {
            val y = padTop + chartH * i / steps
            canvas.drawLine(padLeft, y, w - padRight, y, gridPaint)
            // 只标注整数刻度：maxValue 较小时（如 2）按 4 等分会出现 1.5、0.5，
            // 四舍五入后会重复成“2,1,1,0”，反而让人误读
            val axisValue = maxValue * (steps - i) / steps
            if (axisValue == axisValue.toInt().toFloat()) {
                canvas.drawText(
                    axisValue.toInt().toString(),
                    padLeft - dp(6f),
                    y + sp(4f),
                    axisPaint
                )
            }
        }
        labelPaint.textAlign = Paint.Align.CENTER

        val stepX = if (labels.size > 1) chartW / (labels.size - 1) else chartW

        val path = Path()
        val fillPath = Path()
        for (i in values.indices) {
            val x = padLeft + i * stepX
            val y = padTop + chartH * (1 - values[i] / maxValue)
            if (i == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, padTop + chartH)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(padLeft + (values.size - 1) * stepX, padTop + chartH)
        fillPath.close()
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(path, linePaint)

        val pointRadius = dp(4f)
        for (i in values.indices) {
            val x = padLeft + i * stepX
            val y = padTop + chartH * (1 - values[i] / maxValue)
            canvas.drawCircle(x, y, pointRadius, pointPaint)
            canvas.drawCircle(x, y, pointRadius, pointStrokePaint)

            canvas.drawText(values[i].toInt().toString(), x, y - dp(8f), valuePaint)

            if (i < labels.size) {
                val labelY = padTop + chartH + sp(14f)
                // 点多的时候只画首、中、末，避免标签重叠
                if (i == 0 || i == labels.size - 1 || i == labels.size / 2) {
                    canvas.drawText(labels[i], x, labelY, labelPaint)
                }
            }
        }
    }
}
