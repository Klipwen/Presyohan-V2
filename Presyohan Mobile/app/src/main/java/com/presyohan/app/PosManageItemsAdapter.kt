package com.presyohan.app

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

/**
 * Category-grouped adapter for POS Manage Items & Fast Restock,
 * reusing Standard Manage Items' yellow-pill category header and numbered card layout.
 */
class PosManageItemsAdapter(
    private val isOwner: Boolean,
    private val pendingInputs: MutableMap<String, String>,
    private val selectedIds: MutableSet<String>,
    private val onEditClick: (PosProductItem) -> Unit,
    private val onDeleteClick: (PosProductItem) -> Unit,
    private val onSingleRestockClick: (PosProductItem) -> Unit,
    private val onCategoryRenameClick: (String) -> Unit,
    private val onCategoryDeleteClick: (String) -> Unit,
    private val onAddItemInCategoryClick: (String) -> Unit,
    private val onLongSelectProduct: (PosProductItem) -> Unit,
    private val onLongSelectCategory: (String) -> Unit,
    private val onSelectionChanged: () -> Unit,
    private val onPendingRestockChanged: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_CATEGORY_HEADER = 0
        private const val TYPE_PRODUCT_MANAGE = 1
        private const val TYPE_PRODUCT_FAST_RESTOCK = 2
    }

    private sealed class FlatRow {
        data class CategoryHeader(
            val categoryName: String,
            val categoryNumber: Int,
            val itemCount: Int
        ) : FlatRow()

        data class ProductRow(
            val product: PosProductItem,
            val productNumber: Int
        ) : FlatRow()
    }

    private var rawItems: List<PosProductItem> = emptyList()
    private var flatRows: List<FlatRow> = emptyList()

    var isFastRestockMode: Boolean = false
        private set
    var isAddStockMode: Boolean = true // true = Add (+), false = Set Exact (=)
        private set
    var isSelectionMode: Boolean = false
        private set
    var inventoryEnabled: Boolean = false
        private set

    class CategoryHeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val divider: View = view.findViewById(R.id.categoryDivider)
        val textCatNumber: TextView = view.findViewById(R.id.textCategoryNumber)
        val textCatName: TextView = view.findViewById(R.id.textCategoryName)
        val textCount: TextView = view.findViewById(R.id.textCategoryItemCount)
        val layoutNormal: View = view.findViewById(R.id.layoutNormalActions)
        val btnRename: View = view.findViewById(R.id.btnRenameCategory)
        val btnDelete: View = view.findViewById(R.id.btnDeleteCategory)
        val checkbox: ImageView = view.findViewById(R.id.checkboxCategory)
        val btnAddItem: View = view.findViewById(R.id.btnAddItemCategory)
    }

    class ManageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val rootCard: View = view.findViewById(R.id.cardManageProductRoot)
        val textNumber: TextView = view.findViewById(R.id.textProductNumber)
        val textName: TextView = view.findViewById(R.id.textProductName)
        val iconGlobe: ImageView = view.findViewById(R.id.iconPublicGlobe)
        val textDescription: TextView = view.findViewById(R.id.textProductDescription)
        val textPrice: TextView = view.findViewById(R.id.textProductPrice)
        val textUnit: TextView = view.findViewById(R.id.textProductUnit)
        val tvStockBadge: TextView = view.findViewById(R.id.tvManageStockBadge)
        val layoutNormalActions: View = view.findViewById(R.id.layoutNormalActions)
        val btnEdit: View = view.findViewById(R.id.btnEditProduct)
        val btnDelete: View = view.findViewById(R.id.btnDeleteProduct)
        val checkbox: ImageView = view.findViewById(R.id.checkboxProduct)

        val layoutStockSection: View = view.findViewById(R.id.layoutManageStockSection)
        val tvStockCount: TextView = view.findViewById(R.id.tvManageStockCount)
        val tvAlertThreshold: TextView = view.findViewById(R.id.tvManageAlertThreshold)
        val btnRestock: TextView = view.findViewById(R.id.btnManageItemRestock)
        val pbStockBar: ProgressBar = view.findViewById(R.id.pbManageStockBar)
    }

    class FastRestockViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val rootCard: View = view.findViewById(R.id.cardFastRestockRoot)
        val tvNumber: TextView = view.findViewById(R.id.tvRestockRowNumber)
        val tvName: TextView = view.findViewById(R.id.tvRestockRowName)
        val tvMeta: TextView = view.findViewById(R.id.tvRestockRowMeta)
        val tvPreview: TextView = view.findViewById(R.id.tvRestockRowStockPreview)
        val tvStatusTag: TextView = view.findViewById(R.id.tvRestockRowStatusTag)
        val etQty: EditText = view.findViewById(R.id.etFastRestockQty)
        val btnReset: ImageView = view.findViewById(R.id.btnFastRestockReset)
        var textWatcher: TextWatcher? = null
    }

    override fun getItemViewType(position: Int): Int {
        return when (flatRows[position]) {
            is FlatRow.CategoryHeader -> TYPE_CATEGORY_HEADER
            is FlatRow.ProductRow -> if (isFastRestockMode) TYPE_PRODUCT_FAST_RESTOCK else TYPE_PRODUCT_MANAGE
        }
    }

    override fun getItemCount(): Int = flatRows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_CATEGORY_HEADER -> CategoryHeaderViewHolder(
                inflater.inflate(R.layout.item_manage_category_header, parent, false)
            )
            TYPE_PRODUCT_FAST_RESTOCK -> FastRestockViewHolder(
                inflater.inflate(R.layout.item_pos_fast_restock, parent, false)
            )
            else -> ManageViewHolder(
                inflater.inflate(R.layout.item_pos_manage_product, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = flatRows[position]) {
            is FlatRow.CategoryHeader -> bindCategoryHeader(holder as CategoryHeaderViewHolder, row)
            is FlatRow.ProductRow -> {
                if (holder is FastRestockViewHolder) {
                    bindFastRestock(holder, row.product, row.productNumber)
                } else if (holder is ManageViewHolder) {
                    bindManageProduct(holder, row.product, row.productNumber)
                }
            }
        }
    }

    private fun bindCategoryHeader(h: CategoryHeaderViewHolder, header: FlatRow.CategoryHeader) {
        h.textCatNumber.text = header.categoryNumber.toString()
        h.textCatName.text = header.categoryName
        h.textCount.text = "${header.itemCount} ${if (header.itemCount == 1) "item" else "items"}"
        h.divider.visibility = if (header.categoryNumber == 1) View.GONE else View.VISIBLE

        val isUncategorized = header.categoryName.equals("Uncategorized", ignoreCase = true)

        when {
            isFastRestockMode -> {
                h.layoutNormal.visibility = View.GONE
                h.checkbox.visibility = View.GONE
                h.btnAddItem.visibility = View.GONE
                h.itemView.setOnClickListener(null)
                h.itemView.setOnLongClickListener(null)
            }
            isSelectionMode -> {
                h.layoutNormal.visibility = View.GONE
                h.btnAddItem.visibility = View.GONE
                h.checkbox.visibility = View.VISIBLE

                val catProducts = productsInCategory(header.categoryName)
                val allSelected = catProducts.isNotEmpty() && catProducts.all { selectedIds.contains(it.id) }
                h.checkbox.setImageResource(
                    if (allSelected) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked
                )
                h.itemView.setOnClickListener {
                    if (allSelected) {
                        catProducts.forEach { selectedIds.remove(it.id) }
                    } else {
                        catProducts.forEach { selectedIds.add(it.id) }
                    }
                    notifyDataSetChanged()
                    onSelectionChanged()
                }
                h.itemView.setOnLongClickListener(null)
            }
            else -> {
                h.checkbox.visibility = View.GONE
                h.btnAddItem.visibility = View.VISIBLE
                h.layoutNormal.visibility = if (isUncategorized) View.GONE else View.VISIBLE
                h.btnDelete.visibility = if (isOwner && !isUncategorized) View.VISIBLE else View.GONE
                h.itemView.setOnClickListener(null)

                h.btnRename.setOnClickListener { onCategoryRenameClick(header.categoryName) }
                h.btnDelete.setOnClickListener { if (isOwner) onCategoryDeleteClick(header.categoryName) }
                h.btnAddItem.setOnClickListener {
                    onAddItemInCategoryClick(if (isUncategorized) "" else header.categoryName)
                }
                h.itemView.setOnLongClickListener {
                    onLongSelectCategory(header.categoryName)
                    true
                }
            }
        }
    }

    private fun bindManageProduct(h: ManageViewHolder, item: PosProductItem, number: Int) {
        val ctx = h.itemView.context
        h.textNumber.text = number.toString()
        h.textName.text = item.name
        h.iconGlobe.visibility = if (item.isPublic) View.VISIBLE else View.GONE
        h.textDescription.text = item.description.ifBlank { "No description" }
        h.textPrice.text = PosRepository.formatPeso(item.price)
        h.textUnit.text = item.unit.ifBlank { "1pc" }

        if (!inventoryEnabled) {
            h.tvStockBadge.visibility = View.GONE
            h.layoutStockSection.visibility = View.GONE
        } else {
            h.layoutStockSection.visibility = View.VISIBLE
            val stockWord = if (item.stockCurrent == 1) "stock" else "stocks"
            h.tvStockCount.text = String.format(Locale.US, "%,d %s", item.stockCurrent, stockWord)
            h.tvAlertThreshold.text = "Alert at ${item.lowStockThreshold}"
            h.btnRestock.visibility = if (isSelectionMode) View.GONE else View.VISIBLE

            val barDrawableRes = when (item.stockStatus) {
                PosStockStatus.OUT_OF_STOCK -> {
                    h.tvStockBadge.visibility = View.VISIBLE
                    h.tvStockBadge.text = "OUT OF STOCK"
                    h.tvStockBadge.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                    h.tvStockBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                    R.drawable.bg_pos_stock_progress
                }
                PosStockStatus.LOW_STOCK -> {
                    h.tvStockBadge.visibility = View.VISIBLE
                    h.tvStockBadge.text = "LOW STOCK"
                    h.tvStockBadge.setBackgroundResource(R.drawable.bg_pos_badge_sync_pending)
                    h.tvStockBadge.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
                    R.drawable.bg_pos_stock_progress_warning
                }
                PosStockStatus.NEAR_LOW -> {
                    h.tvStockBadge.visibility = View.VISIBLE
                    h.tvStockBadge.text = "NEAR LOW"
                    h.tvStockBadge.setBackgroundResource(R.drawable.bg_pos_badge_low_stock)
                    h.tvStockBadge.setTextColor(android.graphics.Color.parseColor("#D97706"))
                    R.drawable.bg_pos_stock_progress_near_low
                }
                PosStockStatus.IN_STOCK -> {
                    h.tvStockBadge.visibility = View.GONE
                    R.drawable.bg_pos_stock_progress
                }
            }
            h.pbStockBar.progressDrawable = ContextCompat.getDrawable(ctx, barDrawableRes)?.mutate()
            h.pbStockBar.progress = 0
            h.pbStockBar.progress = item.stockBarPercent
        }

        if (isSelectionMode) {
            h.layoutNormalActions.visibility = View.GONE
            h.checkbox.visibility = View.VISIBLE
            val checked = selectedIds.contains(item.id)
            h.checkbox.setImageResource(
                if (checked) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked
            )
            h.rootCard.setBackgroundResource(
                if (checked) R.drawable.bg_pos_summary_cream else R.drawable.bg_card_unselected
            )
            h.rootCard.setOnClickListener {
                if (!selectedIds.remove(item.id)) {
                    selectedIds.add(item.id)
                }
                notifyDataSetChanged()
                onSelectionChanged()
            }
            h.rootCard.setOnLongClickListener(null)
        } else {
            h.layoutNormalActions.visibility = View.VISIBLE
            h.btnDelete.visibility = if (isOwner) View.VISIBLE else View.GONE
            h.checkbox.visibility = View.GONE
            h.rootCard.setBackgroundResource(R.drawable.bg_card_unselected)

            h.rootCard.setOnClickListener { onEditClick(item) }
            h.btnEdit.setOnClickListener { onEditClick(item) }
            h.btnDelete.setOnClickListener { if (isOwner) onDeleteClick(item) }
            h.btnRestock.setOnClickListener { onSingleRestockClick(item) }
            h.rootCard.setOnLongClickListener {
                onLongSelectProduct(item)
                true
            }
        }
    }

    private fun bindFastRestock(h: FastRestockViewHolder, item: PosProductItem, number: Int) {
        val ctx = h.itemView.context
        h.tvNumber.text = number.toString()
        h.tvName.text = item.name
        val unitText = item.unit.ifBlank { "1pc" }
        h.tvMeta.text = "$unitText  |  ${PosRepository.formatPeso(item.price)}"

        h.textWatcher?.let { h.etQty.removeTextChangedListener(it) }
        h.textWatcher = null

        val savedInput = pendingInputs[item.id] ?: ""
        if (h.etQty.text.toString() != savedInput) {
            h.etQty.setText(savedInput)
            h.etQty.setSelection(savedInput.length)
        }
        h.etQty.hint = if (isAddStockMode) "+0" else item.stockCurrent.toString()

        fun applyRowPreview(raw: String) {
            val parsed = raw.trim().toIntOrNull()
            val targetStock = computeTargetStock(item.stockCurrent, parsed, isAddStockMode)
            val isChanged = targetStock != null && targetStock != item.stockCurrent

            if (isChanged && targetStock != null) {
                val diff = targetStock - item.stockCurrent
                val diffText = if (diff >= 0) "+$diff" else "$diff"
                h.tvPreview.text = String.format(
                    Locale.US,
                    "%,d -> %,d stocks (%s)",
                    item.stockCurrent,
                    targetStock,
                    diffText
                )
                h.tvPreview.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_teal))
                h.rootCard.setBackgroundResource(R.drawable.bg_pos_summary_cream)
                h.btnReset.visibility = View.VISIBLE
                h.tvStatusTag.visibility = View.GONE
            } else {
                val stockWord = if (item.stockCurrent == 1) "stock" else "stocks"
                h.tvPreview.text = String.format(Locale.US, "%,d %s", item.stockCurrent, stockWord)
                h.tvPreview.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                h.rootCard.setBackgroundResource(R.drawable.bg_card_unselected)
                h.btnReset.visibility = if (raw.isNotEmpty()) View.VISIBLE else View.GONE

                when (item.stockStatus) {
                    PosStockStatus.OUT_OF_STOCK -> {
                        h.tvStatusTag.visibility = View.VISIBLE
                        h.tvStatusTag.text = "OUT"
                        h.tvStatusTag.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                        h.tvStatusTag.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_darkblue))
                    }
                    PosStockStatus.LOW_STOCK -> {
                        h.tvStatusTag.visibility = View.VISIBLE
                        h.tvStatusTag.text = "LOW"
                        h.tvStatusTag.setBackgroundResource(R.drawable.bg_pos_badge_sync_pending)
                        h.tvStatusTag.setTextColor(ContextCompat.getColor(ctx, R.color.presyo_orange))
                    }
                    PosStockStatus.NEAR_LOW -> {
                        h.tvStatusTag.visibility = View.VISIBLE
                        h.tvStatusTag.text = "NEAR LOW"
                        h.tvStatusTag.setBackgroundResource(R.drawable.bg_pos_badge_low_stock)
                        h.tvStatusTag.setTextColor(android.graphics.Color.parseColor("#D97706"))
                    }
                    PosStockStatus.IN_STOCK -> {
                        h.tvStatusTag.visibility = View.GONE
                    }
                }
            }
        }

        applyRowPreview(savedInput)

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val raw = s?.toString()?.trim() ?: ""
                if (raw.isEmpty()) {
                    pendingInputs.remove(item.id)
                } else {
                    pendingInputs[item.id] = raw
                }
                applyRowPreview(raw)
                onPendingRestockChanged()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        h.textWatcher = watcher
        h.etQty.addTextChangedListener(watcher)

        h.btnReset.setOnClickListener {
            pendingInputs.remove(item.id)
            h.etQty.setText("")
            applyRowPreview("")
            onPendingRestockChanged()
        }
    }

    private fun productsInCategory(categoryName: String): List<PosProductItem> {
        return rawItems.filter {
            val cat = it.category.trim().ifBlank { "Uncategorized" }
            cat.equals(categoryName.trim(), ignoreCase = true)
        }
    }

    private fun rebuildFlatRows() {
        val rows = mutableListOf<FlatRow>()
        val grouped = rawItems.groupBy { it.category.trim().ifBlank { "Uncategorized" } }
        val sortedCategories = grouped.keys.sortedBy { it.lowercase(Locale.US) }

        var catNumber = 1
        for (cat in sortedCategories) {
            val prods = grouped[cat].orEmpty().sortedBy { it.name.lowercase(Locale.US) }
            if (prods.isEmpty()) continue
            rows.add(FlatRow.CategoryHeader(cat, catNumber, prods.size))
            var prodNumber = 1
            for (p in prods) {
                rows.add(FlatRow.ProductRow(p, prodNumber))
                prodNumber++
            }
            catNumber++
        }
        flatRows = rows
        notifyDataSetChanged()
    }

    fun updateData(newItems: List<PosProductItem>) {
        rawItems = newItems
        rebuildFlatRows()
    }

    fun setFastRestockMode(enabled: Boolean) {
        if (isFastRestockMode == enabled) return
        isFastRestockMode = enabled
        if (enabled) {
            isSelectionMode = false
            selectedIds.clear()
        }
        notifyDataSetChanged()
    }

    fun setAddStockMode(addMode: Boolean) {
        if (isAddStockMode == addMode) return
        isAddStockMode = addMode
        notifyDataSetChanged()
    }

    fun setSelectionMode(enabled: Boolean) {
        isSelectionMode = enabled
        if (!enabled) selectedIds.clear()
        notifyDataSetChanged()
    }

    fun setInventoryEnabled(enabled: Boolean) {
        if (inventoryEnabled != enabled) {
            inventoryEnabled = enabled
            if (!enabled) {
                isFastRestockMode = false
            }
            notifyDataSetChanged()
        }
    }

    fun computeTargetStock(currentStock: Int, parsedInput: Int?, addMode: Boolean): Int? {
        if (parsedInput == null || parsedInput < 0) return null
        return if (addMode) {
            if (parsedInput == 0) null else (currentStock + parsedInput).coerceAtLeast(0)
        } else {
            parsedInput.coerceAtLeast(0)
        }
    }
}
