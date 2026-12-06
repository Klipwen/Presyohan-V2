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
    private var canViewExpenses: Boolean = true

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var btnSegUtang: AppCompatButton
    private lateinit var btnSegExpenses: AppCompatButton
    private lateinit var sectionUtang: LinearLayout
    private lateinit var sectionExpenses: LinearLayout

    private lateinit var tvTotalUtangCollectibles: TextView
    private lateinit var tvUtangActiveAccounts: TextView
    private lateinit var etSearchCustomer: EditText
    private lateinit var rvUtangList: RecyclerView
    private lateinit var layoutUtangEmpty: View

    private lateinit var tvExpensesTodayAmount: TextView
    private lateinit var tvExpensesMonthAmount: TextView
    private lateinit var rvExpensesList: RecyclerView
    private lateinit var layoutExpensesEmpty: View

    private lateinit var utangAdapter: PosUtangAdapter
    private lateinit var expenseAdapter: PosExpenseAdapter

    private val allUtang = mutableListOf<PosUtangItem>()
    private val allExpenses = mutableListOf<PosExpenseItem>()
    private var searchQuery: String = ""

    companion object {
        fun newInstance(storeId: String, canViewExpenses: Boolean = true): PosListaFragment {
            return PosListaFragment().apply {
                arguments = Bundle().apply {
                    putString("STORE_ID", storeId)
                    putBoolean("CAN_VIEW_EXPENSES", canViewExpenses)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            storeId = it.getString("STORE_ID") ?: ""
            canViewExpenses = it.getBoolean("CAN_VIEW_EXPENSES", true)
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

    private fun initViews(root: View) {
        swipeRefresh = root.findViewById(R.id.swipeRefreshPosLista)
        btnSegUtang = root.findViewById(R.id.btnSegUtang)
        btnSegExpenses = root.findViewById(R.id.btnSegExpenses)
        sectionUtang = root.findViewById(R.id.sectionUtang)
        sectionExpenses = root.findViewById(R.id.sectionExpenses)

        tvTotalUtangCollectibles = root.findViewById(R.id.tvTotalUtangCollectibles)
        tvUtangActiveAccounts = root.findViewById(R.id.tvUtangActiveAccounts)
        etSearchCustomer = root.findViewById(R.id.etSearchCustomer)
        rvUtangList = root.findViewById(R.id.rvUtangList)
        layoutUtangEmpty = root.findViewById(R.id.layoutUtangEmpty)

        tvExpensesTodayAmount = root.findViewById(R.id.tvExpensesTodayAmount)
        tvExpensesMonthAmount = root.findViewById(R.id.tvExpensesMonthAmount)
        rvExpensesList = root.findViewById(R.id.rvExpensesList)
        layoutExpensesEmpty = root.findViewById(R.id.layoutExpensesEmpty)

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadAllData() }

        // Enforce cashier role restrictions: hide Store Expenses for employees
        val hostAllowsFinancials = (activity as? PosHomeActivity)?.canViewFinancials ?: canViewExpenses
        canViewExpenses = canViewExpenses && hostAllowsFinancials
        if (!canViewExpenses) {
            btnSegExpenses.visibility = View.GONE
            sectionExpenses.visibility = View.GONE
        }

        btnSegUtang.setOnClickListener { showUtangSection() }
        btnSegExpenses.setOnClickListener {
            if (canViewExpenses) {
                showExpensesSection()
            } else {
                Toast.makeText(
                    requireContext(),
                    "Owners and managers only.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        rvUtangList.layoutManager = LinearLayoutManager(requireContext())
        utangAdapter = PosUtangAdapter(emptyList()) { item ->
            showSettleUtangDialog(item)
        }
        rvUtangList.adapter = utangAdapter

        rvExpensesList.layoutManager = LinearLayoutManager(requireContext())
        expenseAdapter = PosExpenseAdapter(emptyList()) { item ->
            confirmDeleteExpense(item)
        }
        rvExpensesList.adapter = expenseAdapter

        etSearchCustomer.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                applyUtangFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        root.findViewById<AppCompatButton>(R.id.btnAddUtang)?.setOnClickListener {
            showAddUtangDialog()
        }

        root.findViewById<AppCompatButton>(R.id.btnRecordExpense)?.setOnClickListener {
            if (canViewExpenses) {
                showAddExpenseDialog()
            }
        }
    }

    fun loadAllData() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            val utangRes = PosRepository.fetchUtangList(storeId, includeSettled = false)
            val expensesRes = if (canViewExpenses) {
                PosRepository.fetchExpenses(storeId)
            } else {
                Result.success(emptyList())
            }
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            if (utangRes.isSuccess) {
                allUtang.clear()
                allUtang.addAll(utangRes.getOrDefault(emptyList()))
                updateUtangSummary()
                applyUtangFilter()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(utangRes.exceptionOrNull(), "Could not load Listahan."),
                    Toast.LENGTH_SHORT
                ).show()
            }

            if (canViewExpenses && expensesRes.isSuccess) {
                allExpenses.clear()
                allExpenses.addAll(expensesRes.getOrDefault(emptyList()))
                updateExpensesSummary()
                expenseAdapter.updateData(allExpenses.toList())
                layoutExpensesEmpty.visibility = if (allExpenses.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun updateUtangSummary() {
        val total = allUtang.sumOf { it.balance }
        tvTotalUtangCollectibles.text = PosRepository.formatPeso(total)
        val count = allUtang.size
        tvUtangActiveAccounts.text = "$count ${if (count == 1) "Account" else "Accounts"}"
    }

    private fun applyUtangFilter() {
        val filtered = if (searchQuery.isBlank()) {
            allUtang.toList()
        } else {
            allUtang.filter {
                it.customerName.contains(searchQuery, ignoreCase = true) ||
                    it.phone.contains(searchQuery, ignoreCase = true) ||
                    (it.note?.contains(searchQuery, ignoreCase = true) == true)
            }
        }
        utangAdapter.updateData(filtered)
        layoutUtangEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateExpensesSummary() {
        val todayTotal = allExpenses
            .filter { PosRepository.isSameLocalDay(it.rawExpenseDate) }
            .sumOf { it.amount }
        val monthTotal = allExpenses
            .filter { PosRepository.isSameLocalMonth(it.rawExpenseDate) }
            .sumOf { it.amount }
        tvExpensesTodayAmount.text = PosRepository.formatPeso(todayTotal)
        tvExpensesMonthAmount.text = "Month: ${PosRepository.formatPeso(monthTotal)}"
    }

    private fun showUtangSection() {
        btnSegUtang.setBackgroundResource(R.drawable.bg_pos_pill_active)
        btnSegUtang.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.white))

        btnSegExpenses.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
        btnSegExpenses.setTextColor(Color.parseColor("#64748B"))

        sectionUtang.visibility = View.VISIBLE
        sectionExpenses.visibility = View.GONE
    }

    private fun showExpensesSection() {
        btnSegExpenses.setBackgroundResource(R.drawable.bg_pos_pill_active)
        btnSegExpenses.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.white))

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

        var selectedSukiUid: String? = null
        var isSuki = false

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
            val name = etName.text.toString().trim()
            val phone = etPhone.text.toString().trim()
            val amount = etAmount.text.toString().toDoubleOrNull() ?: 0.0
            val note = etNote.text.toString().trim()

            if (name.isBlank()) {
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
                    customerUserId = selectedSukiUid,
                    isSuki = isSuki,
                    amount = amount,
                    note = note.takeIf { it.isNotBlank() }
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

        // Load previous partial payments asynchronously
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
                    val tvLeft = TextView(requireContext()).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        text = "${PosRepository.formatPaymentMethodLabel(pay.paymentMethod)} - ${pay.createdAt}"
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
                        "Utang fully paid!"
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
        if (!canViewExpenses) return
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
