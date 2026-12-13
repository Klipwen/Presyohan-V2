package com.presyohan.app

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListPopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.UUID

/**
 * POS Add Multiple Items screen redesigned to match Standard Add Multiple Items
 * (category-grouped accordion, pill inputs, curved SELECT CATEGORY bottom dock),
 * with direct Save Items (no Smart Mode / Import / Review) and optional POS stock fields
 * whenever Inventory Management is turned ON for the store.
 */
class PosAddMultipleItemsActivity : AppCompatActivity() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var initialCategory: String = ""
    private var defaultLowStockThreshold: Int = 10
    private var inventoryEnabled: Boolean = false
    private var hasAutoOpenedCategoryMenu: Boolean = false

    private lateinit var rootView: View
    private lateinit var layoutPosBatchHeader: View
    private lateinit var tvSubHeaderTitle: TextView
    private lateinit var tvBatchStoreSubtitle: TextView
    private lateinit var btnSaveBatchItems: MaterialButton

    private lateinit var layoutBatchInventoryDefaults: View
    private lateinit var etBatchDefaultStock: EditText
    private lateinit var etBatchDefaultLowAlert: EditText
    private lateinit var btnBatchApplyDefaults: AppCompatButton

    private lateinit var rvBatchDraftItems: RecyclerView
    private lateinit var layoutStickyHeader: View
    private lateinit var tvStickyCategoryName: TextView
    private lateinit var btnStickyAddItemInner: AppCompatButton
    private lateinit var layoutBatchEmptyState: View
    private lateinit var layoutSelectCategoryBottom: View
    private lateinit var btnSelectCategoryBottom: AppCompatButton
    private lateinit var loadingOverlay: View

    private val validationUseCase = ImportValidationUseCase()
    private val existingProducts = mutableListOf<DbProduct>()
    private val existingProductKeys = mutableMapOf<String, DbProduct>()
    private val categoryIdByName = linkedMapOf<String, String>()

    private val localCategories = mutableListOf<DraftCategory>()
    private val expandedCategoryIds = mutableSetOf<String>()

    private sealed class BatchListItem {
        data class Header(val category: DraftCategory) : BatchListItem()
        data class Row(val category: DraftCategory, val item: DraftItem, val index: Int) : BatchListItem()
    }

    private val flatItems = mutableListOf<BatchListItem>()
    private lateinit var batchAdapter: PosCategoryBatchAdapter

    @Serializable
    private data class AddedCategoryRow(val category_id: String, val name: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_add_multiple_items)
        loadingOverlay = LoadingOverlayHelper.attach(this)

        storeId = intent.getStringExtra("storeId") ?: ""
        storeName = intent.getStringExtra("storeName") ?: "Store"
        branchName = intent.getStringExtra("branchName")
        initialCategory = intent.getStringExtra("defaultCategory") ?: ""
        inventoryEnabled = intent.getBooleanExtra("inventoryEnabled", false)

        if (storeId.isBlank()) {
            finish()
            return
        }

        initViews()
        setupBackNavigation()
        loadStoreContext()
    }

    private fun initViews() {
        rootView = findViewById(R.id.rootPosBatchAdd)
        layoutPosBatchHeader = findViewById(R.id.layoutPosBatchHeader)
        tvSubHeaderTitle = findViewById(R.id.tvSubHeaderTitle)
        tvBatchStoreSubtitle = findViewById(R.id.tvBatchStoreSubtitle)
        btnSaveBatchItems = findViewById(R.id.btnSaveBatchItems)

        layoutBatchInventoryDefaults = findViewById(R.id.layoutBatchInventoryDefaults)
        etBatchDefaultStock = findViewById(R.id.etBatchDefaultStock)
        etBatchDefaultLowAlert = findViewById(R.id.etBatchDefaultLowAlert)
        btnBatchApplyDefaults = findViewById(R.id.btnBatchApplyDefaults)

        rvBatchDraftItems = findViewById(R.id.rvBatchDraftItems)
        layoutStickyHeader = findViewById(R.id.layoutStickyHeader)
        tvStickyCategoryName = findViewById(R.id.tvStickyCategoryName)
        btnStickyAddItemInner = findViewById(R.id.btnStickyAddItemInner)
        layoutBatchEmptyState = findViewById(R.id.layoutBatchEmptyState)
        layoutSelectCategoryBottom = findViewById(R.id.layoutSelectCategoryBottom)
        btnSelectCategoryBottom = findViewById(R.id.btnSelectCategoryBottom)

        PosWindowInsetsHelper.applySystemBarInsets(
            rootView = rootView,
            topViews = listOf(layoutPosBatchHeader),
            bottomPaddingViews = listOf(layoutSelectCategoryBottom),
            includeImeOnBottom = true
        )

        val branchLabel = branchName?.takeIf { it.isNotBlank() } ?: "Main Branch"
        tvBatchStoreSubtitle.text = "$storeName | $branchLabel"

        findViewById<View>(R.id.btnBackPosBatchAdd).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        batchAdapter = PosCategoryBatchAdapter()
        rvBatchDraftItems.layoutManager = LinearLayoutManager(this)
        rvBatchDraftItems.adapter = batchAdapter
        rvBatchDraftItems.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                updateStickyHeader()
            }
        })

        btnBatchApplyDefaults.setOnClickListener {
            if (!inventoryEnabled) return@setOnClickListener
            val stockVal = (etBatchDefaultStock.text.toString().trim().toIntOrNull() ?: 0).coerceAtLeast(0)
            val alertVal = (etBatchDefaultLowAlert.text.toString().trim().toIntOrNull()
                ?: defaultLowStockThreshold).coerceAtLeast(0)
            localCategories.forEach { cat ->
                cat.items.forEachIndexed { idx, item ->
                    cat.items[idx] = item.copy(stockQuantity = stockVal, lowStockThreshold = alertVal)
                }
            }
            rebuildFlatItems()
            batchAdapter.notifyDataSetChanged()
            Toast.makeText(this, "Applied stock defaults to all items.", Toast.LENGTH_SHORT).show()
        }

        btnSelectCategoryBottom.setOnClickListener { showCategorySelectorMenu() }
        btnSaveBatchItems.setOnClickListener { saveBatchItems() }

        layoutBatchInventoryDefaults.visibility = if (inventoryEnabled) View.VISIBLE else View.GONE
        updateHeaderCountsAndSaveState()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hasAnyEnteredText()) {
                    ReusableDialogHelper.showCustomDialog(
                        context = this@PosAddMultipleItemsActivity,
                        title = "Discard Draft Items?",
                        message = "The items you have typed have not been saved yet and will be lost.",
                        positiveButtonText = "Cancel",
                        positiveAction = {},
                        negativeButtonText = "Discard All",
                        negativeAction = { finish() }
                    )
                } else {
                    finish()
                }
            }
        })
    }

    private fun loadStoreContext() {
        lifecycleScope.launch {
            inventoryEnabled = PosRepository.fetchStoreInventoryEnabled(storeId)
            defaultLowStockThreshold = PosRepository.fetchStoreDefaultLowStock(storeId)
            if (isFinishing || isDestroyed) return@launch

            layoutBatchInventoryDefaults.visibility = if (inventoryEnabled) View.VISIBLE else View.GONE
            etBatchDefaultLowAlert.setText(defaultLowStockThreshold.toString())

            val cats = validationUseCase.fetchExistingCategories(storeId)
            val prods = validationUseCase.fetchExistingProducts(storeId)
            if (isFinishing || isDestroyed) return@launch

            existingProducts.clear()
            existingProducts.addAll(prods)
            existingProductKeys.clear()
            prods.forEach { p ->
                existingProductKeys[ImportDraftKeys.productKey(p.name, p.description, p.unit)] = p
            }

            categoryIdByName.clear()
            cats.sortedBy { it.name.lowercase(Locale.US) }.forEach { c ->
                categoryIdByName[c.name] = c.id
            }

            if (localCategories.isEmpty()) {
                if (initialCategory.isNotBlank() && !initialCategory.equals("ALL", ignoreCase = true)) {
                    selectCategory(initialCategory)
                } else {
                    rebuildFlatItems()
                    batchAdapter.notifyDataSetChanged()
                    updateHeaderCountsAndSaveState()
                    if (!hasAutoOpenedCategoryMenu) {
                        hasAutoOpenedCategoryMenu = true
                        btnSelectCategoryBottom.post {
                            if (!isFinishing && !isDestroyed) showCategorySelectorMenu()
                        }
                    }
                }
            } else {
                batchAdapter.notifyDataSetChanged()
                updateHeaderCountsAndSaveState()
            }
        }
    }

    private fun showCategorySelectorMenu() {
        val listPopupWindow = ListPopupWindow(this)
        listPopupWindow.anchorView = btnSelectCategoryBottom

        val cats = categoryIdByName.keys.sortedBy { it.lowercase(Locale.US) }.toMutableList()
        cats.add("+ Add Category")

        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, cats)
        listPopupWindow.setAdapter(adapter)
        listPopupWindow.setOnItemClickListener { _, _, position, _ ->
            val selected = cats[position]
            listPopupWindow.dismiss()
            if (selected == "+ Add Category") {
                showAddCategoryDialog()
            } else {
                selectCategory(selected)
            }
        }
        listPopupWindow.show()
    }

    private fun showAddCategoryDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_new_category, null)
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val input = view.findViewById<EditText>(R.id.inputCategory)
        val btnAdd = view.findViewById<Button>(R.id.btnAdd)
        val btnBack = view.findViewById<Button>(R.id.btnBack)
        view.findViewById<TextView>(R.id.title)?.text = "Add Category"

        btnBack.setOnClickListener { dialog.dismiss() }
        btnAdd.setOnClickListener {
            val newCat = input.text.toString().trim().uppercase(Locale.US)
            if (newCat.isBlank()) {
                input.error = "Enter a category name"
                return@setOnClickListener
            }
            btnAdd.isEnabled = false
            lifecycleScope.launch {
                try {
                    val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                    val totalDistinctCats = (categoryIdByName.keys.map { it.uppercase(Locale.US) } +
                        localCategories.map { it.name.trim().uppercase(Locale.US) }).toSet().size
                    val alreadyExists = categoryIdByName.keys.any { it.equals(newCat, ignoreCase = true) }
                    if (!alreadyExists && totalDistinctCats >= tierInfo.categoriesPerStoreLimit) {
                        dialog.dismiss()
                        SubscriptionManager.showCapacityReachedDialog(
                            this@PosAddMultipleItemsActivity,
                            "Category",
                            tierInfo.categoriesPerStoreLimit
                        )
                        return@launch
                    }

                    val created = SupabaseProvider.client.postgrest.rpc(
                        "add_category",
                        buildJsonObject {
                            put("p_store_id", storeId)
                            put("p_name", newCat)
                        }
                    ).decodeList<AddedCategoryRow>().firstOrNull()

                    val finalName = created?.name ?: newCat
                    if (created != null) {
                        categoryIdByName[finalName] = created.category_id
                    }
                    dialog.dismiss()
                    selectCategory(finalName)
                } catch (e: Exception) {
                    btnAdd.isEnabled = true
                    Toast.makeText(
                        this@PosAddMultipleItemsActivity,
                        UiErrorFormatter.toUserMessage(e, "Could not add category."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun resolveCategoryId(catName: String): String? {
        return categoryIdByName.entries
            .firstOrNull { it.key.equals(catName.trim(), ignoreCase = true) }
            ?.value
    }

    private fun createBlankItem(categoryName: String, categoryId: String?): DraftItem {
        val defStock = if (inventoryEnabled) {
            (etBatchDefaultStock.text.toString().trim().toIntOrNull() ?: 0).coerceAtLeast(0)
        } else {
            null
        }
        val defAlert = if (inventoryEnabled) {
            (etBatchDefaultLowAlert.text.toString().trim().toIntOrNull()
                ?: defaultLowStockThreshold).coerceAtLeast(0)
        } else {
            null
        }
        return DraftItem(
            draftItemId = "pos_item_${UUID.randomUUID()}",
            categoryId = categoryId,
            categoryName = categoryName,
            productName = "",
            description = null,
            unit = "",
            priceText = "",
            price = null,
            source = ImportSource.SIMPLE_MANUAL,
            validationStatus = ValidationStatus.INVALID,
            validationErrors = listOf(ValidationError.EMPTY_PRODUCT_NAME),
            isPublic = true,
            stockQuantity = defStock,
            lowStockThreshold = defAlert
        )
    }

    private fun selectCategory(catName: String) {
        val cleanName = catName.trim().uppercase(Locale.US)
        val catId = resolveCategoryId(cleanName)
        val existingIdx = localCategories.indexOfFirst { it.name.trim().equals(cleanName, ignoreCase = true) }

        val targetCat = if (existingIdx != -1) {
            localCategories[existingIdx].also {
                if (it.items.isEmpty()) {
                    it.items.add(createBlankItem(it.name, it.categoryId))
                }
            }
        } else {
            DraftCategory(
                draftCategoryId = "pos_cat_${UUID.randomUUID()}",
                categoryId = catId,
                name = cleanName,
                items = mutableListOf(createBlankItem(cleanName, catId))
            ).also { localCategories.add(it) }
        }

        expandedCategoryIds.clear()
        expandedCategoryIds.add(targetCat.draftCategoryId)
        rebuildFlatItems()
        batchAdapter.notifyDataSetChanged()

        val headerIndex = flatItems.indexOfFirst {
            it is BatchListItem.Header && it.category.draftCategoryId == targetCat.draftCategoryId
        }
        if (headerIndex != -1) {
            (rvBatchDraftItems.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(headerIndex, 0)
        }
        updateStickyHeader()
        updateHeaderCountsAndSaveState()
    }

    private fun isItemComplete(item: DraftItem): Boolean {
        val priceVal = item.priceText.trim().toDoubleOrNull()
        return item.productName.trim().isNotEmpty() && priceVal != null && priceVal >= 0.0
    }

    private fun isCategoryCompletedForAdd(category: DraftCategory): Boolean {
        return category.items.all { isItemComplete(it) }
    }

    private fun hasAnyEnteredText(): Boolean {
        return localCategories.any { cat ->
            cat.items.any { item ->
                item.productName.isNotBlank() ||
                    item.priceText.isNotBlank() ||
                    item.unit.isNotBlank() ||
                    !item.description.isNullOrBlank()
            }
        }
    }

    private fun rebuildFlatItems() {
        flatItems.clear()
        localCategories.forEach { cat ->
            flatItems.add(BatchListItem.Header(cat))
            if (expandedCategoryIds.contains(cat.draftCategoryId)) {
                cat.items.forEachIndexed { idx, item ->
                    flatItems.add(BatchListItem.Row(cat, item, idx))
                }
            }
        }
        layoutBatchEmptyState.visibility = if (localCategories.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateStickyHeader() {
        val lm = rvBatchDraftItems.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION || firstVisible >= flatItems.size) {
            layoutStickyHeader.visibility = View.GONE
            return
        }

        when (val topItem = flatItems[firstVisible]) {
            is BatchListItem.Header -> layoutStickyHeader.visibility = View.GONE
            is BatchListItem.Row -> {
                val category = topItem.category
                tvStickyCategoryName.text = "▼  ${category.name}"
                layoutStickyHeader.visibility = View.VISIBLE

                tvStickyCategoryName.setOnClickListener {
                    expandedCategoryIds.remove(category.draftCategoryId)
                    rebuildFlatItems()
                    batchAdapter.notifyDataSetChanged()
                    updateStickyHeader()
                }
                btnStickyAddItemInner.setOnClickListener {
                    addNewItemToCategory(category)
                }
            }
        }
    }

    private fun addNewItemToCategory(category: DraftCategory) {
        if (!isCategoryCompletedForAdd(category)) {
            Toast.makeText(this, "Fill in product name and price first.", Toast.LENGTH_SHORT).show()
            return
        }
        category.items.add(0, createBlankItem(category.name, category.categoryId))
        expandedCategoryIds.add(category.draftCategoryId)
        rebuildFlatItems()
        batchAdapter.notifyDataSetChanged()

        val headerIndex = flatItems.indexOfFirst {
            it is BatchListItem.Header && it.category.draftCategoryId == category.draftCategoryId
        }
        if (headerIndex != -1) {
            (rvBatchDraftItems.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(headerIndex, 0)
        }
        updateStickyHeader()
        updateHeaderCountsAndSaveState()
    }

    private fun updateHeaderCountsAndSaveState() {
        val totalCards = localCategories.sumOf { it.items.size }
        val validCount = localCategories.sumOf { cat -> cat.items.count { isItemComplete(it) } }
        tvSubHeaderTitle.text = "Total: $totalCards ${if (totalCards == 1) "Item" else "Items"}"

        val canSave = validCount > 0
        btnSaveBatchItems.isEnabled = canSave
        btnSaveBatchItems.alpha = if (canSave) 1.0f else 0.5f
    }

    private fun saveBatchItems() {
        currentFocus?.clearFocus()
        val categoriesToSave = mutableListOf<DraftCategory>()
        var newItemsToCreate = 0

        localCategories.forEach { cat ->
            val validItems = cat.items.filter { isItemComplete(it) }
            if (validItems.isEmpty()) return@forEach

            val cleanCatName = cat.name.trim().uppercase(Locale.US)
            val resolvedCatId = resolveCategoryId(cleanCatName) ?: cat.categoryId

            val mappedItems = validItems.map { raw ->
                val cleanName = raw.productName.trim()
                val cleanDesc = raw.description?.trim()?.ifBlank { null }
                val cleanUnit = raw.unit.trim().ifBlank { "1pc" }
                val priceVal = raw.priceText.trim().toDoubleOrNull() ?: 0.0
                val key = ImportDraftKeys.productKey(cleanName, cleanDesc, cleanUnit)
                val existing = existingProductKeys[key]
                if (existing == null) newItemsToCreate++

                val stockVal = if (inventoryEnabled) {
                    (raw.stockQuantity ?: etBatchDefaultStock.text.toString().trim().toIntOrNull() ?: 0)
                        .coerceAtLeast(0)
                } else {
                    null
                }
                val alertVal = if (inventoryEnabled) {
                    (raw.lowStockThreshold ?: etBatchDefaultLowAlert.text.toString().trim().toIntOrNull()
                        ?: defaultLowStockThreshold).coerceAtLeast(0)
                } else {
                    null
                }

                raw.copy(
                    categoryId = resolvedCatId,
                    categoryName = cleanCatName,
                    productId = existing?.id,
                    productName = cleanName,
                    description = cleanDesc,
                    unit = cleanUnit,
                    priceText = String.format(Locale.US, "%.2f", priceVal),
                    price = priceVal,
                    validationStatus = if (existing == null) ValidationStatus.NEW else ValidationStatus.UPDATE,
                    validationErrors = emptyList(),
                    stockQuantity = stockVal,
                    lowStockThreshold = alertVal
                )
            }.toMutableList()

            categoriesToSave.add(
                DraftCategory(
                    draftCategoryId = cat.draftCategoryId,
                    categoryId = resolvedCatId,
                    name = cleanCatName,
                    items = mappedItems
                )
            )
        }

        val totalToSave = categoriesToSave.sumOf { it.items.size }
        if (totalToSave == 0) {
            Toast.makeText(this, "Enter at least one item with name and price.", Toast.LENGTH_SHORT).show()
            return
        }

        btnSaveBatchItems.isEnabled = false
        btnSaveBatchItems.text = "Saving..."
        LoadingOverlayHelper.show(loadingOverlay)

        lifecycleScope.launch {
            try {
                val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                if (existingProducts.size + newItemsToCreate > tierInfo.itemsPerStoreLimit) {
                    LoadingOverlayHelper.hide(loadingOverlay)
                    btnSaveBatchItems.isEnabled = true
                    btnSaveBatchItems.text = "Save Items"
                    SubscriptionManager.showCapacityReachedDialog(
                        this@PosAddMultipleItemsActivity,
                        "Items",
                        tierInfo.itemsPerStoreLimit
                    )
                    return@launch
                }

                val session = DraftImportSession(
                    sessionId = UUID.randomUUID().toString(),
                    storeId = storeId,
                    storeName = storeName,
                    source = ImportSource.SIMPLE_MANUAL,
                    categories = categoriesToSave
                )

                val importManager = ImportManager(SupabaseImportRepository())
                val cache = categoryIdByName.toMutableMap()
                val result = importManager.performDraftImport(session, cache)

                if (isFinishing || isDestroyed) return@launch
                LoadingOverlayHelper.hide(loadingOverlay)

                if (result.savedCount > 0) {
                    val skipped = result.failures.size
                    val msg = if (skipped > 0) {
                        "Saved ${result.savedCount} items ($skipped skipped)."
                    } else {
                        "Saved ${result.savedCount} ${if (result.savedCount == 1) "item" else "items"}."
                    }
                    Toast.makeText(this@PosAddMultipleItemsActivity, msg, Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    btnSaveBatchItems.isEnabled = true
                    btnSaveBatchItems.text = "Save Items"
                    Toast.makeText(
                        this@PosAddMultipleItemsActivity,
                        "Could not save items. Please try again.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    LoadingOverlayHelper.hide(loadingOverlay)
                    btnSaveBatchItems.isEnabled = true
                    btnSaveBatchItems.text = "Save Items"
                    Toast.makeText(
                        this@PosAddMultipleItemsActivity,
                        UiErrorFormatter.toUserMessage(e, "Could not save items."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private inner class PosCategoryBatchAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val typeHeader = 0
        private val typeRow = 1

        override fun getItemViewType(position: Int): Int = when (flatItems[position]) {
            is BatchListItem.Header -> typeHeader
            is BatchListItem.Row -> typeRow
        }

        override fun getItemCount(): Int = flatItems.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == typeHeader) {
                HeaderVH(inflater.inflate(R.layout.item_simple_category_header, parent, false))
            } else {
                RowVH(inflater.inflate(R.layout.item_pos_draft_product, parent, false))
            }
        }

        inner class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
            val tvCategoryName: TextView = v.findViewById(R.id.tvCategoryName)
            val btnAddItemInner: AppCompatButton = v.findViewById(R.id.btnAddItemInner)
        }

        inner class RowVH(v: View) : RecyclerView.ViewHolder(v) {
            val tvRowIndex: TextView = v.findViewById(R.id.tvRowIndex)
            val cbMakePublic: CheckBox = v.findViewById(R.id.cbMakePublic)
            val btnDelete: ImageView = v.findViewById(R.id.btnDelete)
            val inputProductName: EditText = v.findViewById(R.id.inputProductName)
            val inputUnit: EditText = v.findViewById(R.id.inputUnit)
            val inputPrice: EditText = v.findViewById(R.id.inputPrice)
            val inputDescription: EditText = v.findViewById(R.id.inputDescription)
            val layoutInventoryRow: View = v.findViewById(R.id.layoutDraftInventoryRow)
            val inputStock: EditText = v.findViewById(R.id.inputStock)
            val inputLowAlert: EditText = v.findViewById(R.id.inputLowAlert)
            val tvErrorText: TextView = v.findViewById(R.id.tvErrorText)
            var watcher: TextWatcher? = null
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val entry = flatItems[position]) {
                is BatchListItem.Header -> bindHeader(holder as HeaderVH, entry.category)
                is BatchListItem.Row -> bindRow(holder as RowVH, entry)
            }
        }

        private fun bindHeader(h: HeaderVH, category: DraftCategory) {
            val isExpanded = expandedCategoryIds.contains(category.draftCategoryId)
            val arrow = if (isExpanded) "▼" else "▶"
            h.tvCategoryName.text = "$arrow  ${category.name} (${category.items.size})"

            h.tvCategoryName.setOnClickListener {
                val pos = h.adapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val target = (flatItems.getOrNull(pos) as? BatchListItem.Header)?.category ?: return@setOnClickListener
                if (expandedCategoryIds.contains(target.draftCategoryId)) {
                    expandedCategoryIds.remove(target.draftCategoryId)
                } else {
                    expandedCategoryIds.clear()
                    expandedCategoryIds.add(target.draftCategoryId)
                }
                rebuildFlatItems()
                notifyDataSetChanged()
                val headerIdx = flatItems.indexOfFirst {
                    it is BatchListItem.Header && it.category.draftCategoryId == target.draftCategoryId
                }
                if (headerIdx != -1) {
                    (rvBatchDraftItems.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(headerIdx, 0)
                }
                updateStickyHeader()
            }

            h.btnAddItemInner.setOnClickListener {
                val pos = h.adapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val target = (flatItems.getOrNull(pos) as? BatchListItem.Header)?.category ?: return@setOnClickListener
                addNewItemToCategory(target)
            }
        }

        private fun bindRow(h: RowVH, entry: BatchListItem.Row) {
            val category = entry.category
            val draftItem = entry.item

            h.watcher?.let { w ->
                h.inputProductName.removeTextChangedListener(w)
                h.inputUnit.removeTextChangedListener(w)
                h.inputPrice.removeTextChangedListener(w)
                h.inputDescription.removeTextChangedListener(w)
                h.inputStock.removeTextChangedListener(w)
                h.inputLowAlert.removeTextChangedListener(w)
            }
            h.watcher = null
            h.cbMakePublic.setOnCheckedChangeListener(null)

            h.tvRowIndex.text = "#${entry.index + 1}"
            h.inputProductName.setText(draftItem.productName)
            h.inputUnit.setText(draftItem.unit)
            h.inputPrice.setText(draftItem.priceText)
            h.inputDescription.setText(draftItem.description.orEmpty())

            h.layoutInventoryRow.visibility = if (inventoryEnabled) View.VISIBLE else View.GONE
            if (inventoryEnabled) {
                h.inputStock.setText(draftItem.stockQuantity?.toString() ?: "")
                h.inputLowAlert.setText(draftItem.lowStockThreshold?.toString() ?: defaultLowStockThreshold.toString())
            }

            h.cbMakePublic.isChecked = draftItem.isPublic
            h.cbMakePublic.setOnCheckedChangeListener { _, isChecked ->
                val curPos = h.adapterPosition
                val curEntry = flatItems.getOrNull(curPos) as? BatchListItem.Row ?: return@setOnCheckedChangeListener
                if (curEntry.index in curEntry.category.items.indices) {
                    curEntry.category.items[curEntry.index] =
                        curEntry.category.items[curEntry.index].copy(isPublic = isChecked)
                }
            }

            applyCardStyle(h, draftItem)

            h.btnDelete.setOnClickListener {
                val curPos = h.adapterPosition
                val curEntry = flatItems.getOrNull(curPos) as? BatchListItem.Row ?: return@setOnClickListener
                if (curEntry.index in curEntry.category.items.indices) {
                    curEntry.category.items.removeAt(curEntry.index)
                    if (curEntry.category.items.isEmpty()) {
                        localCategories.removeAll { it.draftCategoryId == curEntry.category.draftCategoryId }
                        expandedCategoryIds.remove(curEntry.category.draftCategoryId)
                    }
                    rebuildFlatItems()
                    notifyDataSetChanged()
                    updateStickyHeader()
                    updateHeaderCountsAndSaveState()
                }
            }

            val rowWatcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val curPos = h.adapterPosition
                    val curEntry = flatItems.getOrNull(curPos) as? BatchListItem.Row ?: return
                    if (curEntry.index !in curEntry.category.items.indices) return

                    val nameVal = h.inputProductName.text.toString()
                    val unitVal = h.inputUnit.text.toString()
                    val priceVal = h.inputPrice.text.toString()
                    val descVal = h.inputDescription.text.toString().trim().ifBlank { null }
                    val stockVal = if (inventoryEnabled) h.inputStock.text.toString().trim().toIntOrNull() else null
                    val alertVal = if (inventoryEnabled) h.inputLowAlert.text.toString().trim().toIntOrNull() else null

                    val updated = curEntry.category.items[curEntry.index].copy(
                        categoryId = curEntry.category.categoryId,
                        categoryName = curEntry.category.name,
                        productName = nameVal,
                        unit = unitVal,
                        priceText = priceVal,
                        price = priceVal.trim().toDoubleOrNull(),
                        description = descVal,
                        stockQuantity = stockVal,
                        lowStockThreshold = alertVal
                    )
                    curEntry.category.items[curEntry.index] = updated
                    applyCardStyle(h, updated)
                    updateHeaderCountsAndSaveState()
                }
            }

            h.watcher = rowWatcher
            h.inputProductName.addTextChangedListener(rowWatcher)
            h.inputUnit.addTextChangedListener(rowWatcher)
            h.inputPrice.addTextChangedListener(rowWatcher)
            h.inputDescription.addTextChangedListener(rowWatcher)
            h.inputStock.addTextChangedListener(rowWatcher)
            h.inputLowAlert.addTextChangedListener(rowWatcher)
        }

        private fun applyCardStyle(h: RowVH, item: DraftItem) {
            val complete = isItemComplete(item)
            if (complete) {
                h.itemView.setBackgroundResource(R.drawable.bg_dialog_custom)
                h.itemView.backgroundTintList = null
                h.tvErrorText.visibility = View.GONE
            } else {
                h.itemView.setBackgroundResource(R.drawable.bg_item_orange_stroke)
                h.itemView.backgroundTintList = null
                val hasPartial = item.productName.isNotBlank() || item.priceText.isNotBlank()
                if (hasPartial) {
                    val missing = when {
                        item.productName.isBlank() -> "Enter product name"
                        item.priceText.trim().toDoubleOrNull() == null -> "Enter valid price"
                        else -> ""
                    }
                    h.tvErrorText.text = missing
                    h.tvErrorText.visibility = if (missing.isNotEmpty()) View.VISIBLE else View.GONE
                } else {
                    h.tvErrorText.visibility = View.GONE
                }
            }
        }
    }
}
