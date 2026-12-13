package com.presyohan.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max

/**
 * Shared interactive vertical bar graph for POS Home (Day 3-hour blocks) and
 * Transactions (Day 3-hour blocks AND Month daily bars Day 1..28/30/31 with clean no-label axis).
 *
 * Supports both single tap and smooth horizontal finger scrub across bars.
 * Palette (Presyohan Theme strictly - no red, no black):
 * - Default filled bar: Presyohan Teal (#219EBC)
 * - Selected bar: Presyohan Orange (#FB8500)
 * - Empty track & guide lines: Soft Slate (#E2E8F0)
 */
class PosSalesBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private var bars: List<PosChartBar> = emptyList()
    private var showBottomLabels: Boolean = true
    private var selectedIndex: Int = -1

    var onBarSelected: ((PosChartBar?) -> Unit)? = null
    var onBucketSelected: ((PosThreeHourBucket?) -> Unit)? = null

    private var lastThreeHourBuckets: List<PosThreeHourBucket> = PosRepository.emptyThreeHourBuckets()

    private val shortHourLabels = arrayOf(
        "12-3a", "3-6a", "6-9a", "9-12p",
        "12-3p", "3-6p", "6-9p", "9-12a"
    )

    private val fullHourRangeLabels = arrayOf(
        "12:00 AM - 3:00 AM",
        "3:00 AM - 6:00 AM",
        "6:00 AM - 9:00 AM",
        "9:00 AM - 12:00 PM",
        "12:00 PM - 3:00 PM",
        "3:00 PM - 6:00 PM",
        "6:00 PM - 9:00 PM",
        "9:00 PM - 12:00 AM"
    )

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }

    private val emptyTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        style = Paint.Style.FILL
    }

    private val defaultBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#219EBC")
        style = Paint.Style.FILL
    }

    private val selectedBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB8500")
        style = Paint.Style.FILL
    }

    private val selectedBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF5DA")
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 9.5f * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }

    private val selectedLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#023047")
        textSize = 9.5f * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val barRect = RectF()
    private val slotHighlightRect = RectF()

    init {
        setBuckets(PosRepository.emptyThreeHourBuckets(), autoSelectPeak = false)
    }

    fun setBuckets(newBuckets: List<PosThreeHourBucket>, autoSelectPeak: Boolean = true) {
        val byIndex = newBuckets.associateBy { it.blockIndex.coerceIn(0, 7) }
        lastThreeHourBuckets = (0..7).map { idx ->
            byIndex[idx] ?: PosThreeHourBucket(
                blockIndex = idx,
                startHour = idx * 3,
                endHour = (idx + 1) * 3,
                amount = 0.0,
                orders = 0
            )
        }
        val mapped = lastThreeHourBuckets.map { b ->
            PosChartBar(
                shortLabel = shortHourLabels[b.blockIndex],
                fullLabel = fullHourRangeLabels[b.blockIndex],
                amount = b.amount,
                orders = b.orders,
                tag = b.blockIndex.toString()
            )
        }
        setChartBars(mapped, showLabels = true, autoSelectPeak = autoSelectPeak)
    }

    fun setChartBars(
        newBars: List<PosChartBar>,
        showLabels: Boolean,
        autoSelectPeak: Boolean = true
    ) {
        bars = newBars
        showBottomLabels = showLabels

        if (bars.isEmpty()) {
            selectedIndex = -1
        } else if (autoSelectPeak) {
            var bestIdx = -1
            var bestAmt = 0.0
            bars.forEachIndexed { idx, bar ->
                if (bar.amount > bestAmt) {
                    bestAmt = bar.amount
                    bestIdx = idx
                }
            }
            selectedIndex = bestIdx
        } else if (selectedIndex !in bars.indices) {
            selectedIndex = -1
        }

        invalidate()
        notifySelectionChanged()
    }

    fun getSelectedBar(): PosChartBar? = bars.getOrNull(selectedIndex)

    fun getSelectedBucket(): PosThreeHourBucket? =
        if (showBottomLabels && bars.size == 8) lastThreeHourBuckets.getOrNull(selectedIndex) else null

    fun formatBarSummary(bar: PosChartBar?): String {
        if (bar == null) return "Tap any bar to view sales"
        val orderWord = if (bar.orders == 1) "order" else "orders"
        return "${bar.fullLabel}  |  ${PosRepository.formatPeso(bar.amount)} (${bar.orders} $orderWord)"
    }

    fun formatBucketSummary(bucket: PosThreeHourBucket?): String {
        if (bucket == null) return "Tap any bar to view sales"
        val range = fullHourRangeLabels.getOrElse(bucket.blockIndex.coerceIn(0, 7)) { "" }
        val orderWord = if (bucket.orders == 1) "order" else "orders"
        return "$range  |  ${PosRepository.formatPeso(bucket.amount)} (${bucket.orders} $orderWord)"
    }

    private fun notifySelectionChanged() {
        onBarSelected?.invoke(getSelectedBar())
        if (showBottomLabels && bars.size == 8) {
            onBucketSelected?.invoke(getSelectedBucket())
        }
    }

    private fun selectIndexFromX(touchX: Float) {
        if (bars.isEmpty()) return
        val contentLeft = paddingLeft.toFloat() + (4f * density)
        val contentRight = width.toFloat() - paddingRight.toFloat() - (4f * density)
        val chartW = (contentRight - contentLeft).coerceAtLeast(1f)
        val relX = (touchX - contentLeft).coerceIn(0f, chartW - 0.01f)
        val idx = ((relX / chartW) * bars.size.toFloat()).toInt().coerceIn(0, bars.lastIndex)
        if (idx != selectedIndex) {
            selectedIndex = idx
            invalidate()
            notifySelectionChanged()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                selectIndexFromX(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                selectIndexFromX(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                selectIndexFromX(event.x)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || bars.isEmpty()) return

        val padLeft = paddingLeft.toFloat() + (4f * density)
        val padRight = paddingRight.toFloat() + (4f * density)
        val padTop = paddingTop.toFloat() + (8f * density)
        val labelSpace = if (showBottomLabels) 20f * density else 6f * density
        val chartBottom = (h - paddingBottom.toFloat() - labelSpace).coerceAtLeast(padTop + 24f * density)
        val chartHeight = (chartBottom - padTop).coerceAtLeast(1f)
        val chartWidth = (w - padLeft - padRight).coerceAtLeast(1f)

        val guideSteps = 3
        for (i in 0 until guideSteps) {
            val y = padTop + (chartHeight * i / guideSteps.toFloat())
            canvas.drawLine(padLeft, y, padLeft + chartWidth, y, gridPaint)
        }
        canvas.drawLine(padLeft, chartBottom, padLeft + chartWidth, chartBottom, baselinePaint)

        val count = bars.size
        val maxVal = max(bars.maxOfOrNull { it.amount } ?: 0.0, 1.0)
        val slotWidth = chartWidth / count.toFloat()

        val barWidth = if (count <= 10) {
            (slotWidth * 0.54f).coerceAtMost(28f * density).coerceAtLeast(10f * density)
        } else {
            (slotWidth * 0.66f).coerceAtMost(10f * density).coerceAtLeast(3.5f * density)
        }

        val cornerR = (if (count <= 10) 5f * density else 2.5f * density).coerceAtMost(barWidth / 2f)
        val minFilledBarH = 7f * density
        val emptyStubH = if (count <= 10) 5f * density else 3.5f * density
        val labelY = chartBottom + (14f * density)

        for (i in 0 until count) {
            val bar = bars[i]
            val slotLeft = padLeft + i * slotWidth
            val centerX = slotLeft + slotWidth / 2f
            val isSelected = (i == selectedIndex)

            if (isSelected) {
                val inset = if (count <= 10) 2f * density else 0.5f * density
                slotHighlightRect.set(
                    slotLeft + inset,
                    padTop - (4f * density),
                    slotLeft + slotWidth - inset,
                    if (showBottomLabels) h - paddingBottom.toFloat() else chartBottom + (2f * density)
                )
                canvas.drawRoundRect(
                    slotHighlightRect,
                    if (count <= 10) 8f * density else 3f * density,
                    if (count <= 10) 8f * density else 3f * density,
                    selectedBgPaint
                )
            }

            val barLeft = centerX - barWidth / 2f
            val barRight = centerX + barWidth / 2f

            if (bar.amount > 0.0) {
                val ratio = (bar.amount / maxVal).toFloat().coerceIn(0f, 1f)
                val barH = max(ratio * (chartHeight - 4f * density), minFilledBarH)
                val barTop = (chartBottom - barH).coerceAtLeast(padTop)
                barRect.set(barLeft, barTop, barRight, chartBottom)
                canvas.drawRoundRect(barRect, cornerR, cornerR, if (isSelected) selectedBarPaint else defaultBarPaint)
            } else {
                val barTop = chartBottom - emptyStubH
                barRect.set(barLeft, barTop, barRight, chartBottom)
                canvas.drawRoundRect(
                    barRect,
                    cornerR / 2f,
                    cornerR / 2f,
                    if (isSelected) selectedBarPaint else emptyTrackPaint
                )
            }

            if (showBottomLabels && bar.shortLabel.isNotBlank()) {
                canvas.drawText(
                    bar.shortLabel,
                    centerX,
                    labelY,
                    if (isSelected) selectedLabelPaint else labelPaint
                )
            }
        }
    }
}
