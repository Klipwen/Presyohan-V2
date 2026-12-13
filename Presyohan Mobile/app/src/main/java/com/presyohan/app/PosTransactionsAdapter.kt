package com.presyohan.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.CircleCropTransformation

sealed class PosTxListRow {
    data class DateHeader(
        val dateKey: String,
        val label: String,
        val daySubtotal: Double,
        val count: Int,
        val isExpanded: Boolean
    ) : PosTxListRow()

    data class OrderRow(
        val item: PosTransactionItem
    ) : PosTxListRow()
}

class PosTransactionsAdapter(
    private var rows: List<PosTxListRow>,
    private val onViewReceiptClick: (PosTransactionItem) -> Unit,
    private val onRetrySyncClick: ((PosTransactionItem) -> Unit)? = null,
    private val onExpandStateChanged: ((allExpanded: Boolean, groupCount: Int) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ORDER = 1
    }

    private var groupedEntries: List<Pair<String, List<PosTransactionItem>>> = emptyList()
    private val expandedDateKeys = linkedSetOf<String>()
    private var hasInitializedExpansion = false

    class DateHeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvLabel: TextView = view.findViewById(R.id.tvTxDateHeaderLabel)
        val tvCount: TextView = view.findViewById(R.id.tvTxDateHeaderCount)
        val tvSubtotal: TextView = view.findViewById(R.id.tvTxDateHeaderSubtotal)
        val ivChevron: ImageView = view.findViewById(R.id.ivTxDateChevron)
    }

    class TransactionViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvOrderId: TextView = view.findViewById(R.id.tvTxOrderId)
        val tvTimestamp: TextView = view.findViewById(R.id.tvTxTimestamp)
        val tvPaymentBadge: TextView = view.findViewById(R.id.tvTxPaymentBadge)
        val tvSyncPendingBadge: TextView = view.findViewById(R.id.tvTxSyncPendingBadge)
        val ivCashierAvatar: ImageView = view.findViewById(R.id.ivTxCashierAvatar)
        val tvAttribution: TextView = view.findViewById(R.id.tvTxAttribution)
        val tvItemsSummary: TextView = view.findViewById(R.id.tvTxItemsSummary)
        val tvTotalAmount: TextView = view.findViewById(R.id.tvTxTotalAmount)
        val btnViewReceipt: AppCompatButton = view.findViewById(R.id.btnViewReceipt)
    }

    override fun getItemViewType(position: Int): Int {
        return when (rows[position]) {
            is PosTxListRow.DateHeader -> TYPE_HEADER
            is PosTxListRow.OrderRow -> TYPE_ORDER
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            DateHeaderViewHolder(inflater.inflate(R.layout.item_pos_transaction_date_header, parent, false))
        } else {
            TransactionViewHolder(inflater.inflate(R.layout.item_pos_transaction, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is PosTxListRow.DateHeader -> {
                val h = holder as DateHeaderViewHolder
                h.tvLabel.text = row.label
                val orderWord = if (row.count == 1) "order" else "orders"
                h.tvCount.text = "${row.count} $orderWord"
                h.tvSubtotal.text = PosRepository.formatPeso(row.daySubtotal)
                h.ivChevron.rotation = if (row.isExpanded) 90f else 0f
                h.itemView.setOnClickListener {
                    toggleDateGroup(row.dateKey)
                }
            }
            is PosTxListRow.OrderRow -> {
                val h = holder as TransactionViewHolder
                val item = row.item
                val ctx = h.itemView.context

                h.tvOrderId.text = item.orderId
                h.tvTimestamp.text = item.timeOnlyLabel.ifBlank { item.timestamp }
                h.tvItemsSummary.text = item.itemsSummary
                h.tvTotalAmount.text = PosRepository.formatPeso(item.totalAmount)

                val avatarSource: Any = item.cashierAvatarUrl?.takeIf { it.isNotBlank() } ?: R.drawable.avatar_default
                h.ivCashierAvatar.load(avatarSource) {
                    placeholder(R.drawable.avatar_default)
                    error(R.drawable.avatar_default)
                    fallback(R.drawable.avatar_default)
                    transformations(CircleCropTransformation())
                }

                val cashierName = item.cashierName.ifBlank { "Staff" }
                val roleLabel = PosRepository.formatRoleDisplay(item.cashierRole)
                h.tvAttribution.text = if (item.paymentMethod.equals("Utang", ignoreCase = true) && !item.customerName.isNullOrBlank()) {
                    "Customer: ${item.customerName}  |  By: $cashierName ($roleLabel)"
                } else {
                    "By: $cashierName ($roleLabel)"
                }

                when {
                    item.status.equals("cancelled", ignoreCase = true) -> {
                        h.tvPaymentBadge.text = "${item.paymentMethod} (Voided)"
                        h.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                        h.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                    }
                    item.paymentMethod.equals("Utang", ignoreCase = true) -> {
                        h.tvPaymentBadge.text = "Utang"
                        h.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_badge_utang)
                        h.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
                    }
                    else -> {
                        h.tvPaymentBadge.text = "${item.paymentMethod} (Paid)"
                        h.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_badge_paid)
                        h.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_teal))
                    }
                }

                if (item.isPendingSync) {
                    h.tvSyncPendingBadge.visibility = View.VISIBLE
                    h.tvSyncPendingBadge.setOnClickListener {
                        onRetrySyncClick?.invoke(item)
                    }
                } else {
                    h.tvSyncPendingBadge.visibility = View.GONE
                    h.tvSyncPendingBadge.setOnClickListener(null)
                }

                h.btnViewReceipt.setOnClickListener {
                    onViewReceiptClick(item)
                }
            }
        }
    }

    override fun getItemCount(): Int = rows.size

    fun updateGrouped(transactions: List<PosTransactionItem>) {
        val grouped = linkedMapOf<String, MutableList<PosTransactionItem>>()
        transactions.forEach { tx ->
            val key = tx.dateKey.ifBlank { PosRepository.todayDateKey() }
            grouped.getOrPut(key) { mutableListOf() }.add(tx)
        }

        groupedEntries = grouped.entries
            .sortedByDescending { it.key }
            .map { it.key to it.value.toList() }

        val validKeys = groupedEntries.map { it.first }.toSet()
        expandedDateKeys.retainAll(validKeys)

        // Default: keep ONLY the most recent day open so scrolling stays clean and compact
        if (groupedEntries.isNotEmpty() && (!hasInitializedExpansion || expandedDateKeys.isEmpty())) {
            expandedDateKeys.clear()
            expandedDateKeys.add(groupedEntries.first().first)
            hasInitializedExpansion = true
        }

        rebuildVisibleRows()
    }

    fun toggleDateGroup(dateKey: String) {
        if (!expandedDateKeys.remove(dateKey)) {
            expandedDateKeys.add(dateKey)
        }
        rebuildVisibleRows()
    }

    fun areAllExpanded(): Boolean {
        return groupedEntries.isNotEmpty() && groupedEntries.all { it.first in expandedDateKeys }
    }

    fun toggleExpandCollapseAll() {
        if (groupedEntries.isEmpty()) return
        if (areAllExpanded()) {
            expandedDateKeys.clear()
            expandedDateKeys.add(groupedEntries.first().first)
        } else {
            expandedDateKeys.clear()
            groupedEntries.forEach { expandedDateKeys.add(it.first) }
        }
        rebuildVisibleRows()
    }

    private fun rebuildVisibleRows() {
        val nextRows = mutableListOf<PosTxListRow>()
        groupedEntries.forEach { (dateKey, dayItems) ->
            val daySubtotal = dayItems
                .filter { it.status.equals("completed", ignoreCase = true) }
                .sumOf { it.totalAmount }
            val expanded = dateKey in expandedDateKeys
            nextRows.add(
                PosTxListRow.DateHeader(
                    dateKey = dateKey,
                    label = PosRepository.formatDateHeaderLabel(dateKey),
                    daySubtotal = daySubtotal,
                    count = dayItems.size,
                    isExpanded = expanded
                )
            )
            if (expanded) {
                dayItems.forEach { tx ->
                    nextRows.add(PosTxListRow.OrderRow(tx))
                }
            }
        }
        rows = nextRows
        notifyDataSetChanged()
        onExpandStateChanged?.invoke(areAllExpanded(), groupedEntries.size)
    }
}
