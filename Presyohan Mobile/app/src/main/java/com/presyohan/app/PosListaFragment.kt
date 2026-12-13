package com.presyohan.app

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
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
import java.util.Locale

class PosListaFragment : Fragment() {

    private var storeId: String = ""
    private var userRole: String = "employee"

    private val isOwner: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    private val canAccessExpenses: Boolean
        get() = userRole.equals("owner", ignoreCase = true) ||
            userRole.equals("manager", ignoreCase = true)

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var layoutListaSegmentRow: View
    private lateinit var btnSegUtang: AppCompatButton
    private lateinit var btnSegExpenses: AppCompatButton
    private lateinit var sectionUtang: LinearLayout
    private lateinit var sectionExpenses: LinearLayout

    private lateinit var tvTotalUtangCollectibles: TextView
    private lateinit var tvUtangActiveAccounts: TextView
    private lateinit var btnFilterUnpaid: TextView
    private lateinit var btnFilterPaid: TextView
    private lateinit var etSearchCustomer: EditText
    private lateinit var btnClearUtangSearch: ImageView
    private lateinit var rvUtangList: RecyclerView
    private lateinit var layoutUtangEmpty: View
    private lateinit var tvUtangEmptyTitle: TextView
    private lateinit var tvUtangEmptySubtitle: TextView

    private lateinit var tvExpensesTodayAmount: TextView
    private lateinit var tvExpensesMonthAmount: TextView
    private lateinit var tvExpenseDeleteHint: TextView
    private lateinit var rvExpensesList: RecyclerView
    private lateinit var layoutExpensesEmpty: View

    private lateinit var utangAdapter: PosUtangAdapter
    private lateinit var expenseAdapter: PosExpenseAdapter

    private val allUtang = mutableListOf<PosUtangItem>()
    private val allExpenses = mutableListOf<PosExpenseItem>()
    private var searchQuery: String = ""
    private var showPaidOnly: Boolean = false

