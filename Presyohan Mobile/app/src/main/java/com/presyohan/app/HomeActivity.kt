package com.presyohan.app

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import coil.load
import coil.transform.CircleCropTransformation
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.navigation.NavigationView
import com.presyohan.app.adapter.CategoryGroupAdapter
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
// Imports for Export
import android.provider.MediaStore
import android.content.ContentValues
import android.os.Build
import android.net.Uri
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.DownloadManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.content.pm.PackageManager
import java.io.File
import java.io.FileOutputStream
import androidx.appcompat.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.graphics.Color
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeActivity : AppCompatActivity() {
    private val supabase: SupabaseClient
        get() = SupabaseProvider.client

    private var selectedCategory: String? = null
    private var currentQuery: String = ""
    private var searchJob: kotlinx.coroutines.Job? = null
    private var reloadProductsFn: (() -> Unit)? = null
    private lateinit var loadingOverlay: android.view.View
    private var activeOverlayProductId: String? = null
    private var productGroups: List<ProductGroup> = emptyList()

    // Store details
    private var currentStoreId: String? = null
    private var currentStoreName: String? = null
    private var currentBranchName: String? = null // Added to capture branch name for dialog
    private var currentStoreType: String? = null
    private var userRole: String? = null

    fun getUserRole(): String? = userRole
    fun getCurrentStoreId(): String? = currentStoreId
    fun getCurrentStoreName(): String? = currentStoreName
    fun getCurrentBranchName(): String? = currentBranchName

    // Invite Code Countdown
    private var inviteCodeCountdownJob: kotlinx.coroutines.Job? = null
    private var hasAutoOpenedAddDialog = false
    private var hasLoadedProductsOnce = false


    private var categoryTabAdapter: com.presyohan.app.adapter.CategoryTabAdapter? = null
    private var btnHomeAddFab: android.widget.ImageButton? = null

    // Export permission handler
    private var lastExportFilenamePending: String? = null
    @Suppress("unused")
    private val playInAppUpdateHelper = PlayInAppUpdateHelper(this)
    private val requestNotifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = lastExportFilenamePending
        lastExportFilenamePending = null
        if (granted && pending != null) {
            postExportNotification(pending)
        } else {
            Toast.makeText(this, "Enable notifications to see download alerts.", Toast.LENGTH_LONG).show()
        }
    }

    @Serializable
    data class StoreMember(val store_id: String, val user_id: String, val role: String)

    // Data class for RPC response to ensure we get all members correctly
    @Serializable
    data class StoreMemberUser(val user_id: String, val name: String, val role: String)

    @Serializable
    data class ProductRow(
        val id: String,
        val store_id: String,
        val name: String,
        val description: String? = null,
        val price: Double = 0.0,
        val units: String? = null,
        val category: String? = null,
        val is_public: Boolean = false
    )

    @Serializable
    data class CategoryRow(val id: String, val store_id: String, val name: String)

    @Serializable
    data class UserCategoryRow(val category_id: String, val store_id: String, val name: String)

    @Serializable
    data class UserProductRow(
        val product_id: String,
        val store_id: String,
        val name: String,
        val description: String? = null,
        val price: Double = 0.0,
        val units: String? = null,
        val category: String? = null,
        val is_public: Boolean = false
    )

    @Serializable
    data class UserStoreRow(
        val store_id: String,
        val name: String,
        val branch: String? = null,
        val type: String? = null,
        val role: String,
        val is_public: Boolean = false,
        val member_count: Int = 0
    )

    data class StoreStats(
        val categoriesCount: Int = 0,
        val productsCount: Int = 0,
        val membersCount: Int = 0,
        val ownersCount: Int = 0,
        val managersCount: Int = 0,
        val employeesCount: Int = 0
    )

    data class ProductGroup(
        val categoryName: String,
        val itemCount: Int,
        val products: List<com.presyohan.app.adapter.Product>
    )

    @Serializable
    data class NotificationRow(
        val id: String,
        val receiver_user_id: String,
        val read: Boolean = false
    )

    @Serializable
    data class InviteCodeReturn(
        val invite_code: String,
        val invite_code_created_at: String
    )

    @Serializable
    data class StoreInviteFields(
        val invite_code: String? = null,
        val invite_code_created_at: String? = null
    )

    @Serializable
    data class SearchedUser(
        val id: String,
        val name: String? = null,
        val email: String? = null,
        val user_code: String? = null,
        val avatar_url: String? = null
    )

    // For Export
    @Serializable
    data class StoreProductExportRow(
        val category: String? = null,
        val name: String? = null,
        val description: String? = null,
        val units: String? = null,
        val price: Double? = null
    )

    private enum class ExportType {
        EXCEL,
        NOTES
    }

    private var lastBackPress: Long = 0

    // Bottom sheet
    private var homeBottomSheetBehavior: com.google.android.material.bottomsheet.BottomSheetBehavior<View>? = null
    private var sheetRevealJob: kotlinx.coroutines.Job? = null


    // UI Variables for Scope
    private lateinit var searchBarContainer: View
    private lateinit var addButton: View
    private lateinit var searchEditText: EditText

    // Search & Scroll Logic Variables
    private val scrollHandler = Handler(Looper.getMainLooper())
    private var searchVisibilityRunnable: Runnable? = null
    private var isKeyboardOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        loadingOverlay = LoadingOverlayHelper.attach(this)


        // --- View Initialization ---
        val drawerLayout = findViewById<DrawerLayout>(R.id.drawerLayout)
        val menuIcon = findViewById<ImageView>(R.id.menuIcon)
        val btnBack = findViewById<ImageView>(R.id.btnBack)
        val storeText = findViewById<TextView>(R.id.textStoreName)
        val productRecyclerView = findViewById<RecyclerView>(R.id.productRecyclerView)
        val notifIcon = findViewById<ImageView>(R.id.notifIcon)
        val searchItemButton = findViewById<android.widget.ImageButton>(R.id.searchItemButton)
        val btnStoreOptions = findViewById<ImageView>(R.id.btnStoreOptions)
        btnHomeAddFab = findViewById(R.id.btnHomeAddFab)

        // Assign to class-level vars
        val sContainer = findViewById<View?>(R.id.bottomSheet)
        val aBtn = findViewById<View?>(R.id.btnSheetAddItem)
        val sEdit = findViewById<EditText?>(R.id.bottomSearchEditText)

        if (sContainer == null || aBtn == null || sEdit == null) {
            Log.e("HomeActivity", "Critical views not found in XML")
            return
        }

        searchBarContainer = sContainer
        addButton = aBtn
        searchEditText = sEdit

        val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
        currentStoreId = intent.getStringExtra("storeId")
        currentStoreName = intent.getStringExtra("storeName")

        // --- Navigation & Header Logic ---
        menuIcon.setOnClickListener { drawerLayout.open() }
        DrawerHelper.setupDrawer(this, drawerLayout)

        findViewById<View>(R.id.profileIconContainer)?.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java)
            intent.putExtra("from_side", "tindiro")
            startActivity(intent)
        }

        btnBack.setOnClickListener {
            val intent = Intent(this, StoreActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra("from_home", true)
            startActivity(intent)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(
                    android.app.Activity.OVERRIDE_TRANSITION_OPEN,
                    R.anim.slide_in_left,
                    R.anim.slide_out_right
                )
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
            }
            finish()
        }

        storeText.text = currentStoreName ?: "Store"
        storeText.setOnClickListener {
            val intent = Intent(this, StoreActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra("from_home", true)
            startActivity(intent)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(
                    android.app.Activity.OVERRIDE_TRANSITION_OPEN,
                    R.anim.slide_in_left,
                    R.anim.slide_out_right
                )
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
            }
            finish()
        }

        // --- Product List & Role Logic ---
        val adapter = com.presyohan.app.adapter.CategoryGroupAdapter(
            groups = productGroups,
            userRole = userRole,
            activeOverlayProductId = activeOverlayProductId,
            onEditClick = { product ->
                if (currentStoreId.isNullOrBlank()) return@CategoryGroupAdapter
                AddEditItemDialogHelper.showAddOrEditItemDialog(
                    activity = this@HomeActivity,
                    storeId = currentStoreId!!,
                    storeName = currentStoreName ?: "Store",
                    productData = EditProductData(
                        id = product.id,
                        name = product.name,
                        description = product.description,
                        price = product.price,
                        unit = product.volume,
                        category = product.category,
                        isPublic = product.is_public
                    ),
                    onComplete = {
                        reloadProductsFn?.invoke()
                    }
                )
            },
            onDeleteClick = { product ->
                showDeleteConfirmationDialog(product)
            },
            onItemLongPressed = { product ->
                // Toggle active overlay on long-press
                activeOverlayProductId = if (activeOverlayProductId == product.id) null else product.id
                (productRecyclerView.adapter as? com.presyohan.app.adapter.CategoryGroupAdapter)?.updateActiveOverlayProductId(activeOverlayProductId)
            },
            onItemClicked = {
                // Dismiss active overlay when clicking an item normally
                if (activeOverlayProductId != null) {
                    activeOverlayProductId = null
                    (productRecyclerView.adapter as? com.presyohan.app.adapter.CategoryGroupAdapter)?.updateActiveOverlayProductId(null)
                }
            }
        )

        productRecyclerView.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        productRecyclerView.adapter = adapter

        // Fetch user role and update UI accordingly
        if (userId != null && currentStoreId != null) {
            lifecycleScope.launch {
                try {
                    val members = supabase.postgrest["store_members"]
                        .select {
                            filter {
                                eq("store_id", currentStoreId!!)
                                eq("user_id", userId)
                            }
                            limit(1)
                        }
                        .decodeList<StoreMember>()

                    val role = members.firstOrNull()?.role
                    userRole = role
                    adapter.setUserRole(role)

                    // --- UI UPDATE BASED ON ROLE ---
                    updateUiForRole(role)

                    // Reveal the bottom sheet to hint user about available actions
                    if (role == "owner" || role == "manager") {
                        revealBottomSheetOnce()
                    }

                    // If products are already loaded and empty, trigger dialog
                    if (hasLoadedProductsOnce && productGroups.isEmpty() && currentQuery.isBlank() && (selectedCategory == null || selectedCategory == "PRICELIST")) {
                        if (role == "owner" || role == "manager") {
                            triggerAddProductDialog()
                        }
                    }

                } catch (e: Exception) {
                    Log.e("HomeActivity", "Role fetch failed", e)
                }
            }
        }

        // Load store branch name and type from database
        if (currentStoreId != null) {
            lifecycleScope.launch {
                try {
                    val rows = supabase.postgrest.rpc("get_user_stores").decodeList<UserStoreRow>()
                    val row = rows.firstOrNull { it.store_id == currentStoreId }
                    currentBranchName = row?.branch ?: ""
                    currentStoreType = row?.type ?: ""
                } catch (e: Exception) {
                    Log.e("HomeActivity", "Store branch/type load failed", e)
                    currentBranchName = ""
                    currentStoreType = ""
                }
            }
        }

        val swipeRefreshLayout = findViewById<androidx.swiperefreshlayout.widget.SwipeRefreshLayout>(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setColorSchemeResources(R.color.presyo_orange)
        val shimmerContainer = findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerContainer)
        val layoutEmptyState = findViewById<android.view.View>(R.id.layoutEmptyState)

        // --- Search Functionality (Supabase) ---
        fun loadProductsFromSupabase(showLoading: Boolean = false) {
            val sId = currentStoreId ?: return
            
            if (showLoading) {
                shimmerContainer.visibility = View.VISIBLE
                shimmerContainer.startShimmer()
                productRecyclerView.visibility = View.GONE
                layoutEmptyState.visibility = View.GONE
            }

            lifecycleScope.launch {
                try {
                    val currentUid = supabase.auth.currentUserOrNull()?.id

                    // 1. Verify store exists
                    @Serializable
                    data class SimpleStoreCheck(val id: String)
                    val storeCheck = try {
                        supabase.postgrest["stores"]
                            .select(Columns.list("id")) {
                                filter { eq("id", sId) }
                                limit(1)
                            }
                            .decodeList<SimpleStoreCheck>()
                    } catch (e: Exception) {
                        null
                    }

                    if (storeCheck != null && storeCheck.isEmpty()) {
                        runOnUiThread {
                            Toast.makeText(this@HomeActivity, "Store no longer exists.", Toast.LENGTH_LONG).show()
                            val intent = Intent(this@HomeActivity, StoreActivity::class.java)
                            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                            intent.putExtra("from_home", true)
                            startActivity(intent)
                            finish()
                        }
                        return@launch
                    }

                    // 2. Verify store membership
                    val memberCheck = try {
                        if (currentUid != null) {
                            supabase.postgrest["store_members"]
                                .select {
                                    filter {
                                        eq("store_id", sId)
                                        eq("user_id", currentUid)
                                    }
                                    limit(1)
                                }.decodeList<StoreMember>()
                        } else null
                    } catch (e: Exception) {
                        null
                    }

                    if (memberCheck != null && memberCheck.isEmpty()) {
                        runOnUiThread {
                            Toast.makeText(this@HomeActivity, "You are no longer a member of this store.", Toast.LENGTH_LONG).show()
                            val intent = Intent(this@HomeActivity, StoreActivity::class.java)
                            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                            intent.putExtra("from_home", true)
                            startActivity(intent)
                            finish()
                        }
                        return@launch
                    }

                    val category = selectedCategory.takeIf { it != "PRICELIST" }
                    val query = currentQuery.trim()

                    val rows = supabase.postgrest.rpc(
                        "get_store_products",
                        buildJsonObject {
                            put("p_store_id", sId)
                            if (category != null) put("p_category_filter", category)
                        }
                    ).decodeList<UserProductRow>()

                    val sortedGroups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val rawProducts = rows.map { row ->
                            com.presyohan.app.adapter.Product(
                                row.product_id, row.name, row.description ?: "",
                                row.price, row.units ?: "", row.category ?: "",
                                is_public = row.is_public
                            )
                        }

                        // Apply client-side smart fuzzy matching
                        val filteredProducts = if (query.isEmpty()) {
                            rawProducts.sortedBy { it.name.lowercase(Locale.getDefault()) }
                        } else {
                            val tokens = query.split(Regex("\\s+")).filter { it.isNotEmpty() }
                            
                            val matched = rawProducts.filter { prod ->
                                var isMatch = true
                                for (token in tokens) {
                                    val matchesName = com.presyohan.app.helper.SearchHelper.isFuzzyMatch(token, prod.name)
                                    val matchesDesc = com.presyohan.app.helper.SearchHelper.isFuzzyMatch(token, prod.description)
                                    val matchesCategory = com.presyohan.app.helper.SearchHelper.isFuzzyMatch(token, prod.category)
                                    val matchesPrice = com.presyohan.app.helper.SearchHelper.matchPrice(token, prod.price)
                                    
                                    if (!matchesName && !matchesDesc && !matchesCategory && !matchesPrice) {
                                        isMatch = false
                                        break
                                    }
                                }
                                isMatch
                            }

                            matched.map { prod ->
                                val score = com.presyohan.app.helper.SearchHelper.calculateProductScore(
                                    query = query,
                                    name = prod.name,
                                    description = prod.description,
                                    categoryName = prod.category
                                )
                                Pair(prod, score)
                            }
                            .sortedByDescending { it.second }
                            .map { it.first }
                        }

                        // Group by category, sort categories alphabetically, preserve internal score sorting
                        val groupedMap = filteredProducts.groupBy { it.category.trim() }
                        groupedMap.entries.sortedBy { it.key.lowercase(Locale.getDefault()) }.map { entry ->
                            ProductGroup(
                                categoryName = entry.key,
                                itemCount = entry.value.size,
                                products = entry.value
                            )
                        }
                    }

                    productGroups = sortedGroups
                    hasLoadedProductsOnce = true
                    adapter.updateGroups(productGroups, activeOverlayProductId)

                    // Update UI Visibility
                    if (productGroups.isEmpty()) {
                        layoutEmptyState.visibility = View.VISIBLE
                        productRecyclerView.visibility = View.GONE
                        if (currentQuery.isBlank() && (selectedCategory == null || selectedCategory == "PRICELIST")) {
                            if (userRole == "owner" || userRole == "manager") {
                                triggerAddProductDialog()
                            }
                        }
                    } else {
                        layoutEmptyState.visibility = View.GONE
                        productRecyclerView.visibility = View.VISIBLE
                    }

                    ReusableDialogHelper.resetReloadCount()

                } catch (e: Exception) {
                    Log.e("HomeActivity", "Products load failed", e)
                    // Fallback empty state if load failed
                    if (productGroups.isEmpty()) {
                        layoutEmptyState.visibility = View.VISIBLE
                        productRecyclerView.visibility = View.GONE
                    }
                    ReusableDialogHelper.handleNetworkError(this@HomeActivity, e) {
                        loadProductsFromSupabase(true)
                    }
                } finally {
                    swipeRefreshLayout.isRefreshing = false
                    if (showLoading) {
                        shimmerContainer.stopShimmer()
                        shimmerContainer.visibility = View.GONE
                    }
                }
            }
        }

        swipeRefreshLayout.setOnRefreshListener {
            loadProductsFromSupabase(false)
            refreshCategoryTabs(currentStoreId)
        }
        swipeRefreshLayout.isNestedScrollingEnabled = false

        // Initial Load
        if (currentStoreId != null) {
            reloadProductsFn = {
                loadProductsFromSupabase(false)
                refreshCategoryTabs(currentStoreId)
            }
            loadProductsFromSupabase(true)
        }

        // --- Bottom Sheet & Search Behavior Implementation ---
        val bottomSheetBehavior = com.google.android.material.bottomsheet.BottomSheetBehavior.from(searchBarContainer)
        bottomSheetBehavior.isHideable = false
        bottomSheetBehavior.isFitToContents = true
        bottomSheetBehavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
        homeBottomSheetBehavior = bottomSheetBehavior

        fun updateRecyclerPadding(bottomHeight: Int) {
            val density = resources.displayMetrics.density
            val minPadding = (120 * density).toInt() // Minimum padding to clear the FAB button (80dp height + 32dp bottom margin)
            val safetyPadding = (16 * density).toInt()
            val targetPadding = maxOf(minPadding, bottomHeight + safetyPadding)
            if (productRecyclerView.paddingBottom != targetPadding) {
                productRecyclerView.setPadding(
                    productRecyclerView.paddingLeft,
                    productRecyclerView.paddingTop,
                    productRecyclerView.paddingRight,
                    targetPadding
                )
            }
        }
        updateRecyclerPadding(0)

        val btnSearchClear = findViewById<ImageView>(R.id.btnSearchClear)

        searchEditText.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s.toString().trim()
                btnSearchClear.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE
                searchJob?.cancel()
                searchJob = lifecycleScope.launch {
                    kotlinx.coroutines.delay(180)
                    loadProductsFromSupabase(false)
                }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        btnSearchClear.setOnClickListener {
            searchEditText.text.clear()
            currentQuery = ""
            searchJob?.cancel()
            loadProductsFromSupabase(false)
        }

        // When search field is focused (keyboard opens) → half-expand sheet so it doesn't
        // cover items behind the keyboard.
        searchEditText.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                sheetRevealJob?.cancel()
                val layoutSheetActions = findViewById<View>(R.id.layoutSheetActions)
                if (layoutSheetActions?.visibility == View.VISIBLE) {
                    layoutSheetActions.visibility = View.GONE
                    searchBarContainer.requestLayout()
                }
            }
        }

        // Search Button Click (Opens Search Bar State - State 2)
        searchItemButton?.setOnClickListener {
            val isOwnerOrManager = userRole == "owner" || userRole == "manager"
            val layoutSheetActions = findViewById<View>(R.id.layoutSheetActions)
            if (bottomSheetBehavior.state == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                layoutSheetActions?.visibility = View.GONE
                searchBarContainer.requestLayout()
                bottomSheetBehavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                searchEditText.requestFocus()
                showKeyboard(searchEditText)
            } else if (bottomSheetBehavior.state == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED && layoutSheetActions?.visibility == View.VISIBLE) {
                // Switch to Search Bar state (State 2)
                layoutSheetActions.visibility = View.GONE
                searchBarContainer.requestLayout()
                searchEditText.requestFocus()
                showKeyboard(searchEditText)
            } else {
                hideKeyboard(searchEditText)
                if (isOwnerOrManager) layoutSheetActions?.visibility = View.VISIBLE
                bottomSheetBehavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
            }
        }

        // Tap handle or handle container to toggle/expand between State 1, State 2, and State 3
        val handleClickListener = View.OnClickListener {
            val isOwnerOrManager = userRole == "owner" || userRole == "manager"
            val layoutSheetActions = findViewById<View>(R.id.layoutSheetActions)
            if (bottomSheetBehavior.state == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                if (isOwnerOrManager) {
                    layoutSheetActions?.visibility = View.VISIBLE
                } else {
                    layoutSheetActions?.visibility = View.GONE
                }
                searchBarContainer.requestLayout()
                bottomSheetBehavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            } else if (bottomSheetBehavior.state == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED && layoutSheetActions?.visibility == View.GONE && isOwnerOrManager) {
                // Expand from State 2 to State 3 (Full Controls)
                hideKeyboard(searchEditText)
                layoutSheetActions.visibility = View.VISIBLE
                searchBarContainer.requestLayout()
            } else {
                hideKeyboard(searchEditText)
                if (isOwnerOrManager) layoutSheetActions?.visibility = View.VISIBLE
                bottomSheetBehavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
            }
        }

        findViewById<View>(R.id.bottomSheetHandle)?.setOnClickListener(handleClickListener)
        findViewById<View>(R.id.bottomSheetHandleContainer)?.setOnClickListener(handleClickListener)

        // Bottom Sheet Behavior Callback
        bottomSheetBehavior.addBottomSheetCallback(object : com.google.android.material.bottomsheet.BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                val isOwnerOrManager = userRole == "owner" || userRole == "manager"
                val layoutSheetActions = findViewById<View>(R.id.layoutSheetActions)
                when (newState) {
                    com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_DRAGGING -> {
                        sheetRevealJob?.cancel()
                        if (isOwnerOrManager && layoutSheetActions?.visibility != View.VISIBLE) {
                            layoutSheetActions?.visibility = View.VISIBLE
                            searchBarContainer.requestLayout()
                        }
                    }
                    com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED -> {
                        searchItemButton?.visibility = View.GONE
                        btnHomeAddFab?.visibility = View.GONE
                        updateRecyclerPadding(bottomSheet.height)
                    }
                    com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HALF_EXPANDED -> {
                        searchItemButton?.visibility = View.GONE
                        btnHomeAddFab?.visibility = View.GONE
                        updateRecyclerPadding(0)
                    }
                    com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED -> {
                        searchItemButton?.visibility = View.VISIBLE
                        searchItemButton?.alpha = 1.0f
                        searchItemButton?.scaleX = 1.0f
                        searchItemButton?.scaleY = 1.0f

                        if (isOwnerOrManager) {
                            layoutSheetActions?.visibility = View.VISIBLE
                            btnHomeAddFab?.visibility = View.VISIBLE
                            btnHomeAddFab?.alpha = 1.0f
                            btnHomeAddFab?.scaleX = 1.0f
                            btnHomeAddFab?.scaleY = 1.0f
                        } else {
                            layoutSheetActions?.visibility = View.GONE
                            btnHomeAddFab?.visibility = View.GONE
                        }

                        hideKeyboard(searchEditText)
                        updateRecyclerPadding(0)
                    }
                    else -> {}
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                val isOwnerOrManager = userRole == "owner" || userRole == "manager"
                val fabAlpha = (1.0f - slideOffset * 2.0f).coerceIn(0f, 1f)
                val fabScale = (1.0f - slideOffset * 2.0f).coerceIn(0f, 1f)

                searchItemButton?.let { fab ->
                    if (fabAlpha > 0f) {
                        fab.visibility = View.VISIBLE
                        fab.alpha = fabAlpha
                        fab.scaleX = fabScale
                        fab.scaleY = fabScale
                    } else {
                        fab.visibility = View.GONE
                    }
                }

                if (isOwnerOrManager) {
                    btnHomeAddFab?.let { fab ->
                        if (fabAlpha > 0f) {
                            fab.visibility = View.VISIBLE
                            fab.alpha = fabAlpha
                            fab.scaleX = fabScale
                            fab.scaleY = fabScale
                        } else {
                            fab.visibility = View.GONE
                        }
                    }
                } else {
                    btnHomeAddFab?.visibility = View.GONE
                }
            }
        })

        productRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy > 10 && recyclerView.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    if (homeBottomSheetBehavior?.state != com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                        homeBottomSheetBehavior?.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
                    }
                }
            }
        })

        // Setup bottom sheet quick actions
        val btnManagePrices = findViewById<View>(R.id.btnManagePrices)
        btnManagePrices.setOnClickListener {
            val sId = currentStoreId ?: return@setOnClickListener
            val intent = Intent(this, ManageItemsActivity::class.java)
            intent.putExtra("storeId", sId)
            intent.putExtra("storeName", currentStoreName)
            intent.putExtra("branchName", currentBranchName)
            startActivity(intent)
        }

        val btnManageCategories = findViewById<View>(R.id.btnManageCategories)
        btnManageCategories.setOnClickListener {
            val sId = currentStoreId ?: return@setOnClickListener
            val intent = Intent(this, ManageCategoryActivity::class.java)
            intent.putExtra("storeId", sId)
            intent.putExtra("storeName", currentStoreName)
            intent.putExtra("branchName", currentBranchName)
            startActivity(intent)
        }

        // --- Category Logic ---
        setupCategoryTabs(currentStoreId) { category ->
            selectedCategory = category
            productRecyclerView.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
            loadProductsFromSupabase(true)
        }

        btnHomeAddFab?.setOnClickListener {
            if (currentStoreId.isNullOrBlank()) return@setOnClickListener
            AddEditItemDialogHelper.showAddOrEditItemDialog(
                activity = this@HomeActivity,
                storeId = currentStoreId!!,
                storeName = currentStoreName ?: "Store",
                onComplete = {
                    reloadProductsFn?.invoke()
                }
            )
        }

        // --- Actions ---
        addButton.setOnClickListener {
            if (currentStoreId.isNullOrBlank()) return@setOnClickListener
            AddEditItemDialogHelper.showAddOrEditItemDialog(
                activity = this@HomeActivity,
                storeId = currentStoreId!!,
                storeName = currentStoreName ?: "Store",
                onComplete = {
                    reloadProductsFn?.invoke()
                }
            )
        }

        notifIcon.setOnClickListener {
            startActivity(Intent(this, NotificationActivity::class.java))
        }

        // --- Store Options Menu ---
        btnStoreOptions.setOnClickListener {
            showStoreMenu()
        }

        loadNotifBadge()
        checkSubscriptionNotice()
    }

    private fun checkSubscriptionNotice() {
        val bannerCard = findViewById<androidx.cardview.widget.CardView>(R.id.cardSubscriptionBannerRoot) ?: return
        lifecycleScope.launch {
            try {
                val details = SubscriptionManager.fetchUserSubscriptionDetails(this@HomeActivity)
                SubscriptionNoticeHelper.bindBanner(this@HomeActivity, bannerCard, details)
            } catch (_: Exception) {}
        }
    }

    // --- Helper Methods ---

    /**
     * Expands the home bottom sheet fully for 1.5s on every navigation (owner/manager only).
     * After the delay it auto-hides. Any manual drag will cancel the auto-hide.
     */
    private fun revealBottomSheetOnce() {
        val bsb = homeBottomSheetBehavior ?: return
        sheetRevealJob?.cancel()
        searchBarContainer.post {
            // Expand it fully and keep it there. No more auto-hide timer.
            bsb.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        }
    }

    /**
     * Displays the Store Menu Modal (Dialog)
     */
    private fun showStoreMenu() {
        val sId = currentStoreId ?: return
        val sName = currentStoreName ?: "Store"
        val isOwner = userRole == "owner"

        val dialog = Dialog(this)
        val view = if (isOwner) {
            LayoutInflater.from(this).inflate(R.layout.dialog_owner_menu, null)
        } else {
            LayoutInflater.from(this).inflate(R.layout.dialog_store_details, null)
        }
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Set Dialog Width to 90% of Screen
        val width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)

        // Bind Common Header Views
        val txtStoreName = view.findViewById<TextView>(R.id.dialogStoreName)
        val txtStoreBranch = view.findViewById<TextView>(R.id.dialogStoreBranch)
        val txtStoreCategory = view.findViewById<TextView>(R.id.dialogStoreCategory)

        txtStoreName?.text = sName
        txtStoreBranch?.text = currentBranchName ?: ""
        txtStoreCategory?.text = currentStoreType ?: "Store Category"

        val txtCategoriesCount = view.findViewById<TextView>(R.id.dialogCategoriesCount)
        val txtItemsCount = view.findViewById<TextView>(R.id.dialogItemsCount)
        val txtMembersCount = view.findViewById<TextView>(R.id.dialogMembersCount)
        val txtOwnersCount = view.findViewById<TextView>(R.id.dialogOwnersCount)
        val txtManagersCount = view.findViewById<TextView>(R.id.dialogManagersCount)
        val txtEmployeesCount = view.findViewById<TextView>(R.id.dialogEmployeesCount)

        if (isOwner) {
            // 2x2 Grid Stat Tiles Navigation for Owners
            view.findViewById<View>(R.id.cardCategoriesTile)?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@HomeActivity, ManageCategoryActivity::class.java).apply {
                    putExtra("storeId", sId)
                    putExtra("storeName", sName)
                    putExtra("branchName", currentBranchName ?: "")
                }
                startActivity(intent)
            }

            view.findViewById<View>(R.id.cardItemsTile)?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@HomeActivity, ManageItemsActivity::class.java).apply {
                    putExtra("storeId", sId)
                    putExtra("storeName", sName)
                    putExtra("branchName", currentBranchName ?: "")
                }
                startActivity(intent)
            }

            view.findViewById<View>(R.id.cardMembersTile)?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@HomeActivity, ManageMembersActivity::class.java).apply {
                    putExtra("storeId", sId)
                    putExtra("storeName", sName)
                }
                startActivity(intent)
            }

            view.findViewById<View>(R.id.cardSukiTile)?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@HomeActivity, ManageSukiActivity::class.java).apply {
                    putExtra("storeId", sId)
                    putExtra("storeName", sName)
                }
                startActivity(intent)
            }

            // OWNER SPECIFIC BINDINGS
            view.findViewById<View>(R.id.layoutConvert)?.setOnClickListener {
                dialog.dismiss()
                exportPricelistToExcel()
            }

            view.findViewById<View>(R.id.layoutInvite)?.setOnClickListener {
                dialog.dismiss()
                lifecycleScope.launch {
                    val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(sId)
                    val members = try {
                        supabase.postgrest.rpc(
                            "get_store_members",
                            buildJsonObject { put("p_store_id", sId) }
                        ).decodeList<StoreMemberUser>()
                    } catch (_: Exception) { emptyList() }

                    if (members.size >= tierInfo.membersPerStoreLimit) {
                        SubscriptionManager.showCapacityReachedDialog(this@HomeActivity, "Staff Member", tierInfo.membersPerStoreLimit, "pro")
                    } else {
                        showInviteStaffWithCode(sId)
                    }
                }
            }

            view.findViewById<View>(R.id.layoutQRCode)?.setOnClickListener {
                dialog.dismiss()
                lifecycleScope.launch {
                    val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(sId)
                    if (!tierInfo.allowCustomerPairing) {
                        SubscriptionManager.showFeatureGatedDialog(
                            activity = this@HomeActivity,
                            featureName = "Store QR Code & Customer Pairing",
                            requiredTier = "pro"
                        )
                        return@launch
                    }
                    val intent = Intent(this@HomeActivity, StoreQrActivity::class.java).apply {
                        putExtra("storeId", sId)
                        putExtra("storeName", sName)
                        putExtra("displayId", view.findViewById<TextView>(R.id.dialogStoreId)?.text?.toString() ?: sId)
                        putExtra("storeLocation", currentBranchName ?: "Main Branch")
                    }
                    val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                        this@HomeActivity,
                        R.anim.slide_in_up,
                        R.anim.stay
                    )
                    startActivity(intent, options.toBundle())
                }
            }

            view.findViewById<View>(R.id.layoutSettings)?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@HomeActivity, ManageStoreActivity::class.java).apply {
                    putExtra("storeId", sId)
                    putExtra("storeName", sName)
                }
                startActivity(intent)
            }

            val btnUpgradeStore = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnUpgradeStore)
            var isUpgradedStore = false
            lifecycleScope.launch {
                val modeState = PosRepository.fetchStoreModeState(sId)
                if (modeState != null && modeState.first && dialog.isShowing) {
                    isUpgradedStore = true
                    btnUpgradeStore?.apply {
                        text = "Switch to POS Mode"
                        isAllCaps = false
                        setBackgroundResource(R.drawable.bg_btn_teal_outline)
                        setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.presyo_teal))
                    }
                }
            }

            btnUpgradeStore?.setOnClickListener {
                dialog.dismiss()
                if (isUpgradedStore) {
                    ReusableDialogHelper.showCustomDialog(
                        context = this@HomeActivity,
                        title = "Switch to POS Mode",
                        message = "Switch \"$sName\" back to POS Mode? All managers and sales staff will also return to POS Mode.",
                        positiveButtonText = "Switch",
                        positiveAction = {
                            lifecycleScope.launch {
                                val res = PosRepository.setStoreActiveMode(sId, "pos")
                                if (res.isSuccess) {
                                    PosUpgradeStoreDialogHelper.launchPosHome(
                                        activity = this@HomeActivity,
                                        storeId = sId,
                                        storeName = sName,
                                        branchName = currentBranchName,
                                        userRole = userRole ?: "owner"
                                    )
                                    finish()
                                } else {
                                    Toast.makeText(
                                        this@HomeActivity,
                                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not switch to POS Mode."),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        negativeButtonText = "Cancel"
                    )
                } else {
                    PosUpgradeStoreDialogHelper.openUpgradeStoreFlow(
                        activity = this@HomeActivity,
                        scope = lifecycleScope,
                        storeId = sId,
                        storeName = sName,
                        branchName = currentBranchName,
                        userRole = "owner",
                        openSlotManagerEvenIfUpgraded = false
                    )
                }
            }

            view.findViewById<View>(R.id.btnDone)?.setOnClickListener {
                dialog.dismiss()
            }
        } else {
            // STAFF/MANAGER SPECIFIC BINDINGS
            view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
                dialog.dismiss()
            }

            view.findViewById<View>(R.id.btnLeaveStore)?.setOnClickListener {
                val isUserOwner = userRole == "owner"
                showLeaveDeleteConfirmation(sId, sName, isDelete = false, isOwner = isUserOwner, menuDialog = dialog)
            }
        }

        // Common stats loading and layout setup
        val txtRoleDesignation = view.findViewById<TextView>(R.id.textRoleDesignation)
        val txtStoreId = view.findViewById<TextView>(R.id.dialogStoreId)
        val txtCreatedAt = view.findViewById<TextView>(R.id.dialogCreatedAt)
        val txtVisibilityStatus = view.findViewById<TextView>(R.id.dialogVisibilityStatus)
        val txtJoinCode = view.findViewById<TextView>(R.id.dialogJoinCode)
        val txtSukiCount = view.findViewById<TextView>(R.id.dialogSukiCount)

        val shimmerLayout = view.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.dialogShimmerLayout)
        val statsLayout = view.findViewById<android.view.View>(R.id.dialogStatsLayout)

        val displayRole = when (userRole?.lowercase(Locale.ROOT)) {
            "owner" -> "Owner"
            "employee", "staff" -> "Sales staff"
            "manager" -> "Manager"
            else -> "Staff"
        }
        val prefix = "You are the "
        val suffix = " of this store."
        val fullText = "$prefix$displayRole$suffix"
        val spannable = android.text.SpannableString(fullText)
        val start = prefix.length
        val end = start + displayRole.length
        spannable.setSpan(
            android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
            start,
            end,
            android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        txtRoleDesignation?.text = spannable

        txtStoreId?.text = "SID25-009"

        shimmerLayout?.startShimmer()
        shimmerLayout?.visibility = android.view.View.VISIBLE
        statsLayout?.visibility = android.view.View.GONE

        lifecycleScope.launch {
            try {
                // 1. Fetch categories count
                val categories = supabase.postgrest.rpc(
                    "get_user_categories",
                    buildJsonObject { put("p_store_id", sId) }
                ).decodeList<UserCategoryRow>()
                val categoriesCount = categories.size

                // 2. Fetch products count
                val products = supabase.postgrest.rpc(
                    "get_store_products",
                    buildJsonObject { put("p_store_id", sId) }
                ).decodeList<UserProductRow>()
                val productsCount = products.size

                // 3. Fetch members count & details
                val members = supabase.postgrest.rpc(
                    "get_store_members",
                    buildJsonObject { put("p_store_id", sId) }
                ).decodeList<StoreMemberUser>()

                val ownersCount = members.count { it.role.equals("owner", ignoreCase = true) }
                val managersCount = members.count { it.role.equals("manager", ignoreCase = true) }
                val employeesCount = members.count { it.role.equals("employee", ignoreCase = true) }
                val totalMembers = members.size

                txtOwnersCount?.text = ownersCount.toString()
                txtManagersCount?.text = managersCount.toString()
                txtEmployeesCount?.text = employeesCount.toString()

                // Use RPC to bypass RLS and get actual suki count
                val sukiCount = try {
                    supabase.postgrest.rpc(
                        "get_store_suki_count",
                        buildJsonObject { put("p_store_id", sId) }
                    ).decodeAs<Int>()
                } catch (e: Exception) {
                    0
                }
                txtSukiCount?.text = sukiCount.toString()

                val userDetails = try {
                    SubscriptionManager.fetchUserSubscriptionDetails(this@HomeActivity)
                } catch (_: Exception) {
                    SubscriptionManager.getCachedSubscriptionDetails(this@HomeActivity)
                }

                // 4. Fetch store details for staff/owner
                @Serializable
                data class StoreDetailsRow(val id: String, val display_id: String? = null, val created_at: String? = null, val is_public: Boolean = false, val invite_code: String? = null, val invite_code_created_at: String? = null, val subscription_tier: String? = null)
                val rows = supabase.postgrest["stores"].select {
                    filter { eq("id", sId) }
                    limit(1)
                }.decodeList<StoreDetailsRow>()
                
                val storeRow = rows.firstOrNull()
                val tierInfo = try {
                    SubscriptionManager.fetchStoreSubscriptionTier(sId)
                } catch (_: Exception) {
                    SubscriptionManager.TIER_FREE
                }
                view.findViewById<View>(R.id.imgQrProStar)?.visibility = if (tierInfo.allowCustomerPairing) View.GONE else View.VISIBLE
                val isVip = SubscriptionManager.isVipTier(tierInfo.id) || tierInfo.categoriesPerStoreLimit >= 90000

                txtCategoriesCount?.text = SubscriptionManager.formatCountWithLimit(categoriesCount, tierInfo.categoriesPerStoreLimit, isVip)
                txtItemsCount?.text = SubscriptionManager.formatCountWithLimit(productsCount, tierInfo.itemsPerStoreLimit, isVip)
                txtMembersCount?.text = SubscriptionManager.formatCountWithLimit(totalMembers, tierInfo.membersPerStoreLimit, isVip)

                if (storeRow != null) {
                    txtStoreId?.text = storeRow.display_id ?: storeRow.id
                    // format created_at date
                    val rawDate = storeRow.created_at?.split("T")?.firstOrNull() ?: ""
                    val dateText = try {
                        val inputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        val parsedDate = inputFormat.parse(rawDate)
                        if (parsedDate != null) {
                            val outputFormat = SimpleDateFormat("MM/dd/yyyy", Locale.US)
                            outputFormat.format(parsedDate)
                        } else {
                            rawDate
                        }
                    } catch (_: Exception) {
                        rawDate
                    }
                    txtCreatedAt?.text = dateText
                    txtVisibilityStatus?.text = if (storeRow.is_public) "Public" else "Private"

                    // Check invite code expiration
                    val inviteCode = storeRow.invite_code
                    val createdIso = storeRow.invite_code_created_at
                    val createdMillis = parseInviteCreatedMillis(createdIso)
                    val isExpired = createdMillis == null || (System.currentTimeMillis() - createdMillis > 86400000L)
                    
                    txtJoinCode?.text = if (isExpired || inviteCode.isNullOrBlank()) {
                        "Expired"
                    } else {
                        inviteCode
                    }
                }
            } catch (e: Exception) {
                Log.e("HomeActivity", "Details loading failed", e)
            } finally {
                shimmerLayout?.stopShimmer()
                shimmerLayout?.visibility = android.view.View.GONE
                statsLayout?.visibility = android.view.View.VISIBLE
            }
        }

        dialog.show()
    }

    private fun showLeaveDeleteConfirmation(storeId: String, storeName: String, isDelete: Boolean, isOwner: Boolean = false, menuDialog: Dialog) {
        val confirmDialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_reusable_template, null)
        confirmDialog.setContentView(view)
        confirmDialog.setCancelable(true)
        confirmDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val title = view.findViewById<TextView>(R.id.dialogTitle)
        val message = view.findViewById<TextView>(R.id.dialogMessage)
        val btnCancel = view.findViewById<Button>(R.id.btnNegative)
        val btnAction = view.findViewById<Button>(R.id.btnPositive)

        if (isDelete) {
            title.text = "Delete Store"
            message.text = "Are you sure you want to delete this store?\n\nYour store \"$storeName\" permanently erase all products, members, and data. This cannot be undone."
            btnAction.text = "Delete"
        } else {
            title.text = "Leave Store"
            if (isOwner) {
                message.text = "Are you sure you want to leave this store?\n\nThe store will remain active, but you will lose all access and ownership rights."
            } else {
                message.text = "Are you sure you want to leave this store?\n\nYou will no longer be a member of this store."
            }
            btnAction.text = "Leave"
        }

        btnCancel.text = "Cancel"
        btnCancel.setOnClickListener { confirmDialog.dismiss() }

        btnAction.setOnClickListener {
            lifecycleScope.launch {
                try {
                    if (isDelete) {
                        supabase.postgrest["stores"].delete { filter { eq("id", storeId) } }
                        Toast.makeText(this@HomeActivity, "Store deleted successfully.", Toast.LENGTH_SHORT).show()
                    } else {
                        supabase.postgrest.rpc("leave_store", buildJsonObject { put("p_store_id", storeId) })
                        Toast.makeText(this@HomeActivity, "You have left the store.", Toast.LENGTH_SHORT).show()
                    }
                    confirmDialog.dismiss()
                    menuDialog.dismiss()
                    val intent = Intent(this@HomeActivity, StoreActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("from_home", true)
                    }
                    startActivity(intent)
                    finish() // Return to Store Selection
                } catch (e: Exception) {
                    val errorMsg = if (e.message?.contains("sole owner", true) == true)
                        "You are the only owner. Delete the store instead."
                    else "Action failed. Check internet."
                    Toast.makeText(this@HomeActivity, errorMsg, Toast.LENGTH_LONG).show()
                }
            }
        }
        confirmDialog.show()
        confirmDialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // --- Invite Code Logic ---

    private fun parseInviteCreatedMillis(createdIso: String?): Long? {
        if (createdIso.isNullOrBlank()) return null
        val clean = createdIso.trim().replace("T", " ").replace("Z", "")
        return try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            sdf.parse(clean)?.time
        } catch (_: Exception) {
            try {
                val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                sdf.parse(clean)?.time
            } catch (_: Exception) { null }
        }
    }

    private fun startInviteCountdown(expiryText: TextView, codeText: TextView, copyBtn: View, expiryMillis: Long) {
        inviteCodeCountdownJob?.cancel()
        inviteCodeCountdownJob = lifecycleScope.launch {
            try {
                while (true) {
                    val remaining = expiryMillis - System.currentTimeMillis()
                    if (remaining <= 0) {
                        codeText.visibility = View.VISIBLE
                        copyBtn.visibility = View.VISIBLE
                        expiryText.text = "Code expired"
                        break
                    }
                    val hrs = remaining / 3600000
                    val mins = (remaining % 3600000) / 60000
                    val secs = (remaining % 60000) / 1000
                    expiryText.text = String.format("Expires in %02d:%02d:%02d", hrs, mins, secs)
                    kotlinx.coroutines.delay(1000)
                }
            } catch (_: Exception) {
                expiryText.text = "Expires soon"
            }
        }
    }

    private fun showInviteStaffWithCode(storeId: String) {
        lifecycleScope.launch {
            try {
                val rows = supabase.postgrest["stores"].select {
                    filter { eq("id", storeId) }
                    limit(1)
                }.decodeList<StoreInviteFields>()
                val row = rows.firstOrNull()
                val code = row?.invite_code
                val createdIso = row?.invite_code_created_at

                val createdMillis = parseInviteCreatedMillis(createdIso)
                val expiryMillis = createdMillis?.plus(86400000L)

                runOnUiThread {
                    showInviteStaffDialog(code, expiryMillis)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@HomeActivity, "Unable to fetch code.", Toast.LENGTH_SHORT).show()
                    showInviteStaffDialog(null, null)
                }
            }
        }
    }

    private fun showInviteStaffDialog(inviteCode: String?, expiryMillis: Long?) {
        val dialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_invite_staff, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)

        val layoutDirectInvitation = view.findViewById<View>(R.id.layoutDirectInvitation)
        val layoutJoinStoreCode = view.findViewById<View>(R.id.layoutJoinStoreCode)
        val btnSwitchToCode = view.findViewById<View>(R.id.btnSwitchToCode)
        val btnSwitchToDirect = view.findViewById<View>(R.id.btnSwitchToDirect)
        val btnDone = view.findViewById<View>(R.id.btnDone)

        val layoutCodeInactive = view.findViewById<View>(R.id.layoutCodeInactive)
        val layoutCodeActive = view.findViewById<View>(R.id.layoutCodeActive)

        val codeText = view.findViewById<TextView>(R.id.storeCodeText)
        val expiryText = view.findViewById<TextView>(R.id.inviteCodeExpiry)
        val copyBtnActive = view.findViewById<View>(R.id.btnCopyCodeActive)

        val btnGenerateCodeInactive = view.findViewById<View>(R.id.btnGenerateCodeInactive)
        val btnGenerateCodeActive = view.findViewById<View>(R.id.btnGenerateCodeActive)
        val btnRevokeCodeActive = view.findViewById<View>(R.id.btnRevokeCodeActive)

        val searchInput = view.findViewById<EditText>(R.id.searchInput)
        val searchLoader = view.findViewById<View>(R.id.searchLoader)
        val textNotFound = view.findViewById<TextView>(R.id.textNotFound)
        val userResultContainer = view.findViewById<LinearLayout>(R.id.userResultContainer)
        val foundAvatar = view.findViewById<View>(R.id.foundUserAvatar) as? ImageView
        val foundName = view.findViewById<TextView>(R.id.foundUserName)
        val foundDetails = view.findViewById<TextView>(R.id.foundUserDetails)
        val btnInvite = view.findViewById<Button>(R.id.btnInvite)
        val inviteErrorText = view.findViewById<TextView>(R.id.inviteErrorText)

        var selectedUser: SearchedUser? = null
        val searchHandler = Handler(Looper.getMainLooper())
        var searchRunnable: Runnable? = null

        fun updateCodeUI(code: String?, expiresAt: Long?) {
            inviteCodeCountdownJob?.cancel()
            val now = System.currentTimeMillis()
            val isValid = !code.isNullOrBlank() && expiresAt != null && expiresAt > now

            if (isValid) {
                layoutCodeInactive.visibility = View.GONE
                layoutCodeActive.visibility = View.VISIBLE
                codeText.text = code
                startInviteCountdown(expiryText, codeText, copyBtnActive, expiresAt)
            } else {
                layoutCodeInactive.visibility = View.VISIBLE
                layoutCodeActive.visibility = View.GONE
                expiryText.text = ""
            }
        }
        updateCodeUI(inviteCode, expiryMillis)

        btnSwitchToCode.setOnClickListener {
            layoutDirectInvitation.visibility = View.GONE
            layoutJoinStoreCode.visibility = View.VISIBLE
        }

        btnSwitchToDirect.setOnClickListener {
            layoutJoinStoreCode.visibility = View.GONE
            layoutDirectInvitation.visibility = View.VISIBLE
        }

        btnDone.setOnClickListener {
            dialog.dismiss()
        }

        copyBtnActive.setOnClickListener {
            val code = codeText.text.toString()
            if (code.isNotEmpty()) {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Store Code", code)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "Code copied.", Toast.LENGTH_SHORT).show()
            }
        }

        fun generateCode() {
            if (userRole != "owner") {
                Toast.makeText(this, "Only owner can generate codes.", Toast.LENGTH_SHORT).show()
                return
            }
            val sId = currentStoreId ?: return
            btnGenerateCodeInactive.isEnabled = false
            btnGenerateCodeActive.isEnabled = false

            lifecycleScope.launch {
                try {
                    val params = buildJsonObject { put("p_store_id", sId) }
                    val rows = supabase.postgrest.rpc("regenerate_invite_code", params).decodeList<InviteCodeReturn>()
                    val row = rows.firstOrNull()
                    val newCode = row?.invite_code
                    val created = row?.invite_code_created_at

                    val newCreatedMillis = parseInviteCreatedMillis(created)
                    val newExpiry = newCreatedMillis?.plus(86400000L)

                    runOnUiThread {
                        updateCodeUI(newCode, newExpiry)
                        Toast.makeText(this@HomeActivity, "Code updated.", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this@HomeActivity, "Failed to generate code.", Toast.LENGTH_SHORT).show()
                } finally {
                    btnGenerateCodeInactive.isEnabled = true
                    btnGenerateCodeActive.isEnabled = true
                }
            }
        }

        btnGenerateCodeInactive.setOnClickListener { generateCode() }
        btnGenerateCodeActive.setOnClickListener { generateCode() }

        btnRevokeCodeActive.setOnClickListener {
            if (userRole != "owner") {
                Toast.makeText(this, "Only owner can revoke codes.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sId = currentStoreId ?: return@setOnClickListener
            btnRevokeCodeActive.isEnabled = false

            lifecycleScope.launch {
                try {
                    supabase.postgrest.from("stores").update(
                        buildJsonObject {
                            put("invite_code", null as String?)
                            put("invite_code_created_at", null as String?)
                        }
                    ) {
                        filter {
                            eq("id", sId)
                        }
                    }
                    runOnUiThread {
                        updateCodeUI(null, null)
                        Toast.makeText(this@HomeActivity, "Code revoked.", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this@HomeActivity, "Failed to revoke code.", Toast.LENGTH_SHORT).show()
                } finally {
                    btnRevokeCodeActive.isEnabled = true
                }
            }
        }

        fun toggleInviteButton() {
            btnInvite.isEnabled = selectedUser != null
            btnInvite.alpha = if (selectedUser != null) 1.0f else 0.5f
        }

        val performSearch = { query: String ->
            searchLoader.visibility = View.VISIBLE
            textNotFound.visibility = View.GONE
            userResultContainer.visibility = View.GONE
            selectedUser = null
            toggleInviteButton()

            lifecycleScope.launch {
                try {
                    val results = supabase.postgrest.rpc("search_app_user", buildJsonObject { put("search_term", query) }).decodeList<SearchedUser>()
                    searchLoader.visibility = View.GONE

                    if (results.isNotEmpty()) {
                        val user = results[0]
                        selectedUser = user

                        userResultContainer.visibility = View.VISIBLE
                        foundName.text = user.name ?: "Unnamed User"
                        val code = user.user_code ?: "NO-ID"
                        val email = user.email ?: ""
                        foundDetails.text = "$code • $email"

                        if (!user.avatar_url.isNullOrBlank()) {
                            foundAvatar?.load(user.avatar_url) {
                                crossfade(true)
                                transformations(CircleCropTransformation())
                            }
                        } else {
                            foundAvatar?.setImageResource(R.drawable.avatar_default)
                        }
                    } else {
                        textNotFound.visibility = View.VISIBLE
                    }
                } catch (e: Exception) {
                    Log.e("InviteStaff", "Search failed", e)
                    searchLoader.visibility = View.GONE
                    textNotFound.text = "Error searching user."
                    textNotFound.visibility = View.VISIBLE
                }
                toggleInviteButton()
            }
        }

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchRunnable?.let { searchHandler.removeCallbacks(it) }
                inviteErrorText.visibility = View.GONE
                val query = s.toString().trim()
                if (query.isEmpty()) {
                    searchLoader.visibility = View.GONE
                    textNotFound.visibility = View.GONE
                    userResultContainer.visibility = View.GONE
                    selectedUser = null
                    toggleInviteButton()
                    return
                }
                searchRunnable = Runnable { performSearch(query) }
                searchHandler.postDelayed(searchRunnable!!, 500)
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        val spinnerRole = view.findViewById<android.widget.AutoCompleteTextView>(R.id.spinnerRole)
        val rolesDisplay = listOf("View only price list", "Manage prices")
        val rolesValue = listOf("employee", "manager")
        val adp = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, rolesDisplay)
        spinnerRole.setAdapter(adp)
        spinnerRole.setText(rolesDisplay[0], false)

        view.findViewById<Button>(R.id.btnBack).setOnClickListener { dialog.dismiss() }

        btnInvite.setOnClickListener {
            val user = selectedUser ?: return@setOnClickListener
            val sId = currentStoreId ?: return@setOnClickListener
            val roleText = spinnerRole.text.toString()
            val roleIdx = rolesDisplay.indexOf(roleText).coerceAtLeast(0)
            val selectedRole = rolesValue.getOrElse(roleIdx) { "employee" }

            lifecycleScope.launch {
                val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(sId)
                val members = try {
                    supabase.postgrest.rpc(
                        "get_store_members",
                        buildJsonObject { put("p_store_id", sId) }
                    ).decodeList<StoreMemberUser>()
                } catch (_: Exception) { emptyList() }

                if (members.size >= tierInfo.membersPerStoreLimit) {
                    SubscriptionManager.showCapacityReachedDialog(this@HomeActivity, "Staff Member", tierInfo.membersPerStoreLimit, "pro")
                    return@launch
                }

                ReusableDialogHelper.checkSukiAndInvite(
                    context = this@HomeActivity,
                    coroutineScope = lifecycleScope,
                    userId = user.id,
                    userName = user.name ?: "Unnamed User",
                    userEmail = user.email ?: "",
                    storeId = sId,
                    selectedRoleValue = selectedRole,
                    onStartInviting = {
                        btnInvite.text = "Inviting..."
                        btnInvite.isEnabled = false
                    },
                    onInvitationSent = {
                        Toast.makeText(this@HomeActivity, "Invitation sent to ${user.name}", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    },
                    onInvitationFailed = { error ->
                        if (error.isNotEmpty()) {
                            inviteErrorText.text = if (error.contains("already a member", ignoreCase = true)) "User is already a member." else "Failed to send invitation."
                            inviteErrorText.visibility = View.VISIBLE
                        }
                        btnInvite.text = "Invite"
                        btnInvite.isEnabled = true
                    }
                )
            }
        }

        dialog.setOnDismissListener { inviteCodeCountdownJob?.cancel() }
        dialog.show()
    }

    private fun showImportDialogForStore(storeId: String?, storeName: String?) {
        val intent = Intent(this, AddMultipleItemsActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("showImportDialog", true)
        }
        startActivity(intent)
    }

    /**
     * Updates the UI Layout based on the user's role.
     * Specific request: For Staff, hide add button and widen search bar to center.
     */
    private fun updateUiForRole(role: String?) {
        val isOwnerOrManager = role == "owner" || role == "manager"
        val layoutSheetActions = findViewById<View>(R.id.layoutSheetActions)
        val bottomSheetHandle = findViewById<View>(R.id.bottomSheetHandle)
        val bottomSheetHandleContainer = findViewById<View>(R.id.bottomSheetHandleContainer)

        // Yellow drawer handle is ALWAYS revealed for all roles
        bottomSheetHandle?.visibility = View.VISIBLE
        bottomSheetHandleContainer?.visibility = View.VISIBLE

        if (isOwnerOrManager) {
            layoutSheetActions?.visibility = View.VISIBLE
            addButton.visibility = View.VISIBLE
            if (homeBottomSheetBehavior?.state == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                btnHomeAddFab?.visibility = View.VISIBLE
                btnHomeAddFab?.alpha = 1.0f
                btnHomeAddFab?.scaleX = 1.0f
                btnHomeAddFab?.scaleY = 1.0f
            } else {
                btnHomeAddFab?.visibility = View.GONE
            }
        } else {
            layoutSheetActions?.visibility = View.GONE
            addButton.visibility = View.GONE
            btnHomeAddFab?.visibility = View.GONE
        }

        try {
            val behavior = com.google.android.material.bottomsheet.BottomSheetBehavior.from(searchBarContainer)
            behavior.isDraggable = true
        } catch (e: Exception) {
            Log.e("HomeActivity", "Failed to update bottom sheet draggable state", e)
        }
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        isKeyboardOpen = true
    }

    // --- Search and Scroll Helper Methods (Obsolete in Bottom Sheet design) ---

    private fun showSearchBar(showKeyboard: Boolean) {
        // Obsolete in new bottom sheet layout
    }

    private fun hideSearchBar(hideKeyboard: Boolean) {
        // Obsolete in new bottom sheet layout
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
        searchEditText.clearFocus()
        isKeyboardOpen = false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val v = currentFocus
            if (v is EditText) {
                val outRect = Rect()
                v.getGlobalVisibleRect(outRect)
                if (!outRect.contains(event.rawX.toInt(), event.rawY.toInt())) {
                    hideKeyboard(v)
                }
            }
            if (homeBottomSheetBehavior != null && homeBottomSheetBehavior?.state != com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                val sheetRect = Rect()
                searchBarContainer.getGlobalVisibleRect(sheetRect)
                if (!sheetRect.contains(event.rawX.toInt(), event.rawY.toInt())) {
                    val isOwnerOrManager = userRole == "owner" || userRole == "manager"
                    if (isOwnerOrManager) {
                        findViewById<View>(R.id.layoutSheetActions)?.visibility = View.VISIBLE
                    }
                    homeBottomSheetBehavior?.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun showLogoutDialog(drawerLayout: DrawerLayout) {
        val dialog = android.app.Dialog(this)
        val view = android.view.LayoutInflater.from(this).inflate(R.layout.dialog_reusable_template, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        view.findViewById<TextView>(R.id.dialogTitle).text = "Logout"
        view.findViewById<TextView>(R.id.dialogMessage).text = "Are you sure you want to log out?\n\nYou can sign back in anytime. See you again soon!"
        val btnNegative = view.findViewById<android.widget.Button>(R.id.btnNegative)
        val btnPositive = view.findViewById<android.widget.Button>(R.id.btnPositive)
        btnNegative.text = "Cancel"
        btnNegative.setOnClickListener { dialog.dismiss() }
        btnPositive.text = "Logout"
        btnPositive.setOnClickListener {
            lifecycleScope.launch {
                try { SupabaseAuthService.signOut() } catch (_: Exception) { }
                val intent = Intent(this@HomeActivity, LoginActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivity(intent)
                finish()
            }
            dialog.dismiss()
            drawerLayout.close()
        }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun loadStoreDetails(storeId: String, storeName: String?, storeText: TextView, storeBranchText: TextView) {
        lifecycleScope.launch {
            try {
                val rows = supabase.postgrest.rpc("get_user_stores").decodeList<UserStoreRow>()
                val row = rows.firstOrNull { it.store_id == storeId }
                storeText.text = row?.name ?: (storeName ?: "Store")
                storeBranchText.text = row?.branch ?: ""
                // SAVE BRANCH NAME FOR DIALOG
                currentBranchName = row?.branch ?: ""
            } catch (e: Exception) {
                Log.e("HomeActivity", "Store header load failed", e)
            }
        }
    }

    private fun setupCategoryTabs(
        storeId: String?,
        onCategorySelected: (String?) -> Unit
    ) {
        val categoryTabsRecyclerView = findViewById<RecyclerView>(R.id.categoryTabsRecyclerView)
        categoryTabsRecyclerView?.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            this, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false
        )

        val initialList = listOf("ALL ITEMS")
        categoryTabAdapter = com.presyohan.app.adapter.CategoryTabAdapter(
            categories = initialList,
            selectedCategory = selectedCategory,
            onCategorySelected = { category ->
                selectedCategory = category
                onCategorySelected(category)
            }
        )
        categoryTabsRecyclerView?.adapter = categoryTabAdapter

        refreshCategoryTabs(storeId)
    }

    private fun refreshCategoryTabs(storeId: String?) {
        val sId = storeId ?: return
        lifecycleScope.launch {
            try {
                val rows = supabase.postgrest.rpc(
                    "get_user_categories",
                    buildJsonObject { put("p_store_id", sId) }
                ).decodeList<UserCategoryRow>()

                val updatedList = mutableListOf("ALL ITEMS")
                for (row in rows) {
                    val catName = row.name.trim()
                    if (catName.isNotEmpty() && !updatedList.any { it.equals(catName, ignoreCase = true) }) {
                        updatedList.add(catName)
                    }
                }

                categoryTabAdapter?.updateCategories(updatedList, selectedCategory)
            } catch (e: Exception) {
                Log.e("HomeActivity", "Failed to refresh category tabs: ${e.localizedMessage}")
            }
        }
    }

    private fun showManageItemDialog(product: com.presyohan.app.adapter.Product, storeId: String?, storeName: String?) {
        val dialog = android.app.Dialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_manage_item, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        view.findViewById<TextView>(R.id.textProductName).text = product.name
        val descView = view.findViewById<TextView>(R.id.textProductDescription)
        if (product.description.isBlank()) {
            descView.visibility = View.GONE
        } else {
            descView.visibility = View.VISIBLE
            descView.text = product.description
        }
        view.findViewById<TextView>(R.id.textProductPrice).text = "₱%,.2f".format(java.util.Locale.US, product.price)
        view.findViewById<TextView>(R.id.textProductUnit).text = product.volume

        view.findViewById<ImageView>(R.id.btnEdit).setOnClickListener {
            if (storeId.isNullOrBlank()) return@setOnClickListener
            dialog.dismiss()
            AddEditItemDialogHelper.showAddOrEditItemDialog(
                activity = this@HomeActivity,
                storeId = storeId,
                storeName = storeName ?: "Store",
                productData = EditProductData(
                    id = product.id,
                    name = product.name,
                    description = product.description,
                    price = product.price,
                    unit = product.volume,
                    category = product.category,
                    isPublic = product.is_public
                ),
                onComplete = {
                    reloadProductsFn?.invoke()
                }
            )
        }
        view.findViewById<ImageView>(R.id.btnDelete).setOnClickListener {
            val confirmDialog = android.app.Dialog(this)
            val confirmView = layoutInflater.inflate(R.layout.dialog_reusable_template, null)
            confirmDialog.setContentView(confirmView)
            confirmDialog.setCancelable(true)
            confirmDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

            confirmView.findViewById<TextView>(R.id.dialogTitle).text = "Delete Item"
            confirmView.findViewById<TextView>(R.id.dialogMessage).text = "Are you sure you want to delete this item?"
            val btnNegative = confirmView.findViewById<android.widget.Button>(R.id.btnNegative)
            val btnPositive = confirmView.findViewById<android.widget.Button>(R.id.btnPositive)
            btnNegative.text = "Cancel"
            btnNegative.setOnClickListener { confirmDialog.dismiss() }
            btnPositive.text = "Delete"
            btnPositive.setOnClickListener {
                if(storeId != null) {
                    lifecycleScope.launch {
                        try {
                            supabase.postgrest["products"].delete { filter { eq("id", product.id); eq("store_id", storeId) } }
                            Toast.makeText(this@HomeActivity, "Item deleted.", Toast.LENGTH_SHORT).show()
                            deleteCategoryIfEmpty(storeId, product.category.trim())
                            confirmDialog.dismiss()
                            dialog.dismiss()
                            recreate()
                        } catch(e: Exception) { Toast.makeText(this@HomeActivity, "Error deleting", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            confirmDialog.show()
            confirmDialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.90).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        dialog.show()
    }

    private fun showDeleteConfirmationDialog(product: com.presyohan.app.adapter.Product) {
        val sId = currentStoreId ?: return
        val confirmDialog = android.app.Dialog(this)
        val confirmView = layoutInflater.inflate(R.layout.dialog_reusable_template, null)
        confirmDialog.setContentView(confirmView)
        confirmDialog.setCancelable(true)
        confirmDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        confirmView.findViewById<TextView>(R.id.dialogTitle).text = "Delete Item"
        confirmView.findViewById<TextView>(R.id.dialogMessage).text = "Are you sure you want to delete this item?"
        val btnNegative = confirmView.findViewById<android.widget.Button>(R.id.btnNegative)
        val btnPositive = confirmView.findViewById<android.widget.Button>(R.id.btnPositive)
        btnNegative.text = "Cancel"
        btnNegative.setOnClickListener { confirmDialog.dismiss() }
        btnPositive.text = "Delete"
        btnPositive.setOnClickListener {
            confirmDialog.dismiss()
            
            // Backup the current state for rollback
            val backupGroups = productGroups
            
            // Optimistic UI update: remove item locally
            val updatedGroups = productGroups.map { group ->
                if (group.products.any { it.id == product.id }) {
                    val remainingProducts = group.products.filter { it.id != product.id }
                    group.copy(products = remainingProducts, itemCount = remainingProducts.size)
                } else {
                    group
                }
            }.filter { it.itemCount > 0 }
            
            productGroups = updatedGroups
            val mainRecyclerView = findViewById<RecyclerView>(R.id.productRecyclerView)
            val emptyStateView = findViewById<View>(R.id.layoutEmptyState)
            
            (mainRecyclerView.adapter as? com.presyohan.app.adapter.CategoryGroupAdapter)?.updateGroups(productGroups, activeOverlayProductId)
            
            if (productGroups.isEmpty()) {
                emptyStateView.visibility = View.VISIBLE
                mainRecyclerView.visibility = View.GONE
            }
            
            lifecycleScope.launch {
                try {
                    supabase.postgrest["products"].delete { filter { eq("id", product.id); eq("store_id", sId) } }
                    Toast.makeText(this@HomeActivity, "Item deleted.", Toast.LENGTH_SHORT).show()
                    deleteCategoryIfEmpty(sId, product.category.trim())
                    // Refresh state to match Supabase exactly
                    reloadProductsFn?.invoke()
                } catch(e: Exception) {
                    Toast.makeText(this@HomeActivity, "Failed to delete item. Reverting change.", Toast.LENGTH_SHORT).show()
                    // Rollback UI update
                    productGroups = backupGroups
                    (mainRecyclerView.adapter as? com.presyohan.app.adapter.CategoryGroupAdapter)?.updateGroups(productGroups, activeOverlayProductId)
                    if (productGroups.isNotEmpty()) {
                        emptyStateView.visibility = View.GONE
                        mainRecyclerView.visibility = View.VISIBLE
                    }
                }
            }
        }
        confirmDialog.show()
        confirmDialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun loadNotifBadge() {
        val notifDot = findViewById<View>(R.id.notifDot)
        val userIdNotif = SupabaseProvider.client.auth.currentUserOrNull()?.id
        if (notifDot != null && userIdNotif != null) {
            lifecycleScope.launch {
                try {
                    val rows = SupabaseProvider.client.postgrest["notifications"].select {
                        filter {
                            eq("receiver_user_id", userIdNotif)
                            eq("read", false)
                        }
                        limit(1)
                    }.decodeList<com.presyohan.app.HomeActivity.NotificationRow>()
                    notifDot.visibility = if (rows.isNotEmpty()) View.VISIBLE else View.GONE
                } catch (e: Exception) { notifDot.visibility = View.GONE }
            }
        } else if (notifDot != null) {
            notifDot.visibility = View.GONE
        }
    }

    private suspend fun deleteCategoryIfEmpty(storeId: String, categoryName: String) {
        if(categoryName.isEmpty()) return
        try {
            val catRows = supabase.postgrest["categories"].select {
                filter {
                    eq("store_id", storeId)
                    eq("name", categoryName)
                }
                limit(1)
            }.decodeList<CategoryRow>()
            val cat = catRows.firstOrNull() ?: return

            @Serializable data class PID(val id: String)
            val pRows = supabase.postgrest["products"].select {
                filter {
                    eq("store_id", storeId)
                    eq("category_id", cat.id)
                }
                limit(1)
            }.decodeList<PID>()

            if(pRows.isEmpty()) {
                supabase.postgrest["categories"].delete {
                    filter {
                        eq("store_id", storeId)
                        eq("id", cat.id)
                    }
                }
            }
        } catch(_:Exception){}
    }

    private fun updateDrawerHeader(navView: NavigationView) {
        val h = navView.getHeaderView(0)
        val uT = h.findViewById<TextView>(R.id.drawerUserName)
        val codeT = h.findViewById<TextView>(R.id.drawerUserCode)
        val img = h.findViewById<ImageView>(R.id.drawerUserIcon)
        val u = SupabaseProvider.client.auth.currentUserOrNull()

        // Default state
        uT.text = "User"
        codeT?.visibility = View.GONE
        img.setImageResource(R.drawable.avatar_default)
        img.setColorFilter(ContextCompat.getColor(this, R.color.white))

        lifecycleScope.launch {
            // Fetch full profile (name + user_code)
            val profile = SupabaseAuthService.getUserProfile()
            if (profile != null) {
                if (!profile.name.isNullOrBlank()) {
                    uT.text = profile.name
                }
                if (!profile.user_code.isNullOrBlank()) {
                    val formattedId = profile.user_code.uppercase()
                    codeT?.text = "ID: $formattedId"
                    codeT?.visibility = View.VISIBLE
                }
                if (!profile.avatar_url.isNullOrBlank()) {
                    img.clearColorFilter()
                    img.load(profile.avatar_url) {
                        crossfade(true)
                        transformations(CircleCropTransformation())
                        error(R.drawable.avatar_default)
                    }
                }
            } else {
                // Fallback name from metadata if DB fails
                val simpleName = SupabaseAuthService.getDisplayName()
                if (simpleName != null) uT.text = simpleName
            }
        }
    }

    override fun onResume() {
        super.onResume()
        SessionManager.markStoreHome(this, currentStoreId, currentStoreName)
        val profileIconContainer = findViewById<View>(R.id.profileIconContainer)
        AvatarStatusHelper.applyCachedStatusBorder(profileIconContainer, this)
        checkStoreWidePosModeSync()
        reloadProductsFn?.invoke()
        loadNotifBadge()
        checkSubscriptionNotice()
        lifecycleScope.launch {
            try {
                SupabaseAuthService.updateUserHeartbeat()
            } catch (_: Exception) {}
        }
        ReusableDialogHelper.checkAndShowBroadcast(this, lifecycleScope)
    }

    private fun checkStoreWidePosModeSync() {
        val sId = currentStoreId ?: return
        lifecycleScope.launch {
            val state = PosRepository.fetchStoreModeState(sId) ?: return@launch
            if (isFinishing || isDestroyed) return@launch
            val (isUpgraded, activeMode) = state
            if (isUpgraded && activeMode.equals("pos", ignoreCase = true)) {
                Toast.makeText(
                    this@HomeActivity,
                    "Store switched to POS Mode.",
                    Toast.LENGTH_SHORT
                ).show()
                PosUpgradeStoreDialogHelper.launchPosHome(
                    activity = this@HomeActivity,
                    storeId = sId,
                    storeName = currentStoreName ?: "Store",
                    branchName = currentBranchName,
                    userRole = userRole ?: "employee"
                )
                finish()
            }
        }
    }

    override fun onBackPressed() {
        val isSearching = currentQuery.isNotEmpty()
        val isFilteringCategory = selectedCategory != null && selectedCategory != "PRICELIST"

        if (isSearching || isFilteringCategory) {
            if (isSearching) {
                searchEditText.text.clear()
                currentQuery = ""
            }
            if (isFilteringCategory) {
                val categorySpinner = findViewById<Spinner>(R.id.categorySpinner)
                categorySpinner?.setSelection(0)
                selectedCategory = "PRICELIST"
            } else {
                reloadProductsFn?.invoke()
            }
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastBackPress < 2000) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        } else {
            lastBackPress = now
            Toast.makeText(this, "Press again to exit", Toast.LENGTH_SHORT).show()
        }
    }

    // --- Export Logic ---
    private fun exportPricelistToExcel() {
        if (currentStoreId.isNullOrBlank()) return
        LoadingOverlayHelper.show(loadingOverlay)
        lifecycleScope.launch {
            var overlayVisible = true
            try {
                val rows = supabase.postgrest.rpc(
                    "get_store_products",
                    buildJsonObject {
                        put("p_store_id", currentStoreId!!)
                        put("p_category_filter", "PRICELIST")
                        put("p_search_query", null as String?)
                    }
                ).decodeList<StoreProductExportRow>()

                if (rows.isEmpty()) {
                    Toast.makeText(this@HomeActivity, "No products to export.", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val sorted = rows.sortedWith(compareBy(
                    { (it.category ?: "").lowercase() },
                    { (it.name ?: "").lowercase() }
                ))

                LoadingOverlayHelper.hide(loadingOverlay)
                overlayVisible = false
                showExportConfirmationDialog(sorted)
            } catch (e: Exception) {
                Toast.makeText(this@HomeActivity, "Failed to export.", Toast.LENGTH_LONG).show()
            } finally {
                if (overlayVisible) {
                    LoadingOverlayHelper.hide(loadingOverlay)
                }
            }
        }
    }

    private fun showExportConfirmationDialog(rows: List<StoreProductExportRow>) {
        val catCount = rows.map { it.category?.trim()?.takeIf { c -> c.isNotBlank() } ?: "General" }.distinct().size
        val itemCount = rows.size

        val dialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_convert_pricelist, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val tvSummary      = view.findViewById<TextView>(R.id.tvConvertSummary)
        val cardExcel      = view.findViewById<View>(R.id.cardExcelOption)
        val cardNotes      = view.findViewById<View>(R.id.cardNotesOption)
        val cardPdf        = view.findViewById<View>(R.id.cardPdfOption)
        val imgExcelRadio  = view.findViewById<ImageView>(R.id.imgExcelRadio)
        val imgNotesRadio  = view.findViewById<ImageView>(R.id.imgNotesRadio)
        val imgPdfRadio    = view.findViewById<ImageView>(R.id.imgPdfRadio)
        val panelExcel     = view.findViewById<View>(R.id.panelExcelStats)
        val panelNotes     = view.findViewById<View>(R.id.panelNotesPreview)
        val panelPdf       = view.findViewById<View>(R.id.panelPdfStats)
        val tvStatRows     = view.findViewById<TextView>(R.id.tvStatRows)
        val tvStatScope    = view.findViewById<TextView>(R.id.tvStatScope)
        val textPreview    = view.findViewById<TextView>(R.id.textNotesPreview)
        val tvNoteStats    = view.findViewById<TextView>(R.id.tvNoteStats)
        val tvPdfSize      = view.findViewById<TextView>(R.id.tvPdfSelectedSize)
        val cardPdfLong    = view.findViewById<View>(R.id.cardPdfLong)
        val cardPdfShort   = view.findViewById<View>(R.id.cardPdfShort)
        val imgPdfLong     = view.findViewById<ImageView>(R.id.imgPdfLongRadio)
        val imgPdfShort    = view.findViewById<ImageView>(R.id.imgPdfShortRadio)
        val btnCopyPreview = view.findViewById<ImageView>(R.id.btnCopyNotePreview)
        val btnBack        = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnBack)
        val btnConvert     = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnConvert)

        val badgeExcelLock = view.findViewById<View>(R.id.badgeExcelLock)
        val badgeNotesLock = view.findViewById<View>(R.id.badgeNotesLock)
        val badgePdfLock   = view.findViewById<View>(R.id.badgePdfLock)

        tvSummary.text = "$catCount ${if (catCount == 1) "category" else "categories"} and $itemCount ${if (itemCount == 1) "item" else "items"} to convert"

        var selectedMode = 0
        var generatedNoteText = ""
        var selectedPdfSize: PdfPageSize? = null
        var canExcel = true
        var canPdf = true
        var canNotes = true

        val sId = currentStoreId
        if (sId != null) {
            lifecycleScope.launch {
                val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(sId)
                canExcel = tierInfo.canExportExcel
                canPdf = tierInfo.canExportPdf
                canNotes = tierInfo.canExportNotes

                badgeExcelLock.visibility = if (!canExcel) View.VISIBLE else View.GONE
                badgePdfLock.visibility   = if (!canPdf) View.VISIBLE else View.GONE
                badgeNotesLock.visibility = if (!canNotes) View.VISIBLE else View.GONE
            }
        }

        fun applyPdfSizeSelection(size: PdfPageSize) {
            selectedPdfSize = size
            tvPdfSize.text = size.labelName
            val isLong = size == PdfPageSize.LONG_BOND
            imgPdfLong.setImageResource(if (isLong) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked)
            imgPdfShort.setImageResource(if (!isLong) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked)
            cardPdfLong.setBackgroundResource(if (isLong) R.drawable.bg_card_selected_orange else R.drawable.bg_card_unselected_teal)
            cardPdfShort.setBackgroundResource(if (!isLong) R.drawable.bg_card_selected_orange else R.drawable.bg_card_unselected_teal)
            btnConvert.isEnabled = true
            btnConvert.alpha = 1.0f
        }

        fun applySelection(mode: Int) {
            selectedMode = mode
            imgExcelRadio.setImageResource(if (mode == 1) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked)
            imgNotesRadio.setImageResource(if (mode == 2) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked)
            imgPdfRadio.setImageResource(if (mode == 3) R.drawable.ic_radio_checked_orange else R.drawable.ic_radio_unchecked)
            cardExcel.setBackgroundResource(if (mode == 1) R.drawable.bg_card_selected_orange else R.drawable.bg_card_unselected_teal)
            cardNotes.setBackgroundResource(if (mode == 2) R.drawable.bg_card_selected_orange else R.drawable.bg_card_unselected_teal)
            cardPdf.setBackgroundResource(if (mode == 3) R.drawable.bg_card_selected_orange else R.drawable.bg_card_unselected_teal)
            panelExcel.visibility = if (mode == 1) View.VISIBLE else View.GONE
            panelNotes.visibility = if (mode == 2) View.VISIBLE else View.GONE
            panelPdf.visibility   = if (mode == 3) View.VISIBLE else View.GONE

            if (mode == 1) {
                tvStatRows.text  = itemCount.toString()
                tvStatScope.text = "$catCount ${if (catCount == 1) "Category" else "Categories"}, $itemCount Items"
                btnConvert.text  = "CONVERT"
                btnConvert.isEnabled = true
                btnConvert.alpha = 1.0f
            } else if (mode == 2) {
                generatedNoteText = buildNoteText(rows, currentStoreName, currentBranchName)
                textPreview.text  = generatedNoteText
                tvNoteStats.text  = "$itemCount ${if (itemCount == 1) "item" else "items"} • ${generatedNoteText.length} characters"
                btnConvert.text   = "SHARE NOTE"
                btnConvert.isEnabled = true
                btnConvert.alpha = 1.0f
            } else if (mode == 3) {
                btnConvert.text = "GENERATE PDF"
                btnConvert.isEnabled = selectedPdfSize != null
                btnConvert.alpha = if (selectedPdfSize != null) 1.0f else 0.5f
            }
        }

        cardExcel.setOnClickListener {
            if (!canExcel) {
                SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert to Excel", "pro")
            } else {
                applySelection(1)
            }
        }
        cardNotes.setOnClickListener {
            if (!canNotes) {
                SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert as Notes", "pro")
            } else {
                applySelection(2)
            }
        }
        cardPdf.setOnClickListener {
            if (!canPdf) {
                SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert to PDF", "pro")
            } else {
                applySelection(3)
            }
        }

        cardPdfLong.setOnClickListener  { applyPdfSizeSelection(PdfPageSize.LONG_BOND) }
        cardPdfShort.setOnClickListener { applyPdfSizeSelection(PdfPageSize.SHORT_BOND) }

        btnCopyPreview.setOnClickListener {
            if (generatedNoteText.isNotBlank()) {
                copyNoteToClipboard(generatedNoteText)
            }
        }

        btnBack.setOnClickListener { dialog.dismiss() }

        btnConvert.setOnClickListener {
            val storeId = currentStoreId ?: return@setOnClickListener
            when (selectedMode) {
                1 -> {
                    if (!canExcel) {
                        SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert to Excel", "pro")
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    LoadingOverlayHelper.show(loadingOverlay)
                    lifecycleScope.launch {
                        try {
                            performPricelistExport(rows)
                        } finally {
                            LoadingOverlayHelper.hide(loadingOverlay)
                        }
                    }
                }
                2 -> {
                    if (!canNotes) {
                        SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert as Notes", "pro")
                        return@setOnClickListener
                    }
                    if (generatedNoteText.isBlank()) {
                        Toast.makeText(this, "No products available for notes.", Toast.LENGTH_SHORT).show()
                    } else {
                        shareNoteText(generatedNoteText)
                    }
                }
                3 -> {
                    if (!canPdf) {
                        SubscriptionManager.showFeatureGatedDialog(this@HomeActivity, "Convert to PDF", "pro")
                        return@setOnClickListener
                    }
                    val size = selectedPdfSize
                    if (size == null) {
                        Toast.makeText(this, "Please choose a paper size.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    val pdfItems = rows.map { r ->
                        PdfPriceItem(
                            category    = r.category?.trim() ?: "General",
                            name        = r.name?.trim() ?: "",
                            price       = r.price ?: 0.0,
                            unit        = r.units?.trim() ?: "",
                            description = r.description?.trim() ?: ""
                        )
                    }
                    PdfPreviewDialogHelper.show(
                        activity    = this@HomeActivity,
                        items       = pdfItems,
                        storeName   = currentStoreName ?: "",
                        branchName  = currentBranchName ?: "",
                        pageSize    = size,
                        onBack      = { showExportConfirmationDialog(rows) }
                    )
                }
                else -> Toast.makeText(this, "Please select a format.", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.show()
    }


    private fun performPricelistExport(rows: List<StoreProductExportRow>) {
        if (rows.isEmpty()) {
            Toast.makeText(this, "No products to export.", Toast.LENGTH_SHORT).show()
            return
        }

        val filename = formatExportFilename()
        val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        val output: java.io.OutputStream? = try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                }
                val uri: Uri? = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) contentResolver.openOutputStream(uri) else null
            } else {
                val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                val file = File(dir, filename)
                FileOutputStream(file)
            }
        } catch (_: Exception) { null }

        if (output == null) {
            Toast.makeText(this, "Failed to create file.", Toast.LENGTH_LONG).show()
            return
        }

        try {
            val wb = org.dhatim.fastexcel.Workbook(output, "Presyohan", "1.0")
            val ws = wb.newWorksheet("Pricelist")

            ws.value(0, 0, "Presyohan")
            ws.style(0, 0).bold().set()

            ws.value(1, 0, "Store: ${currentStoreName ?: ""} — Branch: ${currentBranchName ?: ""}")
            val exporter = try { SupabaseAuthService.getDisplayNameImmediate() } catch (_: Exception) { "User" }
            val exportedAt = java.util.Date().toLocaleString()
            ws.value(2, 0, "Exported by: ${exporter}    |    Exported at: ${exportedAt}")

            val headers = listOf("Category", "Name", "Description", "Unit", "Price")
            headers.forEachIndexed { idx, h ->
                ws.value(4, idx, h)
                ws.style(4, idx).bold().set()
            }

            var rowIndex = 5
            rows.forEach { r ->
                ws.value(rowIndex, 0, r.category ?: "")
                ws.value(rowIndex, 1, r.name ?: "")
                ws.value(rowIndex, 2, r.description ?: "")
                ws.value(rowIndex, 3, r.units ?: "")
                val priceNum = r.price ?: 0.0
                ws.value(rowIndex, 4, priceNum)
                ws.style(rowIndex, 4).format("\"₱\"#,##0.00").set()
                rowIndex++
            }

            try {
                ws.width(0, 20.0)
                ws.width(1, 28.0)
                ws.width(2, 40.0)
                ws.width(3, 12.0)
                ws.width(4, 14.0)
            } catch (_: Throwable) { /* optional */ }

            wb.finish()
            output.flush()
            Toast.makeText(this, "Excel exported to Downloads.", Toast.LENGTH_SHORT).show()
            notifyExportSuccessOrRequest(filename)
        } catch (e: Exception) {
            Toast.makeText(this, UiErrorFormatter.toUserMessage(e, "Could not export file."), Toast.LENGTH_SHORT).show()
        } finally {
            try { output.close() } catch (_: Exception) {}
        }
    }

    private fun buildNoteText(rows: List<StoreProductExportRow>, storeName: String?, branchName: String?): String {
        if (rows.isEmpty()) return ""
        val priceFormat = NumberFormat.getNumberInstance(Locale("en", "PH")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        val grouped = rows.groupBy {
            val cat = it.category?.trim()
            if (cat.isNullOrBlank()) "General" else cat
        }
        val sortedCategories = grouped.keys.sortedWith(
            compareBy<String> { it.lowercase(Locale.getDefault()) }.thenBy { it }
        )
        val dateFormatter = SimpleDateFormat("MM/dd/yyyy", Locale.US)
        val lines = mutableListOf<String>()
        lines.add("PRICELIST:")
        val cleanStore = storeName?.trim().orEmpty()
        val cleanBranch = branchName?.trim().orEmpty()
        val storeLine = when {
            cleanStore.isNotEmpty() && cleanBranch.isNotEmpty() -> "$cleanStore — $cleanBranch"
            cleanStore.isNotEmpty() -> cleanStore
            cleanBranch.isNotEmpty() -> cleanBranch
            else -> ""
        }
        if (storeLine.isNotBlank()) {
            lines.add(storeLine)
        }
        lines.add(dateFormatter.format(Date()))
        lines.add("")

        sortedCategories.forEachIndexed { index, category ->
            lines.add("[$category]")
            val itemsInCategory = grouped[category].orEmpty().sortedWith(
                compareBy<StoreProductExportRow> { (it.name ?: "").lowercase(Locale.getDefault()) }
            )
            itemsInCategory.forEach { item ->
                val name = item.name?.takeIf { it.isNotBlank() } ?: "Unnamed Item"
                val desc = item.description?.trim().orEmpty()
                val descPart = if (desc.isNotEmpty()) " ($desc)" else ""
                val priceValue = item.price ?: 0.0
                val unit = item.units?.trim().orEmpty()
                val unitPart = if (unit.isNotEmpty()) " | $unit" else ""
                lines.add("• $name$descPart — ₱${priceFormat.format(priceValue)}$unitPart")
            }
            if (index != sortedCategories.lastIndex) {
                lines.add("")
            }
        }
        lines.add("")
        lines.add("Shared via Presyohan")
        return lines.joinToString("\n").trim()
    }

    private fun copyNoteToClipboard(noteText: String) {
        try {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Presyohan Note", noteText)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "Note copied to clipboard.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to copy note.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareNoteText(noteText: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Presyohan Pricelist")
                putExtra(Intent.EXTRA_TEXT, noteText)
            }
            startActivity(Intent.createChooser(intent, "Share note"))
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to share note.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatExportFilename(): String {
        val sName = (currentStoreName ?: "store").trim()
        val bName = (currentBranchName ?: "main").trim()
        val slug = "${sName}_${bName}".lowercase()
            .replace("\n", " ")
            .replace("\\s+".toRegex(), "-")
            .replace("[^a-z0-9\\-]".toRegex(), "")
        val d = java.util.Calendar.getInstance()
        val y = d.get(java.util.Calendar.YEAR)
        val m = String.format("%02d", d.get(java.util.Calendar.MONTH) + 1)
        val day = String.format("%02d", d.get(java.util.Calendar.DAY_OF_MONTH))
        val hh = String.format("%02d", d.get(java.util.Calendar.HOUR_OF_DAY))
        val mm = String.format("%02d", d.get(java.util.Calendar.MINUTE))
        val ss = String.format("%02d", d.get(java.util.Calendar.SECOND))
        return "presyohan_${slug}_pricelist_${y}${m}${day}_${hh}${mm}${ss}.xlsx"
    }

    private fun ensureExportNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = "presyohan.exports"
            val name = "File Exports"
            val descriptionText = "Notifications when files are saved to Downloads"
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(channelId, name, importance)
            channel.description = descriptionText
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun notifyExportSuccessOrRequest(filename: String) {
        val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
        if (userId != null) {
            lifecycleScope.launch {
                try {
                    // Use RPC to bypass RLS (direct insert is blocked by RLS policies)
                    SupabaseProvider.client.postgrest.rpc(
                        "create_export_notification",
                        buildJsonObject {
                            put("p_user_id", userId)
                            put("p_store_id", currentStoreId ?: "")
                            put("p_filename", filename)
                        }
                    )
                } catch (_: Exception) {}
            }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                postExportNotification(filename)
            } else {
                lastExportFilenamePending = filename
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            postExportNotification(filename)
        }
    }

    private fun postExportNotification(filename: String) {
        try {
            ensureExportNotificationChannel()
            val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) "presyohan.exports" else ""
            val intent = android.content.Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE else PendingIntent.FLAG_UPDATE_CURRENT
            val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)

            val builder = NotificationCompat.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("File downloaded")
                .setContentText("Saved to Downloads: $filename")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            NotificationManagerCompat.from(this)
                .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), builder.build())
        } catch (se: SecurityException) {
            Toast.makeText(this, "Enable notifications for Presyohan to see download alerts.", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            // ignore
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                android.app.Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.stay,
                R.anim.slide_out_down
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.stay, R.anim.slide_out_down)
        }
    }

    private fun triggerAddProductDialog() {
        if (hasAutoOpenedAddDialog) return
        val sId = currentStoreId ?: return
        hasAutoOpenedAddDialog = true
        AddEditItemDialogHelper.showAddOrEditItemDialog(
            activity = this,
            storeId = sId,
            storeName = currentStoreName ?: "Store",
            onComplete = {
                reloadProductsFn?.invoke()
            }
        )
    }
}
