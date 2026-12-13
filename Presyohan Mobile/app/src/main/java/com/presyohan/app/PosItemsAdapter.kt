package com.presyohan.app

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

class PosItemsAdapter(
    private var items: List<PosProductItem>,
    private var canManageItems: Boolean = true,
    private var inventoryEnabled: Boolean = false,
    private val getCartQuantity: (String) -> Int = { 0 },
    private val onAddToCartClick: (PosProductItem) -> Unit,
    private val onRemoveFromCartClick: (PosProductItem) -> Unit = {},
    private val onEditQuantityClick: (PosProductItem, Int) -> Unit = { _, _ -> },
    private val onEditItemClick: (PosProductItem) -> Unit = {},
    private val onRestockClick: (PosProductItem) -> Unit
) : RecyclerView.Adapter<PosItemsAdapter.ProductViewHolder>() {

    class ProductViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvProductName: TextView = view.findViewById(R.id.tvProductName)
        val tvProductDescription: TextView = view.findViewById(R.id.tvProductDescription)
        val tvProductPriceUnit: TextView = view.findViewById(R.id.tvProductPriceUnit)
        val tvStockCount: TextView = view.findViewById(R.id.tvStockCount)
        val tvLowStockBadge: TextView = view.findViewById(R.id.tvLowStockBadge)
        val pbStockLevel: ProgressBar = view.findViewById(R.id.pbStockLevel)
        val btnQuickEdit: TextView = view.findViewById(R.id.btnQuickEdit)
        val btnQuickRestock: TextView = view.findViewById(R.id.btnQuickRestock)
        val layoutStockHeader: View = view.findViewById(R.id.layoutStockHeader)
        val btnAddToCart: LinearLayout = view.findViewById(R.id.btnAddToCart)
        val layoutCartStepper: LinearLayout = view.findViewById(R.id.layoutCartStepper)
        val btnCartMinus: TextView = view.findViewById(R.id.btnCartMinus)
        val tvCartQty: TextView = view.findViewById(R.id.tvCartQty)
        val btnCartPlus: TextView = view.findViewById(R.id.btnCartPlus)
        var lastProgressDrawableRes: Int = 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProductViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_pos_product, parent, false)
        return ProductViewHolder(view)
    }

    override fun onBindViewHolder(holder: ProductViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context

        holder.tvProductName.text = item.name
        holder.tvProductDescription.text = item.description.ifBlank { item.category }

        val pricePart = String.format(Locale.US, "₱%,.2f", item.price)
        if (item.unit.isNotBlank()) {
            val fullText = "$pricePart  |  ${item.unit}"
            val styled = SpannableString(fullText)
            styled.setSpan(
                ForegroundColorSpan(Color.parseColor("#64748B")),
                pricePart.length,
                fullText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            styled.setSpan(
                StyleSpan(Typeface.NORMAL),
                pricePart.length,
                fullText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            holder.tvProductPriceUnit.text = styled
        } else {
            holder.tvProductPriceUnit.text = pricePart
        }

        val inCartQty = getCartQuantity(item.id)
        if (inCartQty > 0) {
            holder.btnAddToCart.visibility = View.GONE
            holder.layoutCartStepper.visibility = View.VISIBLE
            holder.tvCartQty.text = inCartQty.toString()
        } else {
            holder.btnAddToCart.visibility = View.VISIBLE
            holder.layoutCartStepper.visibility = View.GONE
        }

        holder.btnAddToCart.setOnClickListener { onAddToCartClick(item) }
        holder.btnCartPlus.setOnClickListener { onAddToCartClick(item) }
        holder.btnCartMinus.setOnClickListener { onRemoveFromCartClick(item) }
        holder.tvCartQty.setOnClickListener { onEditQuantityClick(item, inCartQty) }

        if (!inventoryEnabled) {
            // Inventory Management is OFF: hide all stock counts, badges, progress bars, and Restock actions
            holder.tvStockCount.visibility = View.GONE
            holder.tvLowStockBadge.visibility = View.GONE
            holder.pbStockLevel.visibility = View.GONE
            holder.btnQuickRestock.visibility = View.GONE
            holder.btnQuickRestock.setOnClickListener(null)
            holder.layoutStockHeader.isClickable = false
            holder.layoutStockHeader.setOnClickListener(null)

            if (canManageItems) {
                holder.layoutStockHeader.visibility = View.VISIBLE
                holder.btnQuickEdit.visibility = View.VISIBLE
                holder.btnQuickEdit.setOnClickListener { onEditItemClick(item) }
            } else {
                holder.layoutStockHeader.visibility = View.GONE
                holder.btnQuickEdit.visibility = View.GONE
                holder.btnQuickEdit.setOnClickListener(null)
            }
            return
        }

        // Inventory Management is ON: show stock counts, status badges, proximity bar, and Restock
        holder.layoutStockHeader.visibility = View.VISIBLE
        holder.tvStockCount.visibility = View.VISIBLE
        holder.pbStockLevel.visibility = View.VISIBLE

        val stockNoun = if (item.stockCurrent == 1) "stock" else "stocks"
        holder.tvStockCount.text = String.format(Locale.US, "%,d %s", item.stockCurrent, stockNoun)

        // Strict Presyohan theme stock status & proximity bar (zero harsh red)
        val progressDrawableRes: Int
        when (item.stockStatus) {
            PosStockStatus.OUT_OF_STOCK -> {
                holder.tvStockCount.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                holder.tvLowStockBadge.visibility = View.VISIBLE
                holder.tvLowStockBadge.text = "OUT OF STOCK"
                holder.tvLowStockBadge.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                holder.tvLowStockBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                progressDrawableRes = R.drawable.bg_pos_stock_progress
            }
            PosStockStatus.LOW_STOCK -> {
                holder.tvStockCount.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
                holder.tvLowStockBadge.visibility = View.VISIBLE
                holder.tvLowStockBadge.text = "LOW STOCK"
                holder.tvLowStockBadge.setBackgroundResource(R.drawable.bg_pos_badge_sync_pending)
                holder.tvLowStockBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
                progressDrawableRes = R.drawable.bg_pos_stock_progress_warning
            }
            PosStockStatus.NEAR_LOW -> {
                holder.tvStockCount.setTextColor(Color.parseColor("#D97706"))
                holder.tvLowStockBadge.visibility = View.VISIBLE
                holder.tvLowStockBadge.text = "NEAR LOW"
                holder.tvLowStockBadge.setBackgroundResource(R.drawable.bg_pos_badge_low_stock)
                holder.tvLowStockBadge.setTextColor(Color.parseColor("#D97706"))
                progressDrawableRes = R.drawable.bg_pos_stock_progress_near_low
            }
            PosStockStatus.IN_STOCK -> {
                holder.tvStockCount.setTextColor(Color.parseColor("#334155"))
                holder.tvLowStockBadge.visibility = View.GONE
                progressDrawableRes = R.drawable.bg_pos_stock_progress
            }
        }

        if (holder.lastProgressDrawableRes != progressDrawableRes) {
            holder.pbStockLevel.progressDrawable = ContextCompat.getDrawable(ctx, progressDrawableRes)?.mutate()
            holder.lastProgressDrawableRes = progressDrawableRes
        }
        val targetPercent = item.stockBarPercent
        holder.pbStockLevel.progress = 0
        holder.pbStockLevel.progress = targetPercent

        if (canManageItems) {
            holder.btnQuickEdit.visibility = View.VISIBLE
            holder.btnQuickRestock.visibility = View.VISIBLE
            holder.btnQuickEdit.setOnClickListener { onEditItemClick(item) }
            holder.btnQuickRestock.setOnClickListener { onRestockClick(item) }
            holder.layoutStockHeader.isClickable = true
            holder.layoutStockHeader.setOnClickListener { onRestockClick(item) }
        } else {
            holder.btnQuickEdit.visibility = View.GONE
            holder.btnQuickRestock.visibility = View.GONE
            holder.btnQuickEdit.setOnClickListener(null)
            holder.btnQuickRestock.setOnClickListener(null)
            holder.layoutStockHeader.isClickable = false
            holder.layoutStockHeader.setOnClickListener(null)
        }
    }

    override fun getItemCount(): Int = items.size

    fun setCanManageItems(allowed: Boolean) {
        if (canManageItems != allowed) {
            canManageItems = allowed
            notifyDataSetChanged()
        }
    }

    fun setInventoryEnabled(enabled: Boolean) {
        if (inventoryEnabled != enabled) {
            inventoryEnabled = enabled
            notifyDataSetChanged()
        }
    }

    fun updateData(newItems: List<PosProductItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
