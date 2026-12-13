package com.presyohan.app

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.presyohan.app.adapter.CategoryTabAdapter
import com.presyohan.app.helper.SearchHelper
import kotlinx.coroutines.launch
import java.util.Locale

class PosItemsFragment : Fragment() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var userRole: String = "employee"
    private var canManageItems: Boolean = false
    private var inventoryEnabled: Boolean = false
    private var defaultLowStockThreshold: Int = 10

    private lateinit var layoutSearchModeBar: View
    private lateinit var btnExitSearchMode: ImageView
    private lateinit var etPosSearchQuery: EditText
    private lateinit var btnClearPosSearch: ImageView

    private lateinit var rvPosCategoryTabs: RecyclerView
    private lateinit var categoryTabAdapter: CategoryTabAdapter
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var rvPosProducts: RecyclerView
    private lateinit var layoutItemsEmpty: View
    private lateinit var ivItemsEmptyIcon: ImageView
    private lateinit var tvItemsEmptyTitle: TextView
    private lateinit var tvItemsEmptySubtitle: TextView
    private lateinit var adapter: PosItemsAdapter

    private lateinit var layoutCartBar: View
    private lateinit var tvCartBarCount: TextView
    private lateinit var tvCartBarTotal: TextView
    private lateinit var btnCartBarHold: AppCompatButton
    private lateinit var btnCartBarCheckout: AppCompatButton

    private lateinit var layoutDualFabs: LinearLayout
    private lateinit var btnPosAddFab: ImageButton
    private lateinit var btnPosSearchFab: ImageButton

    private val allProducts = mutableListOf<PosProductItem>()
    private var selectedCategory: String = "ALL"
    private var searchQuery: String = ""
    private var isSearchMode = false

    private val cartListener: (String) -> Unit = { changedStoreId ->
        if (changedStoreId == storeId && isAdded) {
            activity?.runOnUiThread {
                updateCartBar()
                if (::adapter.isInitialized) {
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    companion object {
        fun newInstance(
            storeId: String?,
            storeName: String?,
            branchName: String? = null,
            userRole: String = "employee"
        ): PosItemsFragment {
            return PosItemsFragment().apply {
                arguments = Bundle().apply {
                    putString("storeId", storeId ?: "")
                    putString("storeName", storeName ?: "Store")
                    putString("branchName", branchName)
                    putString("userRole", userRole.lowercase(Locale.US).trim())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            storeId = it.getString("storeId") ?: ""
            storeName = it.getString("storeName") ?: "Store"
            branchName = it.getString("branchName")
            userRole = it.getString("userRole")?.lowercase(Locale.US)?.trim() ?: "employee"
            canManageItems = userRole == "owner" || userRole == "manager"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_pos_items, container, false)
        initViews(view)
        loadProducts()
        return view
    }

    override fun onStart() {
        super.onStart()
        PosCartManager.addListener(cartListener)
        updateCartBar()
    }

    override fun onStop() {
        super.onStop()
        PosCartManager.removeListener(cartListener)
    }

    fun isInSearchMode(): Boolean = isSearchMode

    fun updateResolvedRole(resolvedRole: String) {
        userRole = resolvedRole.lowercase(Locale.US).trim()
        canManageItems = userRole == "owner" || userRole == "manager"
        if (::btnPosAddFab.isInitialized) {
            btnPosAddFab.visibility = if (canManageItems && !isSearchMode) View.VISIBLE else View.GONE
        }
        if (::adapter.isInitialized) {
            adapter.setCanManageItems(canManageItems)
        }
    }

    private val isOwnerRole: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    private fun initViews(view: View) {
        layoutSearchModeBar = view.findViewById(R.id.layoutSearchModeBar)
        btnExitSearchMode = view.findViewById(R.id.btnExitSearchMode)
        etPosSearchQuery = view.findViewById(R.id.etPosSearchQuery)
        btnClearPosSearch = view.findViewById(R.id.btnClearPosSearch)

        rvPosCategoryTabs = view.findViewById(R.id.rvPosCategoryTabs)
        swipeRefresh = view.findViewById(R.id.swipeRefreshPosItems)
        rvPosProducts = view.findViewById(R.id.rvPosProducts)
        layoutItemsEmpty = view.findViewById(R.id.layoutItemsEmpty)
        ivItemsEmptyIcon = view.findViewById(R.id.ivItemsEmptyIcon)
        tvItemsEmptyTitle = view.findViewById(R.id.tvItemsEmptyTitle)
        tvItemsEmptySubtitle = view.findViewById(R.id.tvItemsEmptySubtitle)

        rvPosCategoryTabs.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        categoryTabAdapter = CategoryTabAdapter(
            categories = listOf("ALL ITEMS"),
            selectedCategory = null,
            onCategorySelected = { category ->
                selectedCategory = category ?: "ALL"
                applyFilters()
            }
        )
        rvPosCategoryTabs.adapter = categoryTabAdapter

        layoutCartBar = view.findViewById(R.id.layoutCartBar)
        tvCartBarCount = view.findViewById(R.id.tvCartBarCount)
        tvCartBarTotal = view.findViewById(R.id.tvCartBarTotal)
        btnCartBarHold = view.findViewById(R.id.btnCartBarHold)
        btnCartBarCheckout = view.findViewById(R.id.btnCartBarCheckout)

        layoutDualFabs = view.findViewById(R.id.layoutDualFabs)
        btnPosAddFab = view.findViewById(R.id.btnPosAddFab)
        btnPosSearchFab = view.findViewById(R.id.btnPosSearchFab)

        val hostAct = activity as? PosHomeActivity
        val hostRole = hostAct?.userRole ?: userRole
        userRole = hostRole.lowercase(Locale.US).trim()
        canManageItems = userRole == "owner" || userRole == "manager"
        inventoryEnabled = hostAct?.isInventoryTrackingEnabled ?: false
        btnPosAddFab.visibility = if (canManageItems) View.VISIBLE else View.GONE

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadProducts() }

        rvPosProducts.layoutManager = LinearLayoutManager(requireContext())
        adapter = PosItemsAdapter(
            items = emptyList(),
            canManageItems = canManageItems,
            inventoryEnabled = inventoryEnabled,
            getCartQuantity = { productId ->
                PosCartManager.getQuantityForProduct(requireContext(), storeId, productId)
            },
            onAddToCartClick = { item -> addItemToBasket(item) },
            onRemoveFromCartClick = { item -> removeItemFromBasket(item) },
            onEditQuantityClick = { item, currentQty -> showDirectQuantityDialog(item, currentQty) },
            onEditItemClick = { item -> openEditItemDialog(item) },
            onRestockClick = { item -> showRestockDialog(item) }
        )
        rvPosProducts.adapter = adapter

        // Search Mode Interactions
        btnPosSearchFab.setOnClickListener { enterSearchMode() }
        btnExitSearchMode.setOnClickListener { exitSearchMode() }

        etPosSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                btnClearPosSearch.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                if (isSearchMode) {
                    applySearchModeFilter()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnClearPosSearch.setOnClickListener {
            etPosSearchQuery.setText("")
            etPosSearchQuery.requestFocus()
        }

        // Add Item FAB (Owners & Managers Only)
        btnPosAddFab.setOnClickListener {
            if (!canManageItems) return@setOnClickListener
            val hostActivity = activity as? AppCompatActivity ?: return@setOnClickListener
            AddEditItemDialogHelper.showPosAddOrEditItemDialog(
                activity = hostActivity,
                storeId = storeId,
                storeName = storeName,
                branchName = branchName,
                defaultCategory = selectedCategory.takeIf { !it.equals("ALL", ignoreCase = true) },
                existingItem = null,
                defaultLowStockThreshold = defaultLowStockThreshold,
                canDelete = false,
                inventoryEnabled = inventoryEnabled,
                onComplete = { loadProducts() }
            )
        }

        btnCartBarHold.setOnClickListener { holdCurrentBasket() }
        btnCartBarCheckout.setOnClickListener { openCheckoutForCart() }

        updateCartBar()
    }

    private fun enterSearchMode() {
        if (isSearchMode) return
        isSearchMode = true
        searchQuery = ""
        etPosSearchQuery.setText("")
        btnClearPosSearch.visibility = View.GONE
        swipeRefresh.isEnabled = false

        // Clear the screen until the user starts typing a query
        applySearchModeFilter()

        PosSearchTransitionHelper.openSearch(
            searchBar = layoutSearchModeBar,
            searchInput = etPosSearchQuery,
            viewsToHide = listOf(rvPosCategoryTabs),
            fabContainer = layoutDualFabs
        )
    }

    fun exitSearchMode() {
        if (!isSearchMode) return
        isSearchMode = false
        searchQuery = ""
        etPosSearchQuery.setText("")
        swipeRefresh.isEnabled = true

        btnPosAddFab.visibility = if (canManageItems) View.VISIBLE else View.GONE
        PosSearchTransitionHelper.exitSearch(
            searchBar = layoutSearchModeBar,
            searchInput = etPosSearchQuery,
            viewsToShow = listOf(rvPosCategoryTabs),
            fabContainer = layoutDualFabs
        )

        applyFilters()
    }

    fun updateInventoryTrackingEnabled(enabled: Boolean) {
        inventoryEnabled = enabled
        if (::adapter.isInitialized) {
            adapter.setInventoryEnabled(enabled)
        }
    }

    fun loadProducts() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            inventoryEnabled = PosRepository.fetchStoreInventoryEnabled(storeId)
            (activity as? PosHomeActivity)?.updateInventoryTrackingEnabled(inventoryEnabled)
            if (::adapter.isInitialized) {
                adapter.setInventoryEnabled(inventoryEnabled)
            }
            defaultLowStockThreshold = PosRepository.fetchStoreDefaultLowStock(storeId)
            val result = PosRepository.fetchStoreProducts(storeId)
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            if (result.isSuccess) {
                allProducts.clear()
                allProducts.addAll(result.getOrDefault(emptyList()))
                renderCategoryChips()
                if (isSearchMode) {
                    applySearchModeFilter()
                } else {
                    applyFilters()
                }
            } else {
                val msg = UiErrorFormatter.toUserMessage(result.exceptionOrNull(), "Could not load items.")
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                if (!isSearchMode) applyFilters()
            }
        }
    }

    private fun addItemToBasket(item: PosProductItem) {
        if (inventoryEnabled && item.stockCurrent <= 0) {
            Toast.makeText(
                requireContext(),
                "Added to basket (0 stock).",
                Toast.LENGTH_SHORT
            ).show()
        }
        PosCartManager.addProduct(requireContext(), storeId, item, 1)
    }

    private fun removeItemFromBasket(item: PosProductItem) {
        val currentQty = PosCartManager.getQuantityForProduct(requireContext(), storeId, item.id)
        if (currentQty <= 0) return
        PosCartManager.setQuantity(requireContext(), storeId, item.id, item.name, currentQty - 1)
    }

    private fun showDirectQuantityDialog(item: PosProductItem, currentQty: Int) {
        PosQuantityDialogHelper.show(
            context = requireContext(),
            itemName = item.name,
            currentQty = currentQty,
            availableStock = if (inventoryEnabled) item.stockCurrent else null
        ) { typedQty ->
            if (typedQty <= 0) {
                PosCartManager.removeLine(requireContext(), storeId, item.id, item.name)
            } else {
                if (inventoryEnabled && item.stockCurrent <= 0) {
                    Toast.makeText(requireContext(), "Updated quantity (0 stock).", Toast.LENGTH_SHORT).show()
                }
                val existing = PosCartManager.getQuantityForProduct(requireContext(), storeId, item.id)
                if (existing <= 0) {
                    PosCartManager.addProduct(requireContext(), storeId, item, typedQty)
                } else {
                    PosCartManager.setQuantity(requireContext(), storeId, item.id, item.name, typedQty)
                }
            }
        }
    }

    private fun openEditItemDialog(item: PosProductItem) {
        if (!canManageItems) return
        val hostActivity = activity as? AppCompatActivity ?: return
        AddEditItemDialogHelper.showPosAddOrEditItemDialog(
            activity = hostActivity,
            storeId = storeId,
            storeName = storeName,
            branchName = branchName,
            existingItem = item,
            defaultLowStockThreshold = defaultLowStockThreshold,
            canDelete = isOwnerRole,
            inventoryEnabled = inventoryEnabled,
            onComplete = { loadProducts() }
        )
    }

    private fun updateCartBar() {
        if (!isAdded || !::layoutCartBar.isInitialized) return
        val count = PosCartManager.getItemCount(requireContext(), storeId)
        val total = PosCartManager.getTotal(requireContext(), storeId)
        val dp = resources.displayMetrics.density

        if (count > 0) {
            layoutCartBar.visibility = View.VISIBLE
            tvCartBarCount.text = "$count ${if (count == 1) "item" else "items"} in basket"
            tvCartBarTotal.text = PosRepository.formatPeso(total)
            updateFabsBottomMargin((74 * dp).toInt())
        } else {
            layoutCartBar.visibility = View.GONE
            updateFabsBottomMargin((16 * dp).toInt())
        }
    }

    private fun updateFabsBottomMargin(bottomPx: Int) {
        if (!::layoutDualFabs.isInitialized) return
        val params = layoutDualFabs.layoutParams as? CoordinatorLayout.LayoutParams ?: return
        if (params.bottomMargin != bottomPx) {
            params.bottomMargin = bottomPx
            layoutDualFabs.layoutParams = params
        }
    }

    private fun holdCurrentBasket() {
        val lines = PosCartManager.getLines(requireContext(), storeId)
        if (lines.isEmpty()) return

        btnCartBarHold.isEnabled = false
        btnCartBarHold.text = "Saving..."

        viewLifecycleOwner.lifecycleScope.launch {
            val result = PosRepository.holdPendingOrder(
                storeId = storeId,
                customerName = null,
                notes = null,
                items = lines
            )
            if (!isAdded) return@launch
            btnCartBarHold.isEnabled = true
            btnCartBarHold.text = "Hold"

            if (result.isSuccess) {
                PosCartManager.clear(requireContext(), storeId)
                Toast.makeText(
                    requireContext(),
                    "Order saved to pending.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                val msg = UiErrorFormatter.toUserMessage(result.exceptionOrNull(), "Could not hold order.")
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openCheckoutForCart() {
        val lines = PosCartManager.getLines(requireContext(), storeId)
        if (lines.isEmpty()) {
            Toast.makeText(requireContext(), "Basket is empty.", Toast.LENGTH_SHORT).show()
            return
        }
        PosCheckoutDialogHelper.showCheckoutDialog(
            context = requireContext(),
            scope = viewLifecycleOwner.lifecycleScope,
            storeId = storeId,
            storeName = storeName,
            branchName = branchName,
            initialItems = lines,
            clearCartOnComplete = true,
            inventoryEnabled = inventoryEnabled,
            onOrderCompleted = { loadProducts() }
        )
    }

    private fun renderCategoryChips() {
        val categories = mutableListOf("ALL ITEMS")
        val distinct = allProducts
            .map { it.category.trim().ifBlank { "Uncategorized" } }
            .distinctBy { it.lowercase(Locale.US) }
            .sortedBy { it.lowercase(Locale.US) }
        categories.addAll(distinct)

        if (selectedCategory != "ALL" && categories.none { it.equals(selectedCategory, ignoreCase = true) }) {
            selectedCategory = "ALL"
        }

        val activeForAdapter = selectedCategory.takeUnless { it.equals("ALL", ignoreCase = true) }
        categoryTabAdapter.updateCategories(categories, activeForAdapter)
    }

    private fun applySearchModeFilter() {
        if (searchQuery.isBlank()) {
            adapter.updateData(emptyList())
            layoutItemsEmpty.visibility = View.VISIBLE
            ivItemsEmptyIcon.visibility = View.VISIBLE
            tvItemsEmptyTitle.text = "Search Store Items"
            tvItemsEmptySubtitle.text = "Type a product name, unit, category, or price."
            return
        }

        val tokens = searchQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        val scoredMatches = allProducts.mapNotNull { prod ->
            val allTokensMatch = tokens.all { token ->
                SearchHelper.isFuzzyMatch(token, prod.name) ||
                    SearchHelper.isFuzzyMatch(token, prod.description) ||
                    SearchHelper.isFuzzyMatch(token, prod.category) ||
                    SearchHelper.isFuzzyMatch(token, prod.unit) ||
                    SearchHelper.matchPrice(token, prod.price)
            }
            if (!allTokensMatch) return@mapNotNull null
            val score = SearchHelper.calculateProductScore(
                query = searchQuery,
                name = prod.name,
                description = prod.description,
                categoryName = prod.category
            )
            prod to score
        }.sortedByDescending { it.second }.map { it.first }

        adapter.updateData(scoredMatches)
        if (scoredMatches.isEmpty()) {
            layoutItemsEmpty.visibility = View.VISIBLE
            ivItemsEmptyIcon.visibility = View.VISIBLE
            tvItemsEmptyTitle.text = "No matching items"
            tvItemsEmptySubtitle.text = "Try a different keyword or tap X to clear your search."
        } else {
            layoutItemsEmpty.visibility = View.GONE
        }
    }

    private fun applyFilters() {
        val filtered = allProducts.filter { item ->
            selectedCategory.equals("ALL", ignoreCase = true) ||
                item.category.equals(selectedCategory, ignoreCase = true)
        }

        adapter.updateData(filtered)
        ivItemsEmptyIcon.visibility = View.GONE
        if (filtered.isEmpty()) {
            layoutItemsEmpty.visibility = View.VISIBLE
            tvItemsEmptyTitle.text = if (allProducts.isEmpty()) {
                "No products in this store yet"
            } else {
                "No items in this category"
            }
            tvItemsEmptySubtitle.text = if (allProducts.isEmpty()) {
                if (canManageItems) "Tap the + button to add your first item."
                else "Ask your store owner or manager to add items."
            } else {
                "Try switching to another category."
            }
        } else {
            layoutItemsEmpty.visibility = View.GONE
        }
    }

    private fun showRestockDialog(item: PosProductItem) {
        if (!canManageItems || !inventoryEnabled) return
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_restock, null)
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
        val btnOpenFastRestock = view.findViewById<TextView>(R.id.btnOpenFastRestockFromDialog)
        btnOpenFastRestock.visibility = View.VISIBLE
        btnOpenFastRestock.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(requireContext(), PosManageItemsActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
                putExtra("branchName", branchName)
                putExtra("userRole", userRole)
                putExtra("startInFastRestock", true)
                putExtra("inventoryEnabled", inventoryEnabled)
            })
        }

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
            val updated = (curr + delta).coerceAtLeast(0)
            etNewStock.setText(updated.toString())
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

            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.updateProductStock(
                    productId = item.id,
                    newStock = newQty,
                    lowThreshold = newLow
                )
                if (!isAdded) return@launch

                if (res.isSuccess) {
                    val idx = allProducts.indexOfFirst { it.id == item.id }
                    if (idx >= 0) {
                        allProducts[idx] = allProducts[idx].copy(
                            stockCurrent = newQty,
                            lowStockThreshold = newLow
                        )
                    }
                    if (isSearchMode) applySearchModeFilter() else applyFilters()
                    dialog.dismiss()
                    Toast.makeText(
                        requireContext(),
                        "Stock updated to $newQty.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    btnSave.isEnabled = true
                    btnSave.text = "Save Stock"
                    val msg = UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not update stock.")
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }
}
