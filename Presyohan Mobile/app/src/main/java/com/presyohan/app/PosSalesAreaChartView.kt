package com.presyohan.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * Lightweight Presyohan-themed intraday area line chart for POS Home.
 * Draws subtle vertical grid lines, a warm orange filled area under today's sales curve,
 * and a crisp Presyohan Teal line + baseline from 12:00 am to now.
 */
class PosSalesAreaChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E5E7EB")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFB56B")
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.presyo_teal)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.presyo_teal)
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }

    private val fillPath = Path()
    private val strokePath = Path()

    private var hourlyAmounts: List<Double> = List(13) { 0.0 }

    fun setHourlyData(buckets: List<PosHourlySaleBucket>) {
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val maxBucketHour = buckets.maxOfOrNull { it.hour } ?: 0
        val endHour = maxOf(nowHour, maxBucketHour, 6).coerceAtMost(23)

        val byHour = buckets.associateBy { it.hour }
        val points = MutableList(endHour + 1) { hour ->
            (byHour[hour]?.amount ?: 0.0).coerceAtLeast(0.0)
        }
        hourlyAmounts = points
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val left = paddingLeft + 2f * density
        val right = width - paddingRight - 2f * density
        val top = paddingTop + 8f * density
        val bottom = height - paddingBottom - 3f * density

        val chartWidth = (right - left).coerceAtLeast(1f)
        val chartHeight = (bottom - top).coerceAtLeast(1f)

        // 1. Subtle vertical grid lines (12 evenly spaced guides)
        val gridIntervals = 11
        for (i in 0..gridIntervals) {
            val x = left + (chartWidth * i / gridIntervals)
            canvas.drawLine(x, top, x, bottom, gridPaint)
        }

        val values = hourlyAmounts
        val maxVal = values.maxOrNull() ?: 0.0

        // 2. If no sales yet today, draw a clean flat teal baseline
        if (values.size < 2 || maxVal <= 0.0) {
            canvas.drawLine(left, bottom, right, bottom, baselinePaint)
            return
        }

        val stepX = chartWidth / (values.size - 1).coerceAtLeast(1)
        val usableHeight = chartHeight * 0.88f

        fillPath.reset()
        strokePath.reset()

        fillPath.moveTo(left, bottom)
        values.forEachIndexed { idx, value ->
            val x = left + idx * stepX
            val normalized = (value / maxVal).toFloat().coerceIn(0f, 1f)
            val y = bottom - (normalized * usableHeight)

            if (idx == 0) {
                strokePath.moveTo(x, y)
            } else {
                strokePath.lineTo(x, y)
            }
            fillPath.lineTo(x, y)
        }
        fillPath.lineTo(right, bottom)
        fillPath.close()

        // 3. Draw warm orange area fill, teal baseline, and crisp teal stroke
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawLine(left, bottom, right, bottom, baselinePaint)
        canvas.drawPath(strokePath, linePaint)
    }
}
