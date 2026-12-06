package com.presyohan.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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

class PosTransactionsFragment : Fragment() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var canManageOrders: Boolean = true

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var tvTxTotalSales: TextView
    private lateinit var tvTxCountBadge: TextView
    private lateinit var layoutTxExportRow: View
    private lateinit var btnExportExcel: AppCompatButton
    private lateinit var btnExportPdf: AppCompatButton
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

    companion object {
        fun newInstance(
            storeId: String,
            storeName: String = "Store",
            branchName: String? = null,
            canManageOrders: Boolean = true
        ): PosTransactionsFragment {
            return PosTransactionsFragment().apply {
                arguments = Bundle().apply {
                    putString("STORE_ID", storeId)
                    putString("STORE_NAME", storeName)
                    putString("BRANCH_NAME", branchName)
                    putBoolean("CAN_MANAGE_ORDERS", canManageOrders)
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
            canManageOrders = it.getBoolean("CAN_MANAGE_ORDERS", true)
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

    private fun initViews(root: View) {
        swipeRefresh = root.findViewById(R.id.swipeRefreshPosTransactions)
        tvTxTotalSales = root.findViewById(R.id.tvTxTotalSales)
        tvTxCountBadge = root.findViewById(R.id.tvTxCountBadge)
        layoutTxExportRow = root.findViewById(R.id.layoutTxExportRow)
        btnExportExcel = root.findViewById(R.id.btnExportExcel)
        btnExportPdf = root.findViewById(R.id.btnExportPdf)
        rvTransactions = root.findViewById(R.id.rvTransactions)
        layoutTxEmpty = root.findViewById(R.id.layoutTxEmpty)

        chipFilterAll = root.findViewById(R.id.chipFilterAll)
        chipFilterCash = root.findViewById(R.id.chipFilterCash)
        chipFilterGCash = root.findViewById(R.id.chipFilterGCash)
        chipFilterUtang = root.findViewById(R.id.chipFilterUtang)
        chipFilterPendingSync = root.findViewById(R.id.chipFilterPendingSync)

        val hostAllows = (activity as? PosHomeActivity)?.canViewFinancials ?: canManageOrders
        canManageOrders = canManageOrders && hostAllows
        layoutTxExportRow.visibility = if (canManageOrders) View.VISIBLE else View.GONE

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadTransactions() }

        adapter = PosTransactionsAdapter(
            items = emptyList(),
            onViewReceiptClick = { item -> openReceiptModal(item) },
            onRetrySyncClick = { retryOfflineSync() }
        )
        rvTransactions.layoutManager = LinearLayoutManager(requireContext())
        rvTransactions.adapter = adapter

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

        btnExportExcel.setOnClickListener { exportExcel() }
        btnExportPdf.setOnClickListener { exportPdf() }
    }

    fun loadTransactions() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosRepository.fetchTransactions(requireContext(), storeId, limit = 150)
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            if (res.isSuccess) {
                rawOrders = res.getOrDefault(emptyList())
                allTransactions = rawOrders.map { PosRepository.toTransactionItem(it) }
                updateSummaryAndChips()
                applyFilter()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not load transactions."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun updateSummaryAndChips() {
        val completedOnly = allTransactions.filter { it.status == "completed" }
        val totalSales = completedOnly.sumOf { it.totalAmount }
        tvTxTotalSales.text = PosRepository.formatPeso(totalSales)
        tvTxCountBadge.text =
            "${completedOnly.size} ${if (completedOnly.size == 1) "Receipt" else "Receipts"}"

        val cashCount = allTransactions.count { it.paymentMethod.equals("Cash", ignoreCase = true) }
        val gcashCount = allTransactions.count { it.paymentMethod.equals("GCash", ignoreCase = true) }
        val utangCount = allTransactions.count { it.paymentMethod.equals("Utang", ignoreCase = true) }
        val unsyncedCount = allTransactions.count { it.isPendingSync }

        chipFilterAll.text = "All (${allTransactions.size})"
        chipFilterCash.text = "Cash ($cashCount)"
        chipFilterGCash.text = "GCash ($gcashCount)"
        chipFilterUtang.text = "Utang ($utangCount)"
        chipFilterPendingSync.text = "Unsynced ($unsyncedCount)"
    }

    private fun applyFilter() {
        val filtered = when (activeFilter) {
            "CASH" -> allTransactions.filter { it.paymentMethod.equals("Cash", ignoreCase = true) }
            "GCASH" -> allTransactions.filter { it.paymentMethod.equals("GCash", ignoreCase = true) }
            "UTANG" -> allTransactions.filter { it.paymentMethod.equals("Utang", ignoreCase = true) }
            "UNSYNCED" -> allTransactions.filter { it.isPendingSync }
            else -> allTransactions
        }
        adapter.updateList(filtered)
        layoutTxEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setActiveChip(selected: TextView) {
        val chips = listOf(chipFilterAll, chipFilterCash, chipFilterGCash, chipFilterUtang, chipFilterPendingSync)
        for (chip in chips) {
            if (chip == selected) {
                chip.setBackgroundResource(R.drawable.bg_pos_pill_active)
                chip.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.white))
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

        val allowVoid = canManageOrders &&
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

    private fun exportExcel() {
        if (rawOrders.isEmpty()) {
            Toast.makeText(requireContext(), "No transactions to export.", Toast.LENGTH_SHORT).show()
            return
        }
        btnExportExcel.isEnabled = false
        btnExportExcel.text = "Exporting..."
        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosExportHelper.exportTransactionsToExcel(
                context = requireContext(),
                storeName = storeName,
                branchName = branchName,
                orders = rawOrders
            )
            if (!isAdded) return@launch
            btnExportExcel.isEnabled = true
            btnExportExcel.text = "Export Excel"
            if (res.isSuccess) {
                Toast.makeText(
                    requireContext(),
                    "Excel saved to Downloads.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not export Excel."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun exportPdf() {
        if (rawOrders.isEmpty()) {
            Toast.makeText(requireContext(), "No transactions to export.", Toast.LENGTH_SHORT).show()
            return
        }
        btnExportPdf.isEnabled = false
        btnExportPdf.text = "Exporting..."
        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosExportHelper.exportTransactionsToPdf(
                context = requireContext(),
                storeName = storeName,
                branchName = branchName,
                orders = rawOrders
            )
            if (!isAdded) return@launch
            btnExportPdf.isEnabled = true
            btnExportPdf.text = "Export PDF"
            if (res.isSuccess) {
                val (_, uri) = res.getOrThrow()
                Toast.makeText(requireContext(), "PDF saved to Downloads.", Toast.LENGTH_SHORT).show()
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "Share POS Sales Report"))
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not export PDF."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}
