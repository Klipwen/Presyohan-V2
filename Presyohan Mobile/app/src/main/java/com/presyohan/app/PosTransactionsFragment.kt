package com.presyohan.app

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class PosTransactionsFragment : Fragment() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var userRole: String = "employee"

    private val isOwner: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var btnTxRangeDay: AppCompatButton
    private lateinit var btnTxRangeMonth: AppCompatButton
    private lateinit var btnTxPrevDay: ImageView
    private lateinit var btnTxNextDay: ImageView
    private lateinit var btnTxPickDate: View
    private lateinit var tvTxSelectedDate: TextView
    private lateinit var tvTxScopeLabel: TextView
    private lateinit var tvTxTotalSales: TextView
    private lateinit var tvTxCountBadge: TextView
    private lateinit var tvTxSelectedBarSummary: TextView
    private lateinit var posTxBarChart: PosSalesBarChartView
    private lateinit var hsvTxMemberFilter: HorizontalScrollView
    private lateinit var llTxMemberChips: LinearLayout

    private lateinit var layoutTxListHeaderRow: View
    private lateinit var tvTxDaysCountHint: TextView
    private lateinit var btnTxToggleExpandAll: TextView
    private lateinit var rvTransactions: RecyclerView
    private lateinit var layoutTxEmpty: View
    private lateinit var adapter: PosTransactionsAdapter

    private lateinit var chipFilterAll: TextView
    private lateinit var chipFilterCash: TextView
    private lateinit var chipFilterGCash: TextView
    private lateinit var chipFilterUtang: TextView
    private lateinit var chipFilterPendingSync: TextView

    private var rawOrders: List<PosOrderRecord> = emptyList()
    private var allTransactions: List<PosTransactionItem> = emptyList()
    private var activeFilter: String = "ALL"

    private var chartRangeMode: String = "DAY" // "DAY" or "MONTH"
    private val selectedDateCal: Calendar = Calendar.getInstance()
    private var selectedMonthYear: Int = selectedDateCal.get(Calendar.YEAR)
    private var selectedMonthZeroBased: Int = selectedDateCal.get(Calendar.MONTH)

    private var selectedMemberUserId: String? = null
    private var selectedMemberName: String? = null
    private var chartMembers: List<PosMemberSaleStat> = emptyList()

    companion object {
        fun newInstance(
            storeId: String,
            storeName: String = "Store",
            branchName: String? = null,
            userRole: String = "employee"
        ): PosTransactionsFragment {
            return PosTransactionsFragment().apply {
                arguments = Bundle().apply {
                    putString("STORE_ID", storeId)
                    putString("STORE_NAME", storeName)
                    putString("BRANCH_NAME", branchName)
                    putString("USER_ROLE", userRole.lowercase(Locale.US).trim())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            storeId = it.getString("STORE_ID") ?: ""
            storeName = it.getString("STORE_NAME") ?: "Store"
            branchName = it.getString("BRANCH_NAME")
            userRole = it.getString("USER_ROLE")?.lowercase(Locale.US)?.trim() ?: "employee"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val root = inflater.inflate(R.layout.fragment_pos_transactions, container, false)
        initViews(root)
        loadTransactions()
        return root
    }

    fun updateResolvedRole(resolvedRole: String) {
        userRole = resolvedRole.lowercase(Locale.US).trim()
        if (::tvTxScopeLabel.isInitialized) {
            if (!isOwner) {
                selectedMemberUserId = null
                selectedMemberName = null
                hsvTxMemberFilter.visibility = View.GONE
            }
            updateDateHeaderUi()
            loadTransactions()
        }
    }

    private fun initViews(root: View) {
        val hostRole = (activity as? PosHomeActivity)?.userRole
        if (!hostRole.isNullOrBlank()) {
            userRole = hostRole.lowercase(Locale.US).trim()
        }

        swipeRefresh = root.findViewById(R.id.swipeRefreshPosTransactions)
        btnTxRangeDay = root.findViewById(R.id.btnTxRangeDay)
        btnTxRangeMonth = root.findViewById(R.id.btnTxRangeMonth)
        btnTxPrevDay = root.findViewById(R.id.btnTxPrevDay)
        btnTxNextDay = root.findViewById(R.id.btnTxNextDay)
        btnTxPickDate = root.findViewById(R.id.btnTxPickDate)
        tvTxSelectedDate = root.findViewById(R.id.tvTxSelectedDate)
        tvTxScopeLabel = root.findViewById(R.id.tvTxScopeLabel)
        tvTxTotalSales = root.findViewById(R.id.tvTxTotalSales)
        tvTxCountBadge = root.findViewById(R.id.tvTxCountBadge)
        tvTxSelectedBarSummary = root.findViewById(R.id.tvTxSelectedBarSummary)
        posTxBarChart = root.findViewById(R.id.posTxBarChart)
        hsvTxMemberFilter = root.findViewById(R.id.hsvTxMemberFilter)
        llTxMemberChips = root.findViewById(R.id.llTxMemberChips)

        layoutTxListHeaderRow = root.findViewById(R.id.layoutTxListHeaderRow)
        tvTxDaysCountHint = root.findViewById(R.id.tvTxDaysCountHint)
        btnTxToggleExpandAll = root.findViewById(R.id.btnTxToggleExpandAll)
        rvTransactions = root.findViewById(R.id.rvTransactions)
        layoutTxEmpty = root.findViewById(R.id.layoutTxEmpty)

        chipFilterAll = root.findViewById(R.id.chipFilterAll)
        chipFilterCash = root.findViewById(R.id.chipFilterCash)
        chipFilterGCash = root.findViewById(R.id.chipFilterGCash)
        chipFilterUtang = root.findViewById(R.id.chipFilterUtang)
        chipFilterPendingSync = root.findViewById(R.id.chipFilterPendingSync)

        posTxBarChart.onBarSelected = { bar ->
            tvTxSelectedBarSummary.text = posTxBarChart.formatBarSummary(bar)
        }

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadTransactions() }

        btnTxRangeDay.setOnClickListener {
            if (chartRangeMode != "DAY") {
                chartRangeMode = "DAY"
                updateRangeToggleUi()
                updateDateHeaderUi()
                loadActiveChart()
            }
        }

        btnTxRangeMonth.setOnClickListener {
            if (chartRangeMode != "MONTH") {
                chartRangeMode = "MONTH"
                selectedMonthYear = selectedDateCal.get(Calendar.YEAR)
                selectedMonthZeroBased = selectedDateCal.get(Calendar.MONTH)
                updateRangeToggleUi()
                updateDateHeaderUi()
                loadActiveChart()
            }
        }

        btnTxPrevDay.setOnClickListener {
            if (chartRangeMode == "DAY") {
                selectedDateCal.add(Calendar.DAY_OF_YEAR, -1)
                selectedMonthYear = selectedDateCal.get(Calendar.YEAR)
                selectedMonthZeroBased = selectedDateCal.get(Calendar.MONTH)
            } else {
                val cal = Calendar.getInstance().apply { set(selectedMonthYear, selectedMonthZeroBased, 1) }
                cal.add(Calendar.MONTH, -1)
                selectedMonthYear = cal.get(Calendar.YEAR)
                selectedMonthZeroBased = cal.get(Calendar.MONTH)
            }
            updateDateHeaderUi()
            loadActiveChart()
        }

        btnTxNextDay.setOnClickListener {
            if (chartRangeMode == "DAY") {
                if (!isSelectedDateToday()) {
                    selectedDateCal.add(Calendar.DAY_OF_YEAR, 1)
                    selectedMonthYear = selectedDateCal.get(Calendar.YEAR)
                    selectedMonthZeroBased = selectedDateCal.get(Calendar.MONTH)
                    updateDateHeaderUi()
                    loadActiveChart()
                }
            } else {
                if (!isSelectedMonthCurrent()) {
                    val cal = Calendar.getInstance().apply { set(selectedMonthYear, selectedMonthZeroBased, 1) }
                    cal.add(Calendar.MONTH, 1)
                    selectedMonthYear = cal.get(Calendar.YEAR)
                    selectedMonthZeroBased = cal.get(Calendar.MONTH)
                    updateDateHeaderUi()
                    loadActiveChart()
                }
            }
        }

        btnTxPickDate.setOnClickListener { openCustomPeriodPicker() }

        adapter = PosTransactionsAdapter(
            rows = emptyList(),
            onViewReceiptClick = { item -> openReceiptModal(item) },
            onRetrySyncClick = { retryOfflineSync() },
            onExpandStateChanged = { allExpanded, groupCount ->
                if (groupCount > 1) {
                    layoutTxListHeaderRow.visibility = View.VISIBLE
                    tvTxDaysCountHint.text = "$groupCount days  |  Tap a date to toggle"
                    btnTxToggleExpandAll.text = if (allExpanded) "Collapse All" else "Expand All"
                } else {
                    layoutTxListHeaderRow.visibility = View.GONE
                }
            }
        )
        rvTransactions.layoutManager = LinearLayoutManager(requireContext())
        rvTransactions.adapter = adapter

        btnTxToggleExpandAll.setOnClickListener {
            adapter.toggleExpandCollapseAll()
        }

        chipFilterAll.setOnClickListener {
            activeFilter = "ALL"
            setActiveChip(chipFilterAll)
            applyFilter()
        }
        chipFilterCash.setOnClickListener {
            activeFilter = "CASH"
            setActiveChip(chipFilterCash)
            applyFilter()
        }
        chipFilterGCash.setOnClickListener {
            activeFilter = "GCASH"
            setActiveChip(chipFilterGCash)
            applyFilter()
        }
        chipFilterUtang.setOnClickListener {
            activeFilter = "UTANG"
            setActiveChip(chipFilterUtang)
            applyFilter()
        }
        chipFilterPendingSync.setOnClickListener {
            activeFilter = "UNSYNCED"
            setActiveChip(chipFilterPendingSync)
            applyFilter()
        }

        updateRangeToggleUi()
        updateDateHeaderUi()
    }

    private fun updateRangeToggleUi() {
        val isDay = (chartRangeMode == "DAY")
        btnTxRangeDay.setBackgroundResource(if (isDay) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnTxRangeDay.setTextColor(if (isDay) Color.WHITE else Color.parseColor("#64748B"))
        btnTxRangeMonth.setBackgroundResource(if (!isDay) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnTxRangeMonth.setTextColor(if (!isDay) Color.WHITE else Color.parseColor("#64748B"))
    }

    private fun isSelectedDateToday(): Boolean {
        val today = Calendar.getInstance()
        return selectedDateCal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            selectedDateCal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    }

    private fun isSelectedMonthCurrent(): Boolean {
        val today = Calendar.getInstance()
        return selectedMonthYear == today.get(Calendar.YEAR) &&
            selectedMonthZeroBased == today.get(Calendar.MONTH)
    }

    private fun selectedDateIso(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(selectedDateCal.time)

    private fun updateDateHeaderUi() {
        if (chartRangeMode == "DAY") {
            val pretty = SimpleDateFormat("MMM d, yyyy", Locale.US).format(selectedDateCal.time)
            val today = Calendar.getInstance()
            val isToday = isSelectedDateToday()
            val isYesterday = selectedDateCal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                selectedDateCal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) - 1

            tvTxSelectedDate.text = when {
                isToday -> "Today, $pretty"
                isYesterday -> "Yesterday, $pretty"
                else -> SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(selectedDateCal.time)
            }
            btnTxNextDay.isEnabled = !isToday
            btnTxNextDay.alpha = if (isToday) 0.35f else 1.0f
        } else {
            val monthCal = Calendar.getInstance().apply { set(selectedMonthYear, selectedMonthZeroBased, 1) }
            tvTxSelectedDate.text = SimpleDateFormat("MMMM yyyy", Locale.US).format(monthCal.time)
            val isCurrent = isSelectedMonthCurrent()
            btnTxNextDay.isEnabled = !isCurrent
            btnTxNextDay.alpha = if (isCurrent) 0.35f else 1.0f
        }

        val periodWord = if (chartRangeMode == "MONTH") "Monthly Sales" else "Daily Sales"
        tvTxScopeLabel.text = when {
            !isOwner -> "Your $periodWord"
            selectedMemberName != null -> "${selectedMemberName}'s $periodWord"
            else -> "Store $periodWord"
        }
    }

    private fun openCustomPeriodPicker() {
        if (chartRangeMode == "DAY") {
            PosDatePickerDialogHelper.showDayPicker(
                context = requireContext(),
                initialDate = selectedDateCal,
                onDateSelected = { year, monthZeroBased, dayOfMonth ->
                    selectedDateCal.set(Calendar.YEAR, year)
                    selectedDateCal.set(Calendar.MONTH, monthZeroBased)
                    selectedDateCal.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                    selectedMonthYear = year
                    selectedMonthZeroBased = monthZeroBased
                    updateDateHeaderUi()
                    loadActiveChart()
                }
            )
        } else {
            PosDatePickerDialogHelper.showMonthPicker(
                context = requireContext(),
                initialYear = selectedMonthYear,
                initialMonthZeroBased = selectedMonthZeroBased,
                onMonthSelected = { year, monthZeroBased ->
                    selectedMonthYear = year
                    selectedMonthZeroBased = monthZeroBased
                    updateDateHeaderUi()
                    loadActiveChart()
                }
            )
        }
    }

    fun loadTransactions() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            val memberUid = if (isOwner) selectedMemberUserId else null
            if (chartRangeMode == "DAY") {
                val chartRes = PosRepository.fetchDailySalesChart(
                    storeId = storeId,
                    targetDateIso = selectedDateIso(),
                    memberUserId = memberUid
                )
                if (isAdded) chartRes.getOrNull()?.let { bindDailyChart(it) }
            } else {
                val monthRes = PosRepository.fetchMonthlySalesChart(
                    storeId = storeId,
                    year = selectedMonthYear,
                    monthOneBased = selectedMonthZeroBased + 1,
                    memberUserId = memberUid
                )
                if (isAdded) monthRes.getOrNull()?.let { bindMonthlyChart(it) }
            }

            val txRes = PosRepository.fetchTransactions(requireContext(), storeId, limit = 200)
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            if (txRes.isSuccess) {
                rawOrders = txRes.getOrDefault(emptyList())
                allTransactions = rawOrders.map { PosRepository.toTransactionItem(it) }
                updatePaymentChips()
                applyFilter()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(txRes.exceptionOrNull(), "Could not load transactions."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun loadActiveChart() {
        if (storeId.isBlank() || !isAdded) return
        viewLifecycleOwner.lifecycleScope.launch {
            val memberUid = if (isOwner) selectedMemberUserId else null
            if (chartRangeMode == "DAY") {
                val chartRes = PosRepository.fetchDailySalesChart(
                    storeId = storeId,
                    targetDateIso = selectedDateIso(),
                    memberUserId = memberUid
                )
                if (isAdded) chartRes.getOrNull()?.let { bindDailyChart(it) }
            } else {
                val monthRes = PosRepository.fetchMonthlySalesChart(
                    storeId = storeId,
                    year = selectedMonthYear,
                    monthOneBased = selectedMonthZeroBased + 1,
                    memberUserId = memberUid
                )
                if (isAdded) monthRes.getOrNull()?.let { bindMonthlyChart(it) }
            }
        }
    }

    private fun bindDailyChart(chartData: PosDailyChartData) {
        tvTxTotalSales.text = PosRepository.formatPeso(chartData.totalSales)
        val count = chartData.orderCount
        tvTxCountBadge.text = "$count ${if (count == 1) "Receipt" else "Receipts"}"
        posTxBarChart.setBuckets(chartData.buckets, autoSelectPeak = true)

        if (isOwner && chartData.members.isNotEmpty()) {
            chartMembers = chartData.members
            renderMemberFilterChips()
        } else if (!isOwner) {
            hsvTxMemberFilter.visibility = View.GONE
        }
    }

    private fun bindMonthlyChart(chartData: PosMonthlyChartData) {
        tvTxTotalSales.text = PosRepository.formatPeso(chartData.totalSales)
        val count = chartData.orderCount
        tvTxCountBadge.text = "$count ${if (count == 1) "Receipt" else "Receipts"}"

        val cal = Calendar.getInstance()
        val labelFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
        val bars = chartData.days.map { bucket ->
            cal.set(chartData.year, (chartData.month - 1).coerceIn(0, 11), bucket.day.coerceAtLeast(1))
            PosChartBar(
                shortLabel = "",
                fullLabel = labelFmt.format(cal.time),
                amount = bucket.amount,
                orders = bucket.orders,
                tag = bucket.dateIso
            )
        }
        // Month view: vertical bars for every day of the month, NO bottom labels (tap/drag any bar for details)
        posTxBarChart.setChartBars(bars, showLabels = false, autoSelectPeak = true)

        if (isOwner && chartData.members.isNotEmpty()) {
            chartMembers = chartData.members
            renderMemberFilterChips()
        } else if (!isOwner) {
            hsvTxMemberFilter.visibility = View.GONE
        }
    }

    private fun renderMemberFilterChips() {
        if (!isOwner || chartMembers.isEmpty()) {
            hsvTxMemberFilter.visibility = View.GONE
            return
        }
        hsvTxMemberFilter.visibility = View.VISIBLE
        llTxMemberChips.removeAllViews()
        val dp = resources.displayMetrics.density

        fun addChip(label: String, memberUid: String?, memberName: String?) {
            val active = (selectedMemberUserId == memberUid)
            val chip = TextView(requireContext()).apply {
                text = label
                textSize = 11.5f
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) Color.WHITE else Color.parseColor("#475569"))
                setBackgroundResource(if (active) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
                setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * dp).toInt() }
                setOnClickListener {
                    selectedMemberUserId = memberUid
                    selectedMemberName = memberName
                    updateDateHeaderUi()
                    renderMemberFilterChips()
                    loadActiveChart()
                    updatePaymentChips()
                    applyFilter()
                }
            }
            llTxMemberChips.addView(chip)
        }

        addChip("All Staff", null, null)
        chartMembers.forEach { member ->
            addChip(member.name, member.userId, member.name)
        }
    }

    private fun memberScopedTransactions(): List<PosTransactionItem> {
        val uid = if (isOwner) selectedMemberUserId else null
        return if (uid.isNullOrBlank()) {
            allTransactions
        } else {
            allTransactions.filter { it.cashierUserId == uid }
        }
    }

    private fun updatePaymentChips() {
        val scoped = memberScopedTransactions()
        val cashCount = scoped.count { it.paymentMethod.equals("Cash", ignoreCase = true) }
        val gcashCount = scoped.count { it.paymentMethod.equals("GCash", ignoreCase = true) }
        val utangCount = scoped.count { it.paymentMethod.equals("Utang", ignoreCase = true) }
        val unsyncedCount = scoped.count { it.isPendingSync }

        chipFilterAll.text = "All (${scoped.size})"
        chipFilterCash.text = "Cash ($cashCount)"
        chipFilterGCash.text = "GCash ($gcashCount)"
        chipFilterUtang.text = "Utang ($utangCount)"
        chipFilterPendingSync.text = "Unsynced ($unsyncedCount)"
    }

    private fun applyFilter() {
        val scoped = memberScopedTransactions()
        val filtered = when (activeFilter) {
            "CASH" -> scoped.filter { it.paymentMethod.equals("Cash", ignoreCase = true) }
            "GCASH" -> scoped.filter { it.paymentMethod.equals("GCash", ignoreCase = true) }
            "UTANG" -> scoped.filter { it.paymentMethod.equals("Utang", ignoreCase = true) }
            "UNSYNCED" -> scoped.filter { it.isPendingSync }
            else -> scoped
        }
        adapter.updateGrouped(filtered)
        layoutTxEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setActiveChip(selected: TextView) {
        val chips = listOf(chipFilterAll, chipFilterCash, chipFilterGCash, chipFilterUtang, chipFilterPendingSync)
        for (chip in chips) {
            if (chip == selected) {
                chip.setBackgroundResource(R.drawable.bg_pos_pill_active)
                chip.setTextColor(Color.WHITE)
            } else {
                chip.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                chip.setTextColor(Color.parseColor("#64748B"))
            }
        }
    }

    private fun openReceiptModal(item: PosTransactionItem) {
        val matchingOrder = rawOrders.firstOrNull {
            it.id == item.recordId || it.orderNumber == item.orderId
        }
        val receipt = PosCompletedReceipt(
            orderId = item.recordId,
            orderNumber = item.orderId,
            clientOrderUuid = item.clientOrderUuid,
            totalAmount = item.totalAmount,
            amountTendered = item.amountTendered,
            changeAmount = item.changeAmount,
            paymentMethod = item.paymentMethod.lowercase(),
            paymentReference = item.paymentReference,
            customerName = item.customerName,
            cashierName = item.cashierName,
            completedAtIso = matchingOrder?.completedAt ?: matchingOrder?.createdAt,
            items = item.items,
            isPendingSync = item.isPendingSync
        )

        val allowVoid = isOwner &&
            item.status.equals("completed", ignoreCase = true) &&
            !item.isPendingSync &&
            item.recordId.isNotBlank()

        PosCheckoutDialogHelper.showDigitalReceiptDialog(
            context = requireContext(),
            receipt = receipt,
            storeName = storeName,
            branchName = branchName,
            canVoid = allowVoid,
            onVoidClick = { confirmVoidOrder(item) }
        )
    }

    private fun confirmVoidOrder(item: PosTransactionItem) {
        if (!isOwner) return
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Void Order ${item.orderId}",
            message = "Voiding this order restores all deducted item quantities back to inventory and cancels any unpaid linked Utang balance. Continue?",
            positiveButtonText = "Void Order",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = PosRepository.voidOrder(item.recordId, reason = "Voided from POS")
                    if (!isAdded) return@launch
                    if (res.isSuccess) {
                        Toast.makeText(
                            requireContext(),
                            "Order voided. Stock restored.",
                            Toast.LENGTH_SHORT
                        ).show()
                        loadTransactions()
                    } else {
                        Toast.makeText(
                            requireContext(),
                            UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not void order."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun retryOfflineSync() {
        Toast.makeText(requireContext(), "Syncing orders...", Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosRepository.syncOfflineQueue(requireContext(), storeId)
            if (!isAdded) return@launch
            when {
                res.syncedCount > 0 && res.failedCount == 0 ->
                    Toast.makeText(
                        requireContext(),
                        "Synced ${res.syncedCount} ${if (res.syncedCount == 1) "order" else "orders"}.",
                        Toast.LENGTH_SHORT
                    ).show()
                res.syncedCount > 0 ->
                    Toast.makeText(
                        requireContext(),
                        "Synced ${res.syncedCount}. ${res.failedCount} still pending.",
                        Toast.LENGTH_SHORT
                    ).show()
                else ->
                    Toast.makeText(
                        requireContext(),
                        "Still offline. Try again later.",
                        Toast.LENGTH_SHORT
                    ).show()
            }
            loadTransactions()
        }
    }
}
