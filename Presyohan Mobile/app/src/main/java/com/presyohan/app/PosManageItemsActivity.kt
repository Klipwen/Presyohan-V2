package com.presyohan.app

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.presyohan.app.helper.SearchHelper
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * POS Manage Items screen redesigned for consistency with Standard Manage Items
 * (solid yellow-orange curved header, category dropdown, Manage Category button,
 * warm cream POS summary card, yellow-pill category headers, numbered item cards,
 * horizontal Select bulk tools, and curved animated Search Mode), while retaining
 * Fast Restock & stock monitoring whenever Inventory Management is ON.
 */
class PosManageItemsActivity : AppCompatActivity() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var userRole: String = "owner"
    private var defaultLowStockThreshold: Int = 10
    private var inventoryEnabled: Boolean = false

    private val isOwner: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    private lateinit var rootView: View
    private lateinit var layoutNormalHeaderContainer: View
    private lateinit var layoutManageHeaderBar: View
    private lateinit var layoutManageSearchBar: View
    private lateinit var tvManageTitle: TextView

    private lateinit var layoutCategoryTrigger: View
    private lateinit var categoryLabel: TextView
    private lateinit var layoutNormalTopButtons: View
    private lateinit var btnAddItemGeneral: ImageButton
    private lateinit var btnManageCategory: AppCompatButton
    private lateinit var layoutSelectionActions: View
    private lateinit var btnBulkPublish: View
    private lateinit var iconBulkPublish: ImageView
    private lateinit var textBulkPublish: TextView
    private lateinit var btnBulkMoveCategory: View
    private lateinit var btnBulkDelete: View

    private lateinit var layoutSummaryRow: View
    private lateinit var layoutSummaryNormalContent: View
    private lateinit var textSummaryTitle: TextView
    private lateinit var textSummarySubtitle: TextView
    private lateinit var btnViewPublicItems: TextView
    private lateinit var btnSelectMode: TextView
    private lateinit var layoutSummarySelectionContent: View
    private lateinit var textSelectionCount: TextView
    private lateinit var btnSelectAll: TextView
    private lateinit var btnCancelSelection: TextView

    private lateinit var layoutPosInventoryControls: View
    private lateinit var btnModeManage: AppCompatButton
    private lateinit var btnModeFastRestock: AppCompatButton
    private lateinit var layoutFastRestockControls: View
    private lateinit var btnRestockModeAdd: AppCompatButton
    private lateinit var btnRestockModeExact: AppCompatButton
    private lateinit var tvFastRestockHint: TextView

    private lateinit var chipManageAll: TextView
    private lateinit var chipManageOut: TextView
    private lateinit var chipManageLow: TextView
    private lateinit var chipManageNearLow: TextView

    private lateinit var btnExitManageSearch: ImageView
    private lateinit var etManageSearchQuery: EditText
    private lateinit var btnClearManageSearch: ImageView

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var rvItems: RecyclerView
    private lateinit var layoutManageEmpty: View
    private lateinit var ivManageEmptyIcon: ImageView
    private lateinit var tvManageEmptyTitle: TextView
    private lateinit var tvManageEmptySubtitle: TextView

    private lateinit var layoutFastRestockSaveBar: View
    private lateinit var tvFastRestockPendingCount: TextView
    private lateinit var btnFastRestockClear: AppCompatButton
    private lateinit var btnFastRestockSaveAll: AppCompatButton

    private lateinit var layoutManageFabContainer: View
    private lateinit var btnManageSearchFab: ImageButton

    private lateinit var adapter: PosManageItemsAdapter

    private val allProducts = mutableListOf<PosProductItem>()
    private var visibleProducts: List<PosProductItem> = emptyList()
    private val storeCategories = mutableListOf<StoreCategoryRow>()
    private val pendingStockInputs = linkedMapOf<String, String>()
    private val selectedProductIds = linkedSetOf<String>()

    private var selectedCategory: String? = null // null = PRICELIST (All)
    private var showOnlyPublic: Boolean = false
    private var selectedStatusFilter: String = "ALL"
    private var searchQuery: String = ""
    private var isSearchMode: Boolean = false
    private var hasLoadedOnce: Boolean = false
    private var navBarBottomInsetPx: Int = 0

    @Serializable
    private data class StoreCategoryRow(
        val id: String,
        val name: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_manage_items)

        storeId = intent.getStringExtra("storeId") ?: ""
        storeName = intent.getStringExtra("storeName") ?: "Store"
        branchName = intent.getStringExtra("branchName")
        userRole = intent.getStringExtra("userRole")?.lowercase(Locale.US)?.trim() ?: "owner"
        inventoryEnabled = intent.getBooleanExtra("inventoryEnabled", false)
        val startInFastRestock = intent.getBooleanExtra("startInFastRestock", false) && inventoryEnabled

        if (storeId.isBlank() || (!isOwner && userRole != "manager")) {
            Toast.makeText(this, "Only owners and managers can manage items.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        initViews()
        setupBackNavigation()
        applyInventoryTrackingUi()
        switchScreenMode(fastRestock = startInFastRestock)
        loadProducts()
    }

    override fun onResume() {
        super.onResume()
        if (hasLoadedOnce) {
            loadProducts(silent = true)
        }
    }

    private fun initViews() {
        rootView = findViewById(R.id.rootPosManageItems)
        layoutNormalHeaderContainer = findViewById(R.id.layoutNormalHeaderContainer)
        layoutManageHeaderBar = findViewById(R.id.layoutManageHeaderBar)
        layoutManageSearchBar = findViewById(R.id.layoutManageSearchBar)
        tvManageTitle = findViewById(R.id.tvManageTitle)

        layoutCategoryTrigger = findViewById(R.id.layoutCategoryTrigger)
        categoryLabel = findViewById(R.id.categoryLabel)
        layoutNormalTopButtons = findViewById(R.id.layoutNormalTopButtons)
        btnAddItemGeneral = findViewById(R.id.btnAddItemGeneral)
        btnManageCategory = findViewById(R.id.btnManageCategory)
        layoutSelectionActions = findViewById(R.id.layoutSelectionActions)
        btnBulkPublish = findViewById(R.id.btnBulkPublish)
        iconBulkPublish = findViewById(R.id.iconBulkPublish)
        textBulkPublish = findViewById(R.id.textBulkPublish)
        btnBulkMoveCategory = findViewById(R.id.btnBulkMoveCategory)
        btnBulkDelete = findViewById(R.id.btnBulkDelete)

        layoutSummaryRow = findViewById(R.id.layoutSummaryRow)
        layoutSummaryNormalContent = findViewById(R.id.layoutSummaryNormalContent)
        textSummaryTitle = findViewById(R.id.textSummaryTitle)
        textSummarySubtitle = findViewById(R.id.textSummarySubtitle)
        btnViewPublicItems = findViewById(R.id.btnViewPublicItems)
        btnSelectMode = findViewById(R.id.btnSelectMode)
        layoutSummarySelectionContent = findViewById(R.id.layoutSummarySelectionContent)
        textSelectionCount = findViewById(R.id.textSelectionCount)
        btnSelectAll = findViewById(R.id.btnSelectAll)
        btnCancelSelection = findViewById(R.id.btnCancelSelection)

        layoutPosInventoryControls = findViewById(R.id.layoutPosInventoryControls)
        btnModeManage = findViewById(R.id.btnModeManage)
        btnModeFastRestock = findViewById(R.id.btnModeFastRestock)
        layoutFastRestockControls = findViewById(R.id.layoutFastRestockControls)
        btnRestockModeAdd = findViewById(R.id.btnRestockModeAdd)
        btnRestockModeExact = findViewById(R.id.btnRestockModeExact)
        tvFastRestockHint = findViewById(R.id.tvFastRestockHint)

        chipManageAll = findViewById(R.id.chipManageAll)
        chipManageOut = findViewById(R.id.chipManageOut)
        chipManageLow = findViewById(R.id.chipManageLow)
        chipManageNearLow = findViewById(R.id.chipManageNearLow)

        btnExitManageSearch = findViewById(R.id.btnExitManageSearch)
        etManageSearchQuery = findViewById(R.id.etManageSearchQuery)
        btnClearManageSearch = findViewById(R.id.btnClearManageSearch)

        swipeRefresh = findViewById(R.id.swipeRefreshPosManage)
        rvItems = findViewById(R.id.rvPosManageItems)
        layoutManageEmpty = findViewById(R.id.layoutManageEmpty)
        ivManageEmptyIcon = findViewById(R.id.ivManageEmptyIcon)
        tvManageEmptyTitle = findViewById(R.id.tvManageEmptyTitle)
        tvManageEmptySubtitle = findViewById(R.id.tvManageEmptySubtitle)

        layoutFastRestockSaveBar = findViewById(R.id.layoutFastRestockSaveBar)
        tvFastRestockPendingCount = findViewById(R.id.tvFastRestockPendingCount)
        btnFastRestockClear = findViewById(R.id.btnFastRestockClear)
        btnFastRestockSaveAll = findViewById(R.id.btnFastRestockSaveAll)

        layoutManageFabContainer = findViewById(R.id.layoutManageFabContainer)
        btnManageSearchFab = findViewById(R.id.btnManageSearchFab)

        PosWindowInsetsHelper.applySystemBarInsets(
            rootView = rootView,
            topViews = listOf(layoutManageHeaderBar, layoutManageSearchBar),
            bottomPaddingViews = listOf(layoutFastRestockSaveBar),
            includeImeOnBottom = false,
            onBottomInsetChanged = { bottomInset ->
                navBarBottomInsetPx = bottomInset
                updateFastRestockSaveBar()
            }
        )

        btnBulkDelete.visibility = if (isOwner) View.VISIBLE else View.GONE

        findViewById<View>(R.id.btnBackManageItems).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(this, R.color.presyo_orange),
            ContextCompat.getColor(this, R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadProducts() }

        adapter = PosManageItemsAdapter(
            isOwner = isOwner,
            pendingInputs = pendingStockInputs,
            selectedIds = selectedProductIds,
            onEditClick = { item -> openAddOrEditDialog(item, defaultCategoryOverride = null) },
            onDeleteClick = { item -> confirmDeleteProduct(item) },
            onSingleRestockClick = { item -> showSingleRestockDialog(item) },
            onCategoryRenameClick = { catName -> showRenameCategoryDialog(catName) },
            onCategoryDeleteClick = { catName -> confirmDeleteCategory(catName) },
            onAddItemInCategoryClick = { catName -> openAddOrEditDialog(null, defaultCategoryOverride = catName) },
            onLongSelectProduct = { item ->
                if (!adapter.isSelectionMode && !adapter.isFastRestockMode) {
                    setSelectionMode(true)
                }
                if (adapter.isSelectionMode) {
                    selectedProductIds.add(item.id)
                    adapter.notifyDataSetChanged()
                    updateSelectionUi()
                }
            },
            onLongSelectCategory = { catName ->
                if (!adapter.isSelectionMode && !adapter.isFastRestockMode) {
                    setSelectionMode(true)
                }
                if (adapter.isSelectionMode) {
                    visibleProducts.filter {
                        it.category.trim().ifBlank { "Uncategorized" }.equals(catName.trim(), ignoreCase = true)
                    }.forEach { selectedProductIds.add(it.id) }
                    adapter.notifyDataSetChanged()
                    updateSelectionUi()
                }
            },
            onSelectionChanged = { updateSelectionUi() },
            onPendingRestockChanged = { updateFastRestockSaveBar() }
        )
        rvItems.layoutManager = LinearLayoutManager(this)
        rvItems.adapter = adapter

        // Category dropdown & top actions
        layoutCategoryTrigger.setOnClickListener { showCategoryFilterDialog() }
        btnAddItemGeneral.setOnClickListener { openAddOrEditDialog(null, defaultCategoryOverride = selectedCategory) }
        btnManageCategory.setOnClickListener {
            startActivity(Intent(this, ManageCategoryActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
                putExtra("branchName", branchName)
            })
        }

        // Summary & Select controls
        btnViewPublicItems.setOnClickListener {
            showOnlyPublic = !showOnlyPublic
            applyFilters()
        }
        btnSelectMode.setOnClickListener {
            if (!adapter.isFastRestockMode) setSelectionMode(true)
        }
        btnCancelSelection.setOnClickListener { setSelectionMode(false) }
        btnSelectAll.setOnClickListener {
            val allSelected = visibleProducts.isNotEmpty() && visibleProducts.all { it.id in selectedProductIds }
            if (allSelected) {
                visibleProducts.forEach { selectedProductIds.remove(it.id) }
            } else {
                visibleProducts.forEach { selectedProductIds.add(it.id) }
            }
            adapter.notifyDataSetChanged()
            updateSelectionUi()
        }

        // Bulk tools
        btnBulkPublish.setOnClickListener {
            val selected = allProducts.filter { it.id in selectedProductIds }
            if (selected.isEmpty()) {
                Toast.makeText(this, "Select at least one item first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val shouldMakePublic = selected.any { !it.isPublic }
            confirmBulkVisibility(makePublic = shouldMakePublic)
        }
        btnBulkMoveCategory.setOnClickListener { openMoveCategoryDialog() }
        btnBulkDelete.setOnClickListener { if (isOwner) confirmBulkDelete() }

        // Inventory Mode & Fast Restock toggles
        btnModeManage.setOnClickListener { switchScreenMode(fastRestock = false) }
        btnModeFastRestock.setOnClickListener { if (inventoryEnabled) switchScreenMode(fastRestock = true) }

        btnRestockModeAdd.setOnClickListener {
            if (!adapter.isAddStockMode) {
                pendingStockInputs.clear()
                adapter.setAddStockMode(true)
                updateRestockInputModeUi()
                updateFastRestockSaveBar()
            }
        }
        btnRestockModeExact.setOnClickListener {
            if (adapter.isAddStockMode) {
                pendingStockInputs.clear()
                adapter.setAddStockMode(false)
                updateRestockInputModeUi()
                updateFastRestockSaveBar()
            }
        }

        // Stock status filter chips
        chipManageAll.setOnClickListener { selectStatusFilter("ALL") }
        chipManageOut.setOnClickListener { selectStatusFilter("OUT") }
        chipManageLow.setOnClickListener { selectStatusFilter("LOW") }
        chipManageNearLow.setOnClickListener { selectStatusFilter("NEAR_LOW") }

        // Fast Restock batch actions
        btnFastRestockClear.setOnClickListener {
            pendingStockInputs.clear()
            adapter.notifyDataSetChanged()
            updateFastRestockSaveBar()
        }
        btnFastRestockSaveAll.setOnClickListener { saveAllFastRestock() }

        // Curved Animated Search Mode
        btnManageSearchFab.setOnClickListener { enterSearchMode() }
        btnExitManageSearch.setOnClickListener { exitSearchMode() }
        btnClearManageSearch.setOnClickListener {
            etManageSearchQuery.setText("")
            etManageSearchQuery.requestFocus()
        }
        etManageSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                btnClearManageSearch.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                if (isSearchMode) {
                    applyFilters()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        updateRestockInputModeUi()
        setSelectionMode(false)
        updateFastRestockSaveBar()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isSearchMode -> exitSearchMode()
                    adapter.isSelectionMode -> setSelectionMode(false)
                    computeValidStockUpdates().isNotEmpty() -> {
                        val count = computeValidStockUpdates().size
                        ReusableDialogHelper.showCustomDialog(
                            context = this@PosManageItemsActivity,
                            title = "Unsaved Stock Changes",
                            message = "You have $count unsaved stock ${if (count == 1) "update" else "updates"}. Leave without saving?",
                            positiveButtonText = "Discard",
                            positiveAction = { finish() },
                            negativeButtonText = "Keep Editing"
                        )
                    }
                    else -> finish()
                }
            }
        })
    }

    private fun applyInventoryTrackingUi() {
        adapter.setInventoryEnabled(inventoryEnabled)
        layoutPosInventoryControls.visibility = if (inventoryEnabled) View.VISIBLE else View.GONE

        if (!inventoryEnabled) {
            pendingStockInputs.clear()
            if (selectedStatusFilter != "ALL") {
                selectStatusFilter("ALL")
            }
            if (adapter.isFastRestockMode) {
                switchScreenMode(fastRestock = false)
            }
            layoutFastRestockControls.visibility = View.GONE
            layoutFastRestockSaveBar.visibility = View.GONE
        }
    }

    private fun switchScreenMode(fastRestock: Boolean) {
        val effectiveFast = fastRestock && inventoryEnabled
        adapter.setFastRestockMode(effectiveFast)
        tvManageTitle.text = if (effectiveFast) "Fast Restock" else "Manage Items"

        btnModeManage.setBackgroundResource(if (!effectiveFast) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnModeManage.setTextColor(if (!effectiveFast) Color.WHITE else Color.parseColor("#64748B"))
        btnModeFastRestock.setBackgroundResource(if (effectiveFast) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnModeFastRestock.setTextColor(if (effectiveFast) Color.WHITE else Color.parseColor("#64748B"))

        layoutFastRestockControls.visibility = if (effectiveFast) View.VISIBLE else View.GONE
        btnSelectMode.visibility = if (effectiveFast) View.GONE else View.VISIBLE
        if (effectiveFast) {
            setSelectionMode(false)
        } else {
            updateTopAddButtonVisibility()
        }
        updateFastRestockSaveBar()
        applyFilters()
    }

    private fun updateTopAddButtonVisibility() {
        val showAdd = selectedCategory.isNullOrBlank() && !adapter.isSelectionMode && !adapter.isFastRestockMode
        btnAddItemGeneral.visibility = if (showAdd) View.VISIBLE else View.GONE
    }

    private fun updateRestockInputModeUi() {
        val addMode = adapter.isAddStockMode
        btnRestockModeAdd.setBackgroundResource(if (addMode) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnRestockModeAdd.setTextColor(if (addMode) Color.WHITE else Color.parseColor("#475569"))
        btnRestockModeExact.setBackgroundResource(if (!addMode) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
        btnRestockModeExact.setTextColor(if (!addMode) Color.WHITE else Color.parseColor("#475569"))
        tvFastRestockHint.text = if (addMode) {
            "Type quantities to add to current stock, then tap Save All Stock."
        } else {
            "Type the exact counted stock for each item, then tap Save All Stock."
        }
    }

    private fun setSelectionMode(enabled: Boolean) {
        val effective = enabled && !adapter.isFastRestockMode
        adapter.setSelectionMode(effective)

        if (effective) {
            layoutNormalTopButtons.visibility = View.GONE
            layoutSelectionActions.visibility = View.VISIBLE
            layoutSummaryNormalContent.visibility = View.GONE
            btnSelectMode.visibility = View.GONE
            layoutSummarySelectionContent.visibility = View.VISIBLE
            layoutSummaryRow.setBackgroundResource(R.drawable.bg_outline_button_orange)
        } else {
            layoutNormalTopButtons.visibility = View.VISIBLE
            layoutSelectionActions.visibility = View.GONE
            layoutSummaryNormalContent.visibility = View.VISIBLE
            btnSelectMode.visibility = if (adapter.isFastRestockMode) View.GONE else View.VISIBLE
            layoutSummarySelectionContent.visibility = View.GONE
            layoutSummaryRow.setBackgroundResource(R.drawable.bg_pos_summary_cream)
            updateTopAddButtonVisibility()
        }
        updateSelectionUi()
    }

    private fun updateSelectionUi() {
        if (!adapter.isSelectionMode) return
        val selectedItems = allProducts.filter { it.id in selectedProductIds }
        val count = selectedItems.size
        textSelectionCount.text = "$count ${if (count == 1) "Item" else "Items"} selected"

        val allVisibleSelected = visibleProducts.isNotEmpty() && visibleProducts.all { it.id in selectedProductIds }
        btnSelectAll.text = if (allVisibleSelected) "Unselect" else "Select all"

        val hasSelection = count > 0
        btnBulkMoveCategory.isEnabled = hasSelection
        btnBulkMoveCategory.alpha = if (hasSelection) 1.0f else 0.45f
        btnBulkDelete.isEnabled = hasSelection
        btnBulkDelete.alpha = if (hasSelection) 1.0f else 0.45f

        if (!hasSelection) {
            btnBulkPublish.visibility = View.VISIBLE
            btnBulkPublish.isEnabled = false
            btnBulkPublish.alpha = 0.45f
            textBulkPublish.text = "Publish"
            iconBulkPublish.setImageResource(R.drawable.icon_globe)
        } else {
            btnBulkPublish.isEnabled = true
            btnBulkPublish.alpha = 1.0f
            val hasUnpublished = selectedItems.any { !it.isPublic }
            if (hasUnpublished) {
                textBulkPublish.text = "Publish"
                iconBulkPublish.setImageResource(R.drawable.icon_globe)
            } else {
                textBulkPublish.text = "Unpublish"
                iconBulkPublish.setImageResource(R.drawable.icon_unpublish)
            }
        }
    }

    private fun enterSearchMode() {
        if (isSearchMode) return
        isSearchMode = true
        searchQuery = ""
        etManageSearchQuery.setText("")
        btnClearManageSearch.visibility = View.GONE
        swipeRefresh.isEnabled = false

        applyFilters()
        PosSearchTransitionHelper.openSearch(
            searchBar = layoutManageSearchBar,
            searchInput = etManageSearchQuery,
            viewsToHide = listOf(layoutNormalHeaderContainer),
            fabContainer = layoutManageFabContainer
        )
    }

    private fun exitSearchMode() {
        if (!isSearchMode) return
        isSearchMode = false
        searchQuery = ""
        etManageSearchQuery.setText("")
        swipeRefresh.isEnabled = true

        PosSearchTransitionHelper.exitSearch(
            searchBar = layoutManageSearchBar,
            searchInput = etManageSearchQuery,
            viewsToShow = listOf(layoutNormalHeaderContainer),
            fabContainer = layoutManageFabContainer
        )
        applyFilters()
    }

    private fun selectStatusFilter(filter: String) {
        selectedStatusFilter = filter
        val chips = listOf(
            "ALL" to chipManageAll,
            "OUT" to chipManageOut,
            "LOW" to chipManageLow,
            "NEAR_LOW" to chipManageNearLow
        )
        chips.forEach { (key, tv) ->
            val active = (key == filter)
            tv.setBackgroundResource(if (active) R.drawable.bg_pos_pill_active else R.drawable.bg_pos_pill_inactive)
            tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#64748B"))
        }
        applyFilters()
    }

    private fun updateFilterChipCounts() {
        val outCount = allProducts.count { it.stockStatus == PosStockStatus.OUT_OF_STOCK }
        val lowCount = allProducts.count { it.stockStatus == PosStockStatus.LOW_STOCK }
        val nearCount = allProducts.count { it.stockStatus == PosStockStatus.NEAR_LOW }

        chipManageAll.text = "All (${allProducts.size})"
        chipManageOut.text = "Out of Stock ($outCount)"
        chipManageLow.text = "Low Stock ($lowCount)"
        chipManageNearLow.text = "Near Low ($nearCount)"
    }

    private fun loadProducts(silent: Boolean = false) {
        if (storeId.isBlank()) return
        if (!silent) swipeRefresh.isRefreshing = true

        lifecycleScope.launch {
            inventoryEnabled = PosRepository.fetchStoreInventoryEnabled(storeId)
            defaultLowStockThreshold = PosRepository.fetchStoreDefaultLowStock(storeId)
            val fetchedCats = try {
                SupabaseProvider.client.postgrest["categories"].select {
                    filter { eq("store_id", storeId) }
                }.decodeList<StoreCategoryRow>().sortedBy { it.name.lowercase(Locale.US) }
            } catch (_: Exception) {
                emptyList()
            }
            val result = PosRepository.fetchStoreProducts(storeId)
            if (isFinishing || isDestroyed) return@launch
            hasLoadedOnce = true
            swipeRefresh.isRefreshing = false
            applyInventoryTrackingUi()

            storeCategories.clear()
            storeCategories.addAll(fetchedCats)

            if (result.isSuccess) {
                allProducts.clear()
                allProducts.addAll(result.getOrDefault(emptyList()))
                selectedProductIds.retainAll(allProducts.map { it.id }.toSet())
                if (!selectedCategory.isNullOrBlank()) {
                    val exists = allProducts.any { it.category.equals(selectedCategory, ignoreCase = true) } ||
                        storeCategories.any { it.name.equals(selectedCategory, ignoreCase = true) }
                    if (!exists) selectedCategory = null
                }
                updateFilterChipCounts()
                applyFilters()
                updateFastRestockSaveBar()
            } else if (!silent) {
                Toast.makeText(
                    this@PosManageItemsActivity,
                    UiErrorFormatter.toUserMessage(result.exceptionOrNull(), "Could not load items."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun applyFilters() {
        categoryLabel.text = (selectedCategory?.takeIf { it.isNotBlank() } ?: "PRICELIST").uppercase(Locale.US)
        updateTopAddButtonVisibility()

        val catScoped = if (selectedCategory.isNullOrBlank()) {
            allProducts
        } else {
            allProducts.filter { it.category.trim().equals(selectedCategory!!.trim(), ignoreCase = true) }
        }

        val queryMatched = if (isSearchMode) {
            if (searchQuery.isBlank()) {
                emptyList()
            } else {
                val tokens = searchQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
                allProducts.mapNotNull { prod ->
                    val matched = tokens.all { token ->
                        SearchHelper.isFuzzyMatch(token, prod.name) ||
                            SearchHelper.isFuzzyMatch(token, prod.description) ||
                            SearchHelper.isFuzzyMatch(token, prod.category) ||
                            SearchHelper.isFuzzyMatch(token, prod.unit) ||
                            SearchHelper.matchPrice(token, prod.price)
                    }
                    if (!matched) return@mapNotNull null
                    prod to SearchHelper.calculateProductScore(searchQuery, prod.name, prod.description, prod.category)
                }.sortedByDescending { it.second }.map { it.first }
            }
        } else {
            catScoped.filter { item ->
                if (!inventoryEnabled) true
                else when (selectedStatusFilter) {
                    "OUT" -> item.stockStatus == PosStockStatus.OUT_OF_STOCK
                    "LOW" -> item.stockStatus == PosStockStatus.LOW_STOCK
                    "NEAR_LOW" -> item.stockStatus == PosStockStatus.NEAR_LOW
                    else -> true
                }
            }
        }

        // Update summary box using non-public-restricted counts so "View / View All" stays accurate
        val distinctCats = queryMatched.map { it.category.trim().ifBlank { "Uncategorized" } }.distinct().size
        val totalCount = queryMatched.size
        val publicCount = queryMatched.count { it.isPublic }

        if (showOnlyPublic && !isSearchMode) {
            textSummaryTitle.text = "$distinctCats ${if (distinctCats == 1) "Category" else "Categories"} and $publicCount Public Items"
            textSummarySubtitle.text = "$totalCount total items."
            btnViewPublicItems.text = "View All"
        } else {
            textSummaryTitle.text = "$distinctCats ${if (distinctCats == 1) "Category" else "Categories"} and $totalCount total items"
            textSummarySubtitle.text = "$publicCount Public items."
            btnViewPublicItems.text = "View"
        }

        val finalList = if (showOnlyPublic && !isSearchMode) {
            queryMatched.filter { it.isPublic }
        } else {
            queryMatched
        }

        visibleProducts = finalList
        adapter.updateData(finalList)

        if (finalList.isEmpty()) {
            layoutManageEmpty.visibility = View.VISIBLE
            ivManageEmptyIcon.visibility = if (isSearchMode) View.VISIBLE else View.GONE
            if (isSearchMode && searchQuery.isBlank()) {
                tvManageEmptyTitle.text = "Search Store Items"
                tvManageEmptySubtitle.text = "Type a product name, unit, category, or price."
            } else if (isSearchMode) {
                tvManageEmptyTitle.text = "No matching items"
                tvManageEmptySubtitle.text = "Try another keyword or tap X to clear search."
            } else {
                tvManageEmptyTitle.text = "No items in this view"
                tvManageEmptySubtitle.text = "Tap + to add an item or switch filters."
            }
        } else {
            layoutManageEmpty.visibility = View.GONE
        }
        updateSelectionUi()
    }

    private fun showCategoryFilterDialog() {
        val dynamicNames = (storeCategories.map { it.name } +
            allProducts.mapNotNull { it.category.trim().takeIf { c -> c.isNotBlank() } })
            .distinctBy { it.lowercase(Locale.US) }
            .sortedBy { it.lowercase(Locale.US) }

        val options = mutableListOf("PRICELIST (All Categories)")
        options.addAll(dynamicNames)

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dp = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_pos_card_white)
            setPadding((18 * dp).toInt(), (18 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
        }
        val titleTv = TextView(this).apply {
            text = "Filter by Category"
            setTextColor(ContextCompat.getColor(this@PosManageItemsActivity, R.color.presyo_darkblue))
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val listView = ListView(this).apply {
            dividerHeight = (1 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (280 * dp).toInt()
            ).apply { topMargin = (10 * dp).toInt() }
            adapter = ArrayAdapter(this@PosManageItemsActivity, android.R.layout.simple_list_item_1, options)
        }
        listView.setOnItemClickListener { _, _, position, _ ->
            selectedCategory = if (position == 0) null else dynamicNames[position - 1]
            dialog.dismiss()
            applyFilters()
        }
        container.addView(titleTv)
        container.addView(listView)
        dialog.setContentView(container)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
    }

    private fun showRenameCategoryDialog(oldName: String) {
        val targetCat = storeCategories.firstOrNull { it.name.equals(oldName, ignoreCase = true) }
        if (targetCat == null) {
            Toast.makeText(this, "Category not found.", Toast.LENGTH_SHORT).show()
            return
        }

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
        val btnSave = view.findViewById<Button>(R.id.btnAdd)
        val btnCancel = view.findViewById<Button>(R.id.btnBack)
        view.findViewById<TextView>(R.id.title)?.text = "Rename Category"
        btnSave.text = "Save"
        input.setText(targetCat.name)
        input.setSelection(targetCat.name.length)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            val newName = input.text.toString().trim().uppercase(Locale.US)
            if (newName.isBlank()) {
                input.error = "Enter a category name"
                return@setOnClickListener
            }
            if (newName.equals(targetCat.name, ignoreCase = true)) {
                dialog.dismiss()
                return@setOnClickListener
            }
            btnSave.isEnabled = false
            lifecycleScope.launch {
                try {
                    SupabaseProvider.client.postgrest["categories"].update(
                        buildJsonObject { put("name", newName) }
                    ) {
                        filter {
                            eq("id", targetCat.id)
                            eq("store_id", storeId)
                        }
                    }
                    if (selectedCategory?.equals(oldName, ignoreCase = true) == true) {
                        selectedCategory = newName
                    }
                    dialog.dismiss()
                    Toast.makeText(this@PosManageItemsActivity, "Category renamed.", Toast.LENGTH_SHORT).show()
                    loadProducts()
                } catch (e: Exception) {
                    btnSave.isEnabled = true
                    Toast.makeText(
                        this@PosManageItemsActivity,
                        UiErrorFormatter.toUserMessage(e, "Could not rename category."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun confirmDeleteCategory(categoryName: String) {
        if (!isOwner) return
        val targetCat = storeCategories.firstOrNull { it.name.equals(categoryName, ignoreCase = true) }
        if (targetCat == null) {
            Toast.makeText(this, "Category not found.", Toast.LENGTH_SHORT).show()
            return
        }
        val itemsCount = allProducts.count { it.category.equals(categoryName, ignoreCase = true) }
        val msg = if (itemsCount > 0) {
            "Delete \"$categoryName\" and its $itemsCount ${if (itemsCount == 1) "item" else "items"}? This cannot be undone."
        } else {
            "Delete category \"$categoryName\"? This cannot be undone."
        }

        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = "Delete Category",
            message = msg,
            positiveButtonText = "Delete",
            positiveAction = {
                lifecycleScope.launch {
                    try {
                        SupabaseProvider.client.postgrest["products"].delete {
                            filter {
                                eq("store_id", storeId)
                                eq("category_id", targetCat.id)
                            }
                        }
                        SupabaseProvider.client.postgrest["categories"].delete {
                            filter {
                                eq("id", targetCat.id)
                                eq("store_id", storeId)
                            }
                        }
                        if (selectedCategory?.equals(categoryName, ignoreCase = true) == true) {
                            selectedCategory = null
                        }
                        Toast.makeText(this@PosManageItemsActivity, "Category deleted.", Toast.LENGTH_SHORT).show()
                        loadProducts()
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@PosManageItemsActivity,
                            UiErrorFormatter.toUserMessage(e, "Could not delete category."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun confirmDeleteProduct(item: PosProductItem) {
        if (!isOwner) return
        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = "Delete Item",
            message = "Delete \"${item.name}\" permanently from this store?",
            positiveButtonText = "Delete",
            positiveAction = {
                lifecycleScope.launch {
                    val res = PosRepository.deleteProduct(item.id)
                    if (isFinishing || isDestroyed) return@launch
                    if (res.isSuccess) {
                        Toast.makeText(this@PosManageItemsActivity, "Item deleted.", Toast.LENGTH_SHORT).show()
                        loadProducts()
                    } else {
                        Toast.makeText(
                            this@PosManageItemsActivity,
                            UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not delete item."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun computeValidStockUpdates(): List<PosBulkStockUpdate> {
        val byId = allProducts.associateBy { it.id }
        val result = mutableListOf<PosBulkStockUpdate>()
        pendingStockInputs.forEach { (prodId, raw) ->
            val prod = byId[prodId] ?: return@forEach
            val parsed = raw.trim().toIntOrNull()
            val target = adapter.computeTargetStock(prod.stockCurrent, parsed, adapter.isAddStockMode)
            if (target != null && target != prod.stockCurrent) {
                result.add(PosBulkStockUpdate(productId = prodId, newStock = target))
            }
        }
        return result
    }

    private fun updateFastRestockSaveBar() {
        val updates = computeValidStockUpdates()
        val showBar = adapter.isFastRestockMode && updates.isNotEmpty()
        layoutFastRestockSaveBar.visibility = if (showBar) View.VISIBLE else View.GONE

        if (showBar) {
            val count = updates.size
            tvFastRestockPendingCount.text = "$count ${if (count == 1) "item" else "items"} ready"
        }

        val lp = layoutManageFabContainer.layoutParams as? CoordinatorLayout.LayoutParams
        if (lp != null) {
            val dp = resources.displayMetrics.density
            val targetMargin = (if (showBar) (86 * dp).toInt() else (24 * dp).toInt()) + navBarBottomInsetPx
            if (lp.bottomMargin != targetMargin) {
                lp.bottomMargin = targetMargin
                layoutManageFabContainer.layoutParams = lp
            }
        }
    }

    private fun saveAllFastRestock() {
        val updates = computeValidStockUpdates()
        if (updates.isEmpty()) return

        btnFastRestockSaveAll.isEnabled = false
        btnFastRestockSaveAll.text = "Saving..."

        lifecycleScope.launch {
            val res = PosRepository.bulkRestockProducts(storeId, updates)
            if (isFinishing || isDestroyed) return@launch
            btnFastRestockSaveAll.isEnabled = true
            btnFastRestockSaveAll.text = "Save All Stock"

            if (res.isSuccess) {
                val updatedMap = updates.associate { it.productId to it.newStock }
                allProducts.forEachIndexed { idx, prod ->
                    val newStock = updatedMap[prod.id]
                    if (newStock != null) {
                        allProducts[idx] = prod.copy(stockCurrent = newStock)
                    }
                }
                pendingStockInputs.clear()
                updateFilterChipCounts()
                applyFilters()
                updateFastRestockSaveBar()
                val count = updates.size
                Toast.makeText(
                    this@PosManageItemsActivity,
                    "Updated stock for $count ${if (count == 1) "item" else "items"}.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    this@PosManageItemsActivity,
                    UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not save stock updates."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun openAddOrEditDialog(existing: PosProductItem?, defaultCategoryOverride: String?) {
        AddEditItemDialogHelper.showPosAddOrEditItemDialog(
            activity = this,
            storeId = storeId,
            storeName = storeName,
            branchName = branchName,
            defaultCategory = defaultCategoryOverride?.takeIf { it.isNotBlank() } ?: selectedCategory,
            existingItem = existing,
            defaultLowStockThreshold = defaultLowStockThreshold,
            canDelete = isOwner,
            inventoryEnabled = inventoryEnabled,
            onComplete = { loadProducts() }
        )
    }

    private fun showSingleRestockDialog(item: PosProductItem) {
        if (!inventoryEnabled) return
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_pos_restock, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val tvProductName = view.findViewById<TextView>(R.id.tvRestockProductName)
        val tvCurrentStock = view.findViewById<TextView>(R.id.tvRestockCurrentStockLabel)
        val etNewStock = view.findViewById<EditText>(R.id.etNewStockQuantity)
        val etLowThreshold = view.findViewById<EditText>(R.id.etLowStockThreshold)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseRestock)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelRestock)
        val btnSave = view.findViewById<AppCompatButton>(R.id.btnSaveRestock)
        view.findViewById<View?>(R.id.btnOpenFastRestockFromDialog)?.visibility = View.GONE

        val unitSuffix = if (item.unit.isNotBlank()) " (${item.unit})" else ""
        tvProductName.text = "${item.name}$unitSuffix"
        tvCurrentStock.text = String.format(
            Locale.US,
            "Current stock: %,d pcs  |  Alert at %d",
            item.stockCurrent,
            item.lowStockThreshold
        )
        etNewStock.setText(item.stockCurrent.toString())
        etLowThreshold.setText(item.lowStockThreshold.toString())

        fun addUnits(delta: Int) {
            val curr = etNewStock.text.toString().toIntOrNull() ?: item.stockCurrent
            etNewStock.setText((curr + delta).coerceAtLeast(0).toString())
        }
        view.findViewById<TextView>(R.id.chipAdd5).setOnClickListener { addUnits(5) }
        view.findViewById<TextView>(R.id.chipAdd10).setOnClickListener { addUnits(10) }
        view.findViewById<TextView>(R.id.chipAdd25).setOnClickListener { addUnits(25) }
        view.findViewById<TextView>(R.id.chipAdd50).setOnClickListener { addUnits(50) }
        view.findViewById<TextView>(R.id.chipAdd100).setOnClickListener { addUnits(100) }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val newQty = (etNewStock.text.toString().toIntOrNull() ?: item.stockCurrent).coerceAtLeast(0)
            val newLow = (etLowThreshold.text.toString().toIntOrNull() ?: item.lowStockThreshold).coerceAtLeast(0)
            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            lifecycleScope.launch {
                val res = PosRepository.updateProductStock(item.id, newQty, newLow)
                if (isFinishing || isDestroyed) return@launch
                if (res.isSuccess) {
                    dialog.dismiss()
                    Toast.makeText(this@PosManageItemsActivity, "Stock updated to $newQty.", Toast.LENGTH_SHORT).show()
                    loadProducts()
                } else {
                    btnSave.isEnabled = true
                    btnSave.text = "Save Stock"
                    Toast.makeText(
                        this@PosManageItemsActivity,
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not update stock."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun confirmBulkVisibility(makePublic: Boolean) {
        val ids = selectedProductIds.toList()
        if (ids.isEmpty()) return
        val title = if (makePublic) "Publish Selected Items" else "Make Items Private"
        val msg = if (makePublic) {
            "Make ${ids.size} selected ${if (ids.size == 1) "item" else "items"} public to Suki customers?"
        } else {
            "Hide ${ids.size} selected ${if (ids.size == 1) "item" else "items"} from public store listings?"
        }
        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = title,
            message = msg,
            positiveButtonText = if (makePublic) "Publish" else "Make Private",
            positiveAction = {
                lifecycleScope.launch {
                    try {
                        SupabaseProvider.client.postgrest["products"].update(
                            buildJsonObject { put("is_public", makePublic) }
                        ) {
                            filter {
                                isIn("id", ids)
                                eq("store_id", storeId)
                            }
                        }
                        Toast.makeText(
                            this@PosManageItemsActivity,
                            if (makePublic) "Items published." else "Items set to private.",
                            Toast.LENGTH_SHORT
                        ).show()
                        setSelectionMode(false)
                        loadProducts()
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@PosManageItemsActivity,
                            UiErrorFormatter.toUserMessage(e, "Could not update items."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun openMoveCategoryDialog() {
        val ids = selectedProductIds.toList()
        if (ids.isEmpty()) {
            Toast.makeText(this, "Select at least one item first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (storeCategories.isEmpty()) {
            Toast.makeText(this, "Create a category first.", Toast.LENGTH_SHORT).show()
            return
        }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dp = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_pos_card_white)
            setPadding((18 * dp).toInt(), (18 * dp).toInt(), (18 * dp).toInt(), (16 * dp).toInt())
        }
        val titleTv = TextView(this).apply {
            text = "Move ${ids.size} ${if (ids.size == 1) "item" else "items"} to Category"
            setTextColor(ContextCompat.getColor(this@PosManageItemsActivity, R.color.presyo_darkblue))
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val listView = ListView(this).apply {
            dividerHeight = (1 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (260 * dp).toInt()
            ).apply { topMargin = (10 * dp).toInt() }
            adapter = ArrayAdapter(
                this@PosManageItemsActivity,
                android.R.layout.simple_list_item_1,
                storeCategories.map { it.name }
            )
        }
        listView.setOnItemClickListener { _, _, position, _ ->
            val targetCat = storeCategories[position]
            dialog.dismiss()
            lifecycleScope.launch {
                try {
                    SupabaseProvider.client.postgrest["products"].update(
                        buildJsonObject { put("category_id", targetCat.id) }
                    ) {
                        filter {
                            isIn("id", ids)
                            eq("store_id", storeId)
                        }
                    }
                    Toast.makeText(this@PosManageItemsActivity, "Moved to ${targetCat.name}.", Toast.LENGTH_SHORT).show()
                    setSelectionMode(false)
                    loadProducts()
                } catch (e: Exception) {
                    Toast.makeText(
                        this@PosManageItemsActivity,
                        UiErrorFormatter.toUserMessage(e, "Could not move items."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        container.addView(titleTv)
        container.addView(listView)
        dialog.setContentView(container)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
    }

    private fun confirmBulkDelete() {
        val ids = selectedProductIds.toList()
        if (ids.isEmpty()) {
            Toast.makeText(this, "Select at least one item first.", Toast.LENGTH_SHORT).show()
            return
        }
        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = "Delete Selected Items",
            message = "Permanently delete ${ids.size} selected ${if (ids.size == 1) "item" else "items"} from this store? This cannot be undone.",
            positiveButtonText = "Delete",
            positiveAction = {
                lifecycleScope.launch {
                    try {
                        SupabaseProvider.client.postgrest["products"].delete {
                            filter {
                                isIn("id", ids)
                                eq("store_id", storeId)
                            }
                        }
                        Toast.makeText(this@PosManageItemsActivity, "Selected items deleted.", Toast.LENGTH_SHORT).show()
                        setSelectionMode(false)
                        loadProducts()
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@PosManageItemsActivity,
                            UiErrorFormatter.toUserMessage(e, "Could not delete items."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }
}
