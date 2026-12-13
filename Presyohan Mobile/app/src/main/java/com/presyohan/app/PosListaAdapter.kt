package com.presyohan.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.CircleCropTransformation
import java.util.Locale

class PosUtangAdapter(
    private var items: List<PosUtangItem>,
    private val canSettle: (PosUtangItem) -> Boolean,
    private val showOwnerOnlyHint: (PosUtangItem) -> Boolean,
    private val onSettleClick: (PosUtangItem) -> Unit
) : RecyclerView.Adapter<PosUtangAdapter.UtangViewHolder>() {

    class UtangViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivAvatar: ImageView = view.findViewById(R.id.ivUtangAvatar)
        val tvInitials: TextView = view.findViewById(R.id.tvUtangInitials)
        val tvName: TextView = view.findViewById(R.id.tvUtangCustomerName)
        val tvSukiBadge: TextView = view.findViewById(R.id.tvUtangSukiBadge)
        val tvStaffBadge: TextView = view.findViewById(R.id.tvUtangStaffBadge)
        val tvAttribution: TextView = view.findViewById(R.id.tvUtangAttribution)
        val tvPhone: TextView = view.findViewById(R.id.tvUtangPhone)
        val tvBalanceLabel: TextView = view.findViewById(R.id.tvUtangBalanceLabel)
        val tvAmount: TextView = view.findViewById(R.id.tvUtangAmount)
        val layoutProgress: View = view.findViewById(R.id.layoutUtangProgress)
        val pbPaymentProgress: ProgressBar = view.findViewById(R.id.pbUtangPaymentProgress)
        val tvLastDate: TextView = view.findViewById(R.id.tvUtangLastDate)
        val tvStatusPill: TextView = view.findViewById(R.id.tvUtangStatusPill)
        val tvOwnerOnlyHint: TextView = view.findViewById(R.id.tvUtangOwnerOnlyHint)
        val btnSettle: AppCompatButton = view.findViewById(R.id.btnSettleUtang)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UtangViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_pos_utang, parent, false)
        return UtangViewHolder(view)
    }

    override fun onBindViewHolder(holder: UtangViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context

        if (item.isSelfUtang) {
            holder.tvInitials.visibility = View.GONE
            holder.ivAvatar.visibility = View.VISIBLE
            val avatarSource: Any = item.staffAvatarUrl?.takeIf { it.isNotBlank() } ?: R.drawable.avatar_default
            holder.ivAvatar.load(avatarSource) {
                placeholder(R.drawable.avatar_default)
                error(R.drawable.avatar_default)
                fallback(R.drawable.avatar_default)
                transformations(CircleCropTransformation())
            }
        } else {
            holder.ivAvatar.visibility = View.GONE
            holder.tvInitials.visibility = View.VISIBLE
            val parts = item.customerName.trim().split(" ").filter { it.isNotBlank() }
            val initials = if (parts.size >= 2) {
                "${parts[0].take(1)}${parts[1].take(1)}".uppercase(Locale.ROOT)
            } else {
                item.customerName.take(2).uppercase(Locale.ROOT)
            }
            holder.tvInitials.text = initials.ifBlank { "CU" }
        }
        holder.tvName.text = item.customerName

        holder.tvSukiBadge.visibility = if (item.isSuki && !item.isSelfUtang) View.VISIBLE else View.GONE
        holder.tvStaffBadge.visibility = if (item.isSelfUtang) View.VISIBLE else View.GONE

        val recorder = item.recordedByName.ifBlank { "Staff" }
        holder.tvAttribution.text = "Recorded by: $recorder  |  ${item.lastDate}"

        val extraInfo = listOfNotNull(
            item.phone.takeIf { it.isNotBlank() },
            item.note?.takeIf { it.isNotBlank() }
        ).joinToString("  |  ")
        if (extraInfo.isNotBlank()) {
            holder.tvPhone.visibility = View.VISIBLE
            holder.tvPhone.text = extraInfo
        } else {
            holder.tvPhone.visibility = View.GONE
        }

        val isSettled = item.status.equals("settled", ignoreCase = true) || item.balance <= 0.0
        if (isSettled) {
            holder.tvBalanceLabel.text = "Total Paid"
            holder.tvAmount.text = PosRepository.formatPeso(item.totalCredit)
            holder.tvAmount.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_teal))
        } else {
            holder.tvBalanceLabel.text = "Balance"
            holder.tvAmount.text = PosRepository.formatPeso(item.balance)
            holder.tvAmount.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
        }

        // Thin payment progress bar when partially paid
        if (!isSettled && item.amountPaid > 0.0 && item.totalCredit > 0.0) {
            holder.layoutProgress.visibility = View.VISIBLE
            val pct = ((item.amountPaid / item.totalCredit) * 100.0).toInt().coerceIn(5, 100)
            holder.pbPaymentProgress.progressDrawable =
                ContextCompat.getDrawable(ctx, R.drawable.bg_pos_stock_progress)?.mutate()
            holder.pbPaymentProgress.progress = 0
            holder.pbPaymentProgress.progress = pct
        } else {
            holder.layoutProgress.visibility = View.GONE
        }

        holder.tvLastDate.text = when {
            isSettled -> "Settled  |  ${item.lastDate}"
            item.amountPaid > 0.0 -> "Paid ${PosRepository.formatPeso(item.amountPaid)} of ${PosRepository.formatPeso(item.totalCredit)}"
            else -> "Total credit: ${PosRepository.formatPeso(item.totalCredit)}"
        }

        when {
            isSettled -> {
                holder.tvStatusPill.visibility = View.VISIBLE
                holder.tvOwnerOnlyHint.visibility = View.GONE
                holder.btnSettle.visibility = View.GONE
            }
            canSettle(item) -> {
                holder.tvStatusPill.visibility = View.GONE
                holder.tvOwnerOnlyHint.visibility = View.GONE
                holder.btnSettle.visibility = View.VISIBLE
                holder.btnSettle.setOnClickListener { onSettleClick(item) }
            }
            showOwnerOnlyHint(item) -> {
                holder.tvStatusPill.visibility = View.GONE
                holder.tvOwnerOnlyHint.visibility = View.VISIBLE
                holder.btnSettle.visibility = View.GONE
            }
            else -> {
                holder.tvStatusPill.visibility = View.GONE
                holder.tvOwnerOnlyHint.visibility = View.GONE
                holder.btnSettle.visibility = View.GONE
            }
        }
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
        val byPart = if (item.loggedByName.isNotBlank()) "By: ${item.loggedByName}  |  " else ""
        holder.tvDate.text = "$byPart${item.date}"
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