    companion object {
        fun newInstance(storeId: String, userRole: String = "employee"): PosListaFragment {
            return PosListaFragment().apply {
                arguments = Bundle().apply {
                    putString("STORE_ID", storeId)
                    putString("USER_ROLE", userRole.lowercase(Locale.US).trim())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            storeId = it.getString("STORE_ID") ?: ""
            userRole = it.getString("USER_ROLE")?.lowercase(Locale.US)?.trim() ?: "employee"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val root = inflater.inflate(R.layout.fragment_pos_lista, container, false)
        initViews(root)
        loadAllData()
        return root
    }

    fun updateResolvedRole(resolvedRole: String) {
        userRole = resolvedRole.lowercase(Locale.US).trim()
        if (::layoutListaSegmentRow.isInitialized) {
            applyRoleVisibility()
            loadAllData()
        }
    }

    private fun initViews(root: View) {
        val hostRole = (activity as? PosHomeActivity)?.userRole
        if (!hostRole.isNullOrBlank()) {
            userRole = hostRole.lowercase(Locale.US).trim()
        }

        swipeRefresh = root.findViewById(R.id.swipeRefreshPosLista)
        layoutListaSegmentRow = root.findViewById(R.id.layoutListaSegmentRow)
        btnSegUtang = root.findViewById(R.id.btnSegUtang)
        btnSegExpenses = root.findViewById(R.id.btnSegExpenses)
        sectionUtang = root.findViewById(R.id.sectionUtang)
        sectionExpenses = root.findViewById(R.id.sectionExpenses)

        tvTotalUtangCollectibles = root.findViewById(R.id.tvTotalUtangCollectibles)
        tvUtangActiveAccounts = root.findViewById(R.id.tvUtangActiveAccounts)
        btnFilterUnpaid = root.findViewById(R.id.btnFilterUnpaid)
        btnFilterPaid = root.findViewById(R.id.btnFilterPaid)
        etSearchCustomer = root.findViewById(R.id.etSearchCustomer)
        btnClearUtangSearch = root.findViewById(R.id.btnClearUtangSearch)
        rvUtangList = root.findViewById(R.id.rvUtangList)
        layoutUtangEmpty = root.findViewById(R.id.layoutUtangEmpty)
        tvUtangEmptyTitle = root.findViewById(R.id.tvUtangEmptyTitle)
        tvUtangEmptySubtitle = root.findViewById(R.id.tvUtangEmptySubtitle)

        tvExpensesTodayAmount = root.findViewById(R.id.tvExpensesTodayAmount)
        tvExpensesMonthAmount = root.findViewById(R.id.tvExpensesMonthAmount)
        tvExpenseDeleteHint = root.findViewById(R.id.tvExpenseDeleteHint)
        rvExpensesList = root.findViewById(R.id.rvExpensesList)
        layoutExpensesEmpty = root.findViewById(R.id.layoutExpensesEmpty)

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadAllData() }

        btnSegUtang.setOnClickListener { showUtangSection() }
        btnSegExpenses.setOnClickListener {
            if (canAccessExpenses) {
                showExpensesSection()
            }
        }

        btnFilterUnpaid.setOnClickListener {
            showPaidOnly = false
            updateUtangFilterPills()
            applyUtangFilter()
        }
        btnFilterPaid.setOnClickListener {
            showPaidOnly = true
            updateUtangFilterPills()
            applyUtangFilter()
        }

        rvUtangList.layoutManager = LinearLayoutManager(requireContext())
        utangAdapter = PosUtangAdapter(
            items = emptyList(),
            canSettle = { item -> canSettleUtang(item) },
            showOwnerOnlyHint = { item ->
                userRole == "manager" &&
                    item.isSelfUtang &&
                    item.balance > 0.0 &&
                    !item.status.equals("settled", ignoreCase = true)
            },
            onSettleClick = { item -> showSettleUtangDialog(item) }
        )
        rvUtangList.adapter = utangAdapter

        rvExpensesList.layoutManager = LinearLayoutManager(requireContext())
        expenseAdapter = PosExpenseAdapter(
            items = emptyList(),
            onLongClick = { item ->
                if (isOwner) {
                    confirmDeleteExpense(item)
                }
            }
        )
        rvExpensesList.adapter = expenseAdapter

        etSearchCustomer.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                btnClearUtangSearch.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                applyUtangFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnClearUtangSearch.setOnClickListener {
            etSearchCustomer.setText("")
            etSearchCustomer.requestFocus()
        }

        root.findViewById<AppCompatButton>(R.id.btnAddUtang)?.setOnClickListener {
            showAddUtangDialog()
        }

        root.findViewById<AppCompatButton>(R.id.btnRecordExpense)?.setOnClickListener {
            if (canAccessExpenses) {
                showAddExpenseDialog()
            }
        }

        applyRoleVisibility()
        updateUtangFilterPills()
    }

    private fun applyRoleVisibility() {
        if (!canAccessExpenses) {
            // Sales Staff: Expenses tab is completely hidden — Utang only
            layoutListaSegmentRow.visibility = View.GONE
            sectionExpenses.visibility = View.GONE
            sectionUtang.visibility = View.VISIBLE
        } else {
            layoutListaSegmentRow.visibility = View.VISIBLE
            tvExpenseDeleteHint.visibility = if (isOwner) View.VISIBLE else View.GONE
        }
    }

    private fun canSettleUtang(item: PosUtangItem): Boolean {
        if (item.status.equals("settled", ignoreCase = true) ||
            item.status.equals("cancelled", ignoreCase = true) ||
            item.balance <= 0.0
        ) {
            return false
        }
        return when (userRole) {
            "owner" -> true
            "manager" -> !item.isSelfUtang
            else -> false
        }
    }

    private fun updateUtangFilterPills() {
        if (!showPaidOnly) {
            btnFilterUnpaid.setBackgroundResource(R.drawable.bg_pos_pill_active)
            btnFilterUnpaid.setTextColor(Color.WHITE)
            btnFilterPaid.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
            btnFilterPaid.setTextColor(Color.parseColor("#64748B"))
        } else {
            btnFilterPaid.setBackgroundResource(R.drawable.bg_pos_pill_active)
            btnFilterPaid.setTextColor(Color.WHITE)
            btnFilterUnpaid.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
            btnFilterUnpaid.setTextColor(Color.parseColor("#64748B"))
        }
    }

    fun loadAllData() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            val utangRes = PosRepository.fetchUtangList(storeId, includeSettled = true)
            val expensesRes = if (canAccessExpenses) {
                PosRepository.fetchExpenses(storeId)
            } else {
                Result.success(emptyList())
            }
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            if (utangRes.isSuccess) {
                allUtang.clear()
                allUtang.addAll(
                    utangRes.getOrDefault(emptyList())
                        .filterNot { it.status.equals("cancelled", ignoreCase = true) }
                )
                updateUtangSummary()
                applyUtangFilter()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(utangRes.exceptionOrNull(), "Could not load Listahan."),
                    Toast.LENGTH_SHORT
                ).show()
            }

            if (canAccessExpenses && expensesRes.isSuccess) {
                allExpenses.clear()
                allExpenses.addAll(expensesRes.getOrDefault(emptyList()))
                updateExpensesSummary()
                expenseAdapter.updateData(allExpenses.toList())
                layoutExpensesEmpty.visibility = if (allExpenses.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun updateUtangSummary() {
        val activeAccounts = allUtang.filter {
            !it.status.equals("settled", ignoreCase = true) && it.balance > 0.0
        }
        val total = activeAccounts.sumOf { it.balance }
        tvTotalUtangCollectibles.text = PosRepository.formatPeso(total)
        val count = activeAccounts.size
        tvUtangActiveAccounts.text = "$count Active"
    }

    private fun applyUtangFilter() {
        val byStatus = allUtang.filter { item ->
            val isPaid = item.status.equals("settled", ignoreCase = true) || item.balance <= 0.0
            if (showPaidOnly) isPaid else !isPaid
        }

        val filtered = if (searchQuery.isBlank()) {
            byStatus
        } else {
            byStatus.filter {
                it.customerName.contains(searchQuery, ignoreCase = true) ||
                    it.recordedByName.contains(searchQuery, ignoreCase = true) ||
                    it.phone.contains(searchQuery, ignoreCase = true) ||
                    (it.note?.contains(searchQuery, ignoreCase = true) == true)
            }
        }

        utangAdapter.updateData(filtered)
        if (filtered.isEmpty()) {
            layoutUtangEmpty.visibility = View.VISIBLE
            tvUtangEmptyTitle.text = when {
                searchQuery.isNotBlank() -> "No matching utang records"
                showPaidOnly -> "No paid utang records yet"
                else -> "No unpaid utang accounts"
            }
            tvUtangEmptySubtitle.text = when {
                searchQuery.isNotBlank() -> "Try another name or tap X to clear your search."
                showPaidOnly -> "Settled utang accounts will appear here."
                else -> "Customer credit checkouts and manual utang entries appear here."
            }
        } else {
            layoutUtangEmpty.visibility = View.GONE
        }
    }

    private fun updateExpensesSummary() {
        val todayTotal = allExpenses
            .filter { PosRepository.isSameLocalDay(it.rawExpenseDate) }
            .sumOf { it.amount }
        val monthTotal = allExpenses
            .filter { PosRepository.isSameLocalMonth(it.rawExpenseDate) }
            .sumOf { it.amount }
        tvExpensesTodayAmount.text = PosRepository.formatPeso(todayTotal)
        tvExpensesMonthAmount.text = "This Month: ${PosRepository.formatPeso(monthTotal)}"
    }

    private fun showUtangSection() {
        btnSegUtang.setBackgroundResource(R.drawable.bg_pos_pill_active)
        btnSegUtang.setTextColor(Color.WHITE)
        btnSegExpenses.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
        btnSegExpenses.setTextColor(Color.parseColor("#64748B"))
        sectionUtang.visibility = View.VISIBLE
        sectionExpenses.visibility = View.GONE
    }

    private fun showExpensesSection() {
        btnSegExpenses.setBackgroundResource(R.drawable.bg_pos_pill_active)
        btnSegExpenses.setTextColor(Color.WHITE)
        btnSegUtang.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
        btnSegUtang.setTextColor(Color.parseColor("#64748B"))
        sectionUtang.visibility = View.GONE
        sectionExpenses.visibility = View.VISIBLE
    }

    private fun showAddUtangDialog() {
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_add_utang, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val btnTypeCustomer = view.findViewById<AppCompatButton>(R.id.btnUtangTypeCustomer)
        val btnTypeSelf = view.findViewById<AppCompatButton>(R.id.btnUtangTypeSelf)
        val layoutSelfNotice = view.findViewById<View>(R.id.layoutSelfUtangNotice)
        val tvSelfBorrower = view.findViewById<TextView>(R.id.tvSelfUtangBorrowerName)
        val sectionCustomerFields = view.findViewById<View>(R.id.sectionCustomerUtangFields)

        val tvSukiLabel = view.findViewById<TextView>(R.id.tvAddUtangSukiLabel)
        val hsvSukis = view.findViewById<HorizontalScrollView>(R.id.hsvAddUtangSukis)
        val llSukiChips = view.findViewById<LinearLayout>(R.id.llAddUtangSukiChips)
        val etName = view.findViewById<EditText>(R.id.etAddUtangName)
        val etPhone = view.findViewById<EditText>(R.id.etAddUtangPhone)
        val etAmount = view.findViewById<EditText>(R.id.etAddUtangAmount)
        val etNote = view.findViewById<EditText>(R.id.etAddUtangNote)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseAddUtang)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelAddUtang)
        val btnSave = view.findViewById<AppCompatButton>(R.id.btnSaveAddUtang)

        val myDisplayName = SupabaseAuthService.getDisplayNameImmediate().ifBlank { "My Account" }
        tvSelfBorrower.text = "Borrower: $myDisplayName (Staff Utang)"

        var isSelfUtang = false
        var selectedSukiUid: String? = null
        var isSuki = false

        fun updateTypeToggle() {
            if (!isSelfUtang) {
                btnTypeCustomer.setBackgroundResource(R.drawable.bg_pos_pill_active)
                btnTypeCustomer.setTextColor(Color.WHITE)
                btnTypeSelf.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                btnTypeSelf.setTextColor(Color.parseColor("#64748B"))
                layoutSelfNotice.visibility = View.GONE
                sectionCustomerFields.visibility = View.VISIBLE
            } else {
                btnTypeSelf.setBackgroundResource(R.drawable.bg_pos_pill_active)
                btnTypeSelf.setTextColor(Color.WHITE)
                btnTypeCustomer.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                btnTypeCustomer.setTextColor(Color.parseColor("#64748B"))
                layoutSelfNotice.visibility = View.VISIBLE
                sectionCustomerFields.visibility = View.GONE
            }
        }

        btnTypeCustomer.setOnClickListener {
            isSelfUtang = false
            updateTypeToggle()
        }
        btnTypeSelf.setOnClickListener {
            isSelfUtang = true
            updateTypeToggle()
        }
        updateTypeToggle()

        viewLifecycleOwner.lifecycleScope.launch {
            val sukis = PosRepository.fetchStoreSukis(storeId).getOrNull().orEmpty()
            if (sukis.isNotEmpty() && dialog.isShowing) {
                tvSukiLabel.visibility = View.VISIBLE
                hsvSukis.visibility = View.VISIBLE
                llSukiChips.removeAllViews()
                val dp = resources.displayMetrics.density
                sukis.forEach { suki ->
                    val chip = TextView(requireContext()).apply {
                        text = suki.name
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_teal))
                        setTypeface(null, Typeface.BOLD)
                        setBackgroundResource(R.drawable.bg_pos_badge_suki)
                        setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginEnd = (6 * dp).toInt() }
                        setOnClickListener {
                            selectedSukiUid = suki.userId
                            isSuki = true
                            etName.setText(suki.name)
                        }
                    }
                    llSukiChips.addView(chip)
                }
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val name = if (isSelfUtang) myDisplayName else etName.text.toString().trim()
            val phone = if (isSelfUtang) "" else etPhone.text.toString().trim()
            val amount = etAmount.text.toString().toDoubleOrNull() ?: 0.0
            val note = etNote.text.toString().trim()

            if (!isSelfUtang && name.isBlank()) {
                etName.error = "Customer name is required"
                etName.requestFocus()
                return@setOnClickListener
            }
            if (amount <= 0.0) {
                etAmount.error = "Enter a valid amount"
                etAmount.requestFocus()
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.addManualUtang(
                    storeId = storeId,
                    customerName = name,
                    customerPhone = phone.takeIf { it.isNotBlank() },
                    customerUserId = if (isSelfUtang) null else selectedSukiUid,
                    isSuki = if (isSelfUtang) false else isSuki,
                    amount = amount,
                    note = note.takeIf { it.isNotBlank() },
                    isSelfUtang = isSelfUtang
                )
                if (!isAdded) return@launch
                if (res.isSuccess) {
                    dialog.dismiss()
                    Toast.makeText(
                        requireContext(),
                        "Utang saved (${PosRepository.formatPeso(amount)}).",
                        Toast.LENGTH_SHORT
                    ).show()
                    loadAllData()
                } else {
                    btnSave.isEnabled = true
                    btnSave.text = "Save Utang"
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not save Utang."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun showSettleUtangDialog(item: PosUtangItem) {
        if (!canSettleUtang(item)) return
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_settle_utang, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val tvCustomer = view.findViewById<TextView>(R.id.tvSettleCustomerName)
        val tvBalance = view.findViewById<TextView>(R.id.tvSettleBalanceAmount)
        val tvBreakdown = view.findViewById<TextView>(R.id.tvSettleCreditBreakdown)
        val btnCash = view.findViewById<AppCompatButton>(R.id.btnSettleCash)
        val btnGCash = view.findViewById<AppCompatButton>(R.id.btnSettleGCash)
        val etAmount = view.findViewById<EditText>(R.id.etSettleAmount)
        val etNote = view.findViewById<EditText>(R.id.etSettleNote)
        val sectionHistory = view.findViewById<View>(R.id.sectionUtangHistory)
        val llHistory = view.findViewById<LinearLayout>(R.id.llUtangHistoryContainer)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseSettleUtang)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelSettleUtang)
        val btnConfirm = view.findViewById<AppCompatButton>(R.id.btnConfirmSettleUtang)

        tvCustomer.text = item.customerName
        tvBalance.text = PosRepository.formatPeso(item.balance)
        tvBreakdown.text =
            "Paid ${PosRepository.formatPeso(item.amountPaid)} of ${PosRepository.formatPeso(item.totalCredit)}"
        etAmount.setText(String.format(Locale.US, "%.2f", item.balance))

        var paymentMethod = "cash"
        fun updateMethodButtons(active: AppCompatButton) {
            listOf(btnCash, btnGCash).forEach { btn ->
                if (btn == active) {
                    btn.setBackgroundResource(R.drawable.bg_pos_pill_active)
                    btn.setTextColor(Color.WHITE)
                } else {
                    btn.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                    btn.setTextColor(Color.parseColor("#64748B"))
                }
            }
        }
        btnCash.setOnClickListener {
            paymentMethod = "cash"
            updateMethodButtons(btnCash)
        }
        btnGCash.setOnClickListener {
            paymentMethod = "gcash"
            updateMethodButtons(btnGCash)
        }

        view.findViewById<TextView>(R.id.chipSettleFull).setOnClickListener {
            etAmount.setText(String.format(Locale.US, "%.2f", item.balance))
        }
        view.findViewById<TextView>(R.id.chipSettleHalf).setOnClickListener {
            etAmount.setText(String.format(Locale.US, "%.2f", item.balance / 2.0))
        }
        view.findViewById<TextView>(R.id.chipSettle100).setOnClickListener {
            etAmount.setText(String.format(Locale.US, "%.2f", minOf(100.0, item.balance)))
        }
        view.findViewById<TextView>(R.id.chipSettle500).setOnClickListener {
            etAmount.setText(String.format(Locale.US, "%.2f", minOf(500.0, item.balance)))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val history = PosRepository.fetchUtangPayments(item.id).getOrNull().orEmpty()
            if (history.isNotEmpty() && dialog.isShowing) {
                sectionHistory.visibility = View.VISIBLE
                llHistory.removeAllViews()
                val dp = resources.displayMetrics.density
                history.take(5).forEach { pay ->
                    val row = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt())
                    }
                    val collector = if (pay.recordedByName.isNotBlank()) " by ${pay.recordedByName}" else ""
                    val tvLeft = TextView(requireContext()).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        text = "${PosRepository.formatPaymentMethodLabel(pay.paymentMethod)}$collector - ${pay.createdAt}"
                        setTextColor(Color.parseColor("#64748B"))
                        textSize = 11f
                    }
                    val tvRight = TextView(requireContext()).apply {
                        text = PosRepository.formatPeso(pay.amount)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_teal))
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                    }
                    row.addView(tvLeft)
                    row.addView(tvRight)
                    llHistory.addView(row)
                }
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnConfirm.setOnClickListener {
            val payAmt = etAmount.text.toString().toDoubleOrNull() ?: 0.0
            if (payAmt <= 0.0) {
                etAmount.error = "Enter a valid payment amount"
                etAmount.requestFocus()
                return@setOnClickListener
            }

            btnConfirm.isEnabled = false
            btnConfirm.text = "Recording..."

            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.settleUtangPayment(
                    utangId = item.id,
                    amount = payAmt,
                    paymentMethod = paymentMethod,
                    note = etNote.text.toString().trim().takeIf { it.isNotBlank() }
                )
                if (!isAdded) return@launch
                if (res.isSuccess) {
                    val remaining = res.getOrDefault(0.0)
                    dialog.dismiss()
                    val msg = if (remaining <= 0.0) {
                        "Utang fully paid."
                    } else {
                        "Paid. ${PosRepository.formatPeso(remaining)} left."
                    }
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    loadAllData()
                } else {
                    btnConfirm.isEnabled = true
                    btnConfirm.text = "Record Payment"
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not save payment."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun showAddExpenseDialog() {
        if (!canAccessExpenses) return
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_add_expense, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val llChips = view.findViewById<LinearLayout>(R.id.llExpenseCategoryChips)
        val etAmount = view.findViewById<EditText>(R.id.etExpenseAmount)
        val etDesc = view.findViewById<EditText>(R.id.etExpenseDescription)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseAddExpense)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelAddExpense)
        val btnSave = view.findViewById<AppCompatButton>(R.id.btnSaveAddExpense)

        val categories = listOf("Restocking", "Utilities", "Supplies", "Rent", "Salary", "Other")
        var selectedCategory = categories.first()
        val dp = resources.displayMetrics.density

        fun renderCategoryChips() {
            llChips.removeAllViews()
            categories.forEach { cat ->
                val active = cat == selectedCategory
                val chip = TextView(requireContext()).apply {
                    text = cat
                    textSize = 12f
                    setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (active) Color.WHITE else Color.parseColor("#64748B"))
                    setBackgroundResource(if (active) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
                    setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = (6 * dp).toInt() }
                    setOnClickListener {
                        selectedCategory = cat
                        renderCategoryChips()
                    }
                }
                llChips.addView(chip)
            }
        }
        renderCategoryChips()

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val amount = etAmount.text.toString().toDoubleOrNull() ?: 0.0
            val desc = etDesc.text.toString().trim()
            if (amount <= 0.0) {
                etAmount.error = "Enter a valid amount"
                etAmount.requestFocus()
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.addExpense(
                    storeId = storeId,
                    category = selectedCategory,
                    amount = amount,
                    description = desc.ifBlank { selectedCategory }
                )
                if (!isAdded) return@launch
                if (res.isSuccess) {
                    dialog.dismiss()
                    Toast.makeText(
                        requireContext(),
                        "Expense saved (${PosRepository.formatPeso(amount)}).",
                        Toast.LENGTH_SHORT
                    ).show()
                    loadAllData()
                } else {
                    btnSave.isEnabled = true
                    btnSave.text = "Save Expense"
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not save expense."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun confirmDeleteExpense(item: PosExpenseItem) {
        if (!isOwner) return
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Delete Expense",
            message = "Remove ${item.category} expense of ${PosRepository.formatPeso(item.amount)}?",
            positiveButtonText = "Delete",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = PosRepository.deleteExpense(item.id)
                    if (!isAdded) return@launch
                    if (res.isSuccess) {
                        Toast.makeText(requireContext(), "Expense deleted.", Toast.LENGTH_SHORT).show()
                        loadAllData()
                    } else {
                        Toast.makeText(
                            requireContext(),
                            UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not delete expense."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }
}
