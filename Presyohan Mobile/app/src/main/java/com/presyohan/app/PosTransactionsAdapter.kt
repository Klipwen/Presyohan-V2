package com.presyohan.app

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class PosTransactionsAdapter(
    private var items: List<PosTransactionItem>,
    private val onViewReceiptClick: (PosTransactionItem) -> Unit,
    private val onRetrySyncClick: ((PosTransactionItem) -> Unit)? = null
) : RecyclerView.Adapter<PosTransactionsAdapter.TransactionViewHolder>() {

    class TransactionViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvOrderId: TextView = view.findViewById(R.id.tvTxOrderId)
        val tvTimestamp: TextView = view.findViewById(R.id.tvTxTimestamp)
        val tvPaymentBadge: TextView = view.findViewById(R.id.tvTxPaymentBadge)
        val tvSyncPendingBadge: TextView = view.findViewById(R.id.tvTxSyncPendingBadge)
        val tvItemsSummary: TextView = view.findViewById(R.id.tvTxItemsSummary)
        val tvTotalAmount: TextView = view.findViewById(R.id.tvTxTotalAmount)
        val btnViewReceipt: AppCompatButton = view.findViewById(R.id.btnViewReceipt)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TransactionViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_pos_transaction, parent, false)
        return TransactionViewHolder(view)
    }

    override fun onBindViewHolder(holder: TransactionViewHolder, position: Int) {
        val item = items[position]
        holder.tvOrderId.text = item.orderId
        holder.tvTimestamp.text = item.timestamp
        holder.tvItemsSummary.text = item.itemsSummary
        holder.tvTotalAmount.text = PosRepository.formatPeso(item.totalAmount)

        val ctx = holder.itemView.context
        when {
            item.status.equals("cancelled", ignoreCase = true) -> {
                holder.tvPaymentBadge.text = "${item.paymentMethod} (Voided)"
                holder.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                holder.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
            }
            item.paymentMethod.equals("Utang", ignoreCase = true) -> {
                holder.tvPaymentBadge.text = if (!item.customerName.isNullOrBlank()) {
                    "Utang - ${item.customerName}"
                } else {
                    "Utang (Credited)"
                }
                holder.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_badge_utang)
                holder.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
            }
            else -> {
                holder.tvPaymentBadge.text = "${item.paymentMethod} (Paid)"
                holder.tvPaymentBadge.setBackgroundResource(R.drawable.bg_pos_badge_paid)
                holder.tvPaymentBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_teal))
            }
        }

        if (item.isPendingSync) {
            holder.tvSyncPendingBadge.visibility = View.VISIBLE
            holder.tvSyncPendingBadge.setOnClickListener {
                onRetrySyncClick?.invoke(item)
            }
        } else {
            holder.tvSyncPendingBadge.visibility = View.GONE
            holder.tvSyncPendingBadge.setOnClickListener(null)
        }

        holder.btnViewReceipt.setOnClickListener {
            onViewReceiptClick(item)
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateList(newList: List<PosTransactionItem>) {
        items = newList
        notifyDataSetChanged()
    }
}
