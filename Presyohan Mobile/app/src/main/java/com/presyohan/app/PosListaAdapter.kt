package com.presyohan.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

class PosUtangAdapter(
    private var items: List<PosUtangItem>,
    private val onSettleClick: (PosUtangItem) -> Unit
) : RecyclerView.Adapter<PosUtangAdapter.UtangViewHolder>() {

    class UtangViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvInitials: TextView = view.findViewById(R.id.tvUtangInitials)
        val tvName: TextView = view.findViewById(R.id.tvUtangCustomerName)
        val tvSukiBadge: TextView = view.findViewById(R.id.tvUtangSukiBadge)
        val tvPhone: TextView = view.findViewById(R.id.tvUtangPhone)
        val tvAmount: TextView = view.findViewById(R.id.tvUtangAmount)
        val tvLastDate: TextView = view.findViewById(R.id.tvUtangLastDate)
        val btnSettle: AppCompatButton = view.findViewById(R.id.btnSettleUtang)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UtangViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_pos_utang, parent, false)
        return UtangViewHolder(view)
    }

    override fun onBindViewHolder(holder: UtangViewHolder, position: Int) {
        val item = items[position]
        val parts = item.customerName.trim().split(" ").filter { it.isNotBlank() }
        val initials = if (parts.size >= 2) {
            "${parts[0].take(1)}${parts[1].take(1)}".uppercase(Locale.ROOT)
        } else {
            item.customerName.take(2).uppercase(Locale.ROOT)
        }
        holder.tvInitials.text = initials.ifBlank { "CU" }
        holder.tvName.text = item.customerName
        holder.tvSukiBadge.visibility = if (item.isSuki) View.VISIBLE else View.GONE

        val subLine = when {
            item.phone.isNotBlank() && !item.note.isNullOrBlank() -> "${item.phone}  |  ${item.note}"
            item.phone.isNotBlank() -> item.phone
            !item.note.isNullOrBlank() -> item.note
            else -> "No phone registered"
        }
        holder.tvPhone.text = subLine
        holder.tvAmount.text = PosRepository.formatPeso(item.balance)

        holder.tvLastDate.text = if (item.amountPaid > 0) {
            "Paid ${PosRepository.formatPeso(item.amountPaid)} of ${PosRepository.formatPeso(item.totalCredit)}  |  ${item.lastDate}"
        } else {
            "Updated: ${item.lastDate}"
        }

        holder.btnSettle.setOnClickListener { onSettleClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<PosUtangItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}

class PosExpenseAdapter(
    private var items: List<PosExpenseItem>,
    private val onLongClick: ((PosExpenseItem) -> Unit)? = null
) : RecyclerView.Adapter<PosExpenseAdapter.ExpenseViewHolder>() {

    class ExpenseViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvCategory: TextView = view.findViewById(R.id.tvExpenseCategory)
        val tvDescription: TextView = view.findViewById(R.id.tvExpenseDescription)
        val tvDate: TextView = view.findViewById(R.id.tvExpenseDate)
        val tvAmount: TextView = view.findViewById(R.id.tvExpenseAmount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExpenseViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_pos_expense, parent, false)
        return ExpenseViewHolder(view)
    }

    override fun onBindViewHolder(holder: ExpenseViewHolder, position: Int) {
        val item = items[position]
        holder.tvCategory.text = item.category
        holder.tvDescription.text = item.description.ifBlank { item.category }
        holder.tvDate.text = item.date
        holder.tvAmount.text = String.format(Locale.US, "- ₱ %,.2f", item.amount)

        holder.itemView.setOnLongClickListener {
            onLongClick?.invoke(item)
            onLongClick != null
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<PosExpenseItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
