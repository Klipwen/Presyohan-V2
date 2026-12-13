package com.presyohan.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.recyclerview.widget.RecyclerView

class PosPendingOrdersAdapter(
    private var items: List<PosOrderRecord>,
    private var canDeleteOrder: (PosOrderRecord) -> Boolean = { true },
    private val onCheckoutClick: (PosOrderRecord) -> Unit,
    private val onDeleteClick: (PosOrderRecord) -> Unit
) : RecyclerView.Adapter<PosPendingOrdersAdapter.PendingViewHolder>() {

    class PendingViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvOrderNumber: TextView = view.findViewById(R.id.tvPendingOrderNumber)
        val tvOrderTime: TextView = view.findViewById(R.id.tvPendingOrderTime)
        val tvCustomerLabel: TextView = view.findViewById(R.id.tvPendingCustomerLabel)
        val tvOrderTotal: TextView = view.findViewById(R.id.tvPendingOrderTotal)
        val tvItemsSummary: TextView = view.findViewById(R.id.tvPendingItemsSummary)
        val btnCheckout: AppCompatButton = view.findViewById(R.id.btnPendingCheckout)
        val btnDelete: AppCompatButton = view.findViewById(R.id.btnPendingDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PendingViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_pos_pending_order, parent, false)
        return PendingViewHolder(view)
    }

    override fun onBindViewHolder(holder: PendingViewHolder, position: Int) {
        val order = items[position]
        holder.tvOrderNumber.text = order.orderNumber
        holder.tvOrderTime.text = PosRepository.formatTimestampShort(order.createdAt)
        holder.tvCustomerLabel.text = when {
            !order.customerName.isNullOrBlank() -> "Customer: ${order.customerName}"
            order.cashierName.isNotBlank() -> "Held by: ${order.cashierName}"
            else -> "Total amount"
        }
        holder.tvOrderTotal.text = PosRepository.formatPeso(order.totalAmount)
        holder.tvItemsSummary.text = PosRepository.buildItemsSummary(order.items)

        holder.btnCheckout.setOnClickListener { onCheckoutClick(order) }

        val allowDelete = canDeleteOrder(order)
        holder.btnDelete.visibility = if (allowDelete) View.VISIBLE else View.GONE
        holder.btnDelete.setOnClickListener {
            if (allowDelete) onDeleteClick(order)
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<PosOrderRecord>) {
        items = newItems
        notifyDataSetChanged()
    }
}
