package com.presyohan.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Custom Presyohan-themed Calendar Day Picker & Month Grid Picker.
 * Replaces default Android DatePickerDialog with authentic Presyohan Orange / Teal / DarkBlue styling.
 */
object PosDatePickerDialogHelper {

    private val monthNamesShort = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun showDayPicker(
        context: Context,
        initialDate: Calendar,
        onDateSelected: (year: Int, monthZeroBased: Int, dayOfMonth: Int) -> Unit
    ) {
        val dialog = createBaseDialog(context)
        val view = dialog.findViewById<View>(android.R.id.content)
        val tvTitle = dialog.findViewById<TextView>(R.id.tvPickerDialogTitle)
        val btnQuickToday = dialog.findViewById<TextView>(R.id.btnPickerQuickToday)
        val btnClose = dialog.findViewById<ImageView>(R.id.btnCloseDatePicker)
        val btnPrev = dialog.findViewById<ImageView>(R.id.btnPickerPrevPeriod)
        val btnNext = dialog.findViewById<ImageView>(R.id.btnPickerNextPeriod)
        val tvPeriod = dialog.findViewById<TextView>(R.id.tvPickerPeriodLabel)
        val layoutWeekdays = dialog.findViewById<View>(R.id.layoutPickerWeekdays)
        val grid = dialog.findViewById<LinearLayout>(R.id.llPickerGridContainer)
        val btnCancel = dialog.findViewById<AppCompatButton>(R.id.btnCancelDatePicker)
        val btnApply = dialog.findViewById<AppCompatButton>(R.id.btnApplyDatePicker)

        tvTitle.text = "Select Date"
        btnQuickToday.text = "Today"
        layoutWeekdays.visibility = View.VISIBLE

        val today = Calendar.getInstance()
        val displayMonth = (initialDate.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        var pickedYear = initialDate.get(Calendar.YEAR)
        var pickedMonth = initialDate.get(Calendar.MONTH)
        var pickedDay = initialDate.get(Calendar.DAY_OF_MONTH)

        val dp = context.resources.displayMetrics.density
        val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.US)

        fun isFutureDay(y: Int, m: Int, d: Int): Boolean {
            val ty = today.get(Calendar.YEAR)
            val tm = today.get(Calendar.MONTH)
            val td = today.get(Calendar.DAY_OF_MONTH)
            return y > ty || (y == ty && m > tm) || (y == ty && m == tm && d > td)
        }

        fun isFutureMonth(y: Int, m: Int): Boolean {
            val ty = today.get(Calendar.YEAR)
            val tm = today.get(Calendar.MONTH)
            return y > ty || (y == ty && m > tm)
        }

        fun renderCalendar() {
            val curYear = displayMonth.get(Calendar.YEAR)
            val curMonth = displayMonth.get(Calendar.MONTH)
            tvPeriod.text = monthFmt.format(displayMonth.time)

            val nextCal = (displayMonth.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            val canGoNext = !isFutureMonth(nextCal.get(Calendar.YEAR), nextCal.get(Calendar.MONTH))
            btnNext.isEnabled = canGoNext
            btnNext.alpha = if (canGoNext) 1.0f else 0.3f

            grid.removeAllViews()

            val firstDow = displayMonth.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0..6
            val daysInMonth = displayMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
            val totalCells = ((firstDow + daysInMonth + 6) / 7) * 7
            val rowCount = totalCells / 7

            val ty = today.get(Calendar.YEAR)
            val tm = today.get(Calendar.MONTH)
            val td = today.get(Calendar.DAY_OF_MONTH)

            for (r in 0 until rowCount) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (3 * dp).toInt() }
                }

                for (c in 0 until 7) {
                    val cellIdx = r * 7 + c
                    val dayNum = cellIdx - firstDow + 1

                    val cell = TextView(context).apply {
                        gravity = Gravity.CENTER
                        textSize = 13f
                        layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 1f).apply {
                            marginStart = (2 * dp).toInt()
                            marginEnd = (2 * dp).toInt()
                        }
                    }

                    if (dayNum in 1..daysInMonth) {
                        cell.text = dayNum.toString()
                        val future = isFutureDay(curYear, curMonth, dayNum)
                        val isSelected = (curYear == pickedYear && curMonth == pickedMonth && dayNum == pickedDay)
                        val isToday = (curYear == ty && curMonth == tm && dayNum == td)

                        when {
                            isSelected -> {
                                cell.setTextColor(Color.WHITE)
                                cell.setTypeface(null, Typeface.BOLD)
                                cell.background = circleDrawable(Color.parseColor("#FB8500"), null, dp)
                            }
                            future -> {
                                cell.setTextColor(Color.parseColor("#CBD5E1"))
                                cell.setTypeface(null, Typeface.NORMAL)
                                cell.background = null
                            }
                            isToday -> {
                                cell.setTextColor(Color.parseColor("#023047"))
                                cell.setTypeface(null, Typeface.BOLD)
                                cell.background = circleDrawable(
                                    Color.parseColor("#FFF5DA"),
                                    Color.parseColor("#FFB703"),
                                    dp
                                )
                            }
                            else -> {
                                cell.setTextColor(Color.parseColor("#023047"))
                                cell.setTypeface(null, Typeface.NORMAL)
                                cell.background = null
                            }
                        }

                        if (!future) {
                            cell.setOnClickListener {
                                pickedYear = curYear
                                pickedMonth = curMonth
                                pickedDay = dayNum
                                renderCalendar()
                            }
                        }
                    } else {
                        cell.text = ""
                    }
                    row.addView(cell)
                }
                grid.addView(row)
            }
        }

        btnPrev.setOnClickListener {
            displayMonth.add(Calendar.MONTH, -1)
            renderCalendar()
        }
        btnNext.setOnClickListener {
            val nextCal = (displayMonth.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            if (!isFutureMonth(nextCal.get(Calendar.YEAR), nextCal.get(Calendar.MONTH))) {
                displayMonth.add(Calendar.MONTH, 1)
                renderCalendar()
            }
        }
        btnQuickToday.setOnClickListener {
            pickedYear = today.get(Calendar.YEAR)
            pickedMonth = today.get(Calendar.MONTH)
            pickedDay = today.get(Calendar.DAY_OF_MONTH)
            displayMonth.set(pickedYear, pickedMonth, 1)
            renderCalendar()
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnApply.setOnClickListener {
            dialog.dismiss()
            onDateSelected(pickedYear, pickedMonth, pickedDay)
        }

        view.visibility = View.VISIBLE
        renderCalendar()
        dialog.show()
    }

    fun showMonthPicker(
        context: Context,
        initialYear: Int,
        initialMonthZeroBased: Int,
        onMonthSelected: (year: Int, monthZeroBased: Int) -> Unit
    ) {
        val dialog = createBaseDialog(context)
        val tvTitle = dialog.findViewById<TextView>(R.id.tvPickerDialogTitle)
        val btnQuickToday = dialog.findViewById<TextView>(R.id.btnPickerQuickToday)
        val btnClose = dialog.findViewById<ImageView>(R.id.btnCloseDatePicker)
        val btnPrev = dialog.findViewById<ImageView>(R.id.btnPickerPrevPeriod)
        val btnNext = dialog.findViewById<ImageView>(R.id.btnPickerNextPeriod)
        val tvPeriod = dialog.findViewById<TextView>(R.id.tvPickerPeriodLabel)
        val layoutWeekdays = dialog.findViewById<View>(R.id.layoutPickerWeekdays)
        val grid = dialog.findViewById<LinearLayout>(R.id.llPickerGridContainer)
        val btnCancel = dialog.findViewById<AppCompatButton>(R.id.btnCancelDatePicker)
        val btnApply = dialog.findViewById<AppCompatButton>(R.id.btnApplyDatePicker)

        tvTitle.text = "Select Month"
        btnQuickToday.text = "This Month"
        layoutWeekdays.visibility = View.GONE

        val today = Calendar.getInstance()
        val curTodayYear = today.get(Calendar.YEAR)
        val curTodayMonth = today.get(Calendar.MONTH)

        var displayYear = initialYear
        var pickedYear = initialYear
        var pickedMonth = initialMonthZeroBased
        val dp = context.resources.displayMetrics.density

        fun renderMonths() {
            tvPeriod.text = displayYear.toString()
            val canGoNextYear = displayYear < curTodayYear
            btnNext.isEnabled = canGoNextYear
            btnNext.alpha = if (canGoNextYear) 1.0f else 0.3f

            grid.removeAllViews()

            for (r in 0 until 4) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (8 * dp).toInt() }
                }

                for (c in 0 until 3) {
                    val mIdx = r * 3 + c
                    val future = (displayYear > curTodayYear) || (displayYear == curTodayYear && mIdx > curTodayMonth)
                    val isSelected = (displayYear == pickedYear && mIdx == pickedMonth)
                    val isThisMonth = (displayYear == curTodayYear && mIdx == curTodayMonth)

                    val pill = TextView(context).apply {
                        text = monthNamesShort[mIdx]
                        gravity = Gravity.CENTER
                        textSize = 13.5f
                        layoutParams = LinearLayout.LayoutParams(0, (42 * dp).toInt(), 1f).apply {
                            marginStart = (4 * dp).toInt()
                            marginEnd = (4 * dp).toInt()
                        }
                        when {
                            isSelected -> {
                                setTextColor(Color.WHITE)
                                setTypeface(null, Typeface.BOLD)
                                setBackgroundResource(R.drawable.bg_pos_pill_active)
                            }
                            future -> {
                                setTextColor(Color.parseColor("#CBD5E1"))
                                setTypeface(null, Typeface.NORMAL)
                                setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                            }
                            isThisMonth -> {
                                setTextColor(Color.parseColor("#023047"))
                                setTypeface(null, Typeface.BOLD)
                                setBackgroundResource(R.drawable.bg_pos_notice_cream)
                            }
                            else -> {
                                setTextColor(Color.parseColor("#023047"))
                                setTypeface(null, Typeface.BOLD)
                                setBackgroundResource(R.drawable.bg_pos_product_card)
                            }
                        }

                        if (!future) {
                            setOnClickListener {
                                pickedYear = displayYear
                                pickedMonth = mIdx
                                renderMonths()
                            }
                        }
                    }
                    row.addView(pill)
                }
                grid.addView(row)
            }
        }

        btnPrev.setOnClickListener {
            displayYear -= 1
            renderMonths()
        }
        btnNext.setOnClickListener {
            if (displayYear < curTodayYear) {
                displayYear += 1
                renderMonths()
            }
        }
        btnQuickToday.setOnClickListener {
            displayYear = curTodayYear
            pickedYear = curTodayYear
            pickedMonth = curTodayMonth
            renderMonths()
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnApply.setOnClickListener {
            dialog.dismiss()
            onMonthSelected(pickedYear, pickedMonth)
        }

        renderMonths()
        dialog.show()
    }

    private fun createBaseDialog(context: Context): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_pos_date_picker, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        return dialog
    }

    private fun circleDrawable(fillColor: Int, strokeColor: Int?, dp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            if (strokeColor != null) {
                setStroke((1.5f * dp).toInt(), strokeColor)
            }
        }
    }
}
