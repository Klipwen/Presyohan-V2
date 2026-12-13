package com.presyohan.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil.load
import coil.transform.CircleCropTransformation
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import android.animation.ValueAnimator
import android.graphics.Shader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import android.app.Dialog
import io.github.jan.supabase.postgrest.query.Columns
import android.view.Window
import com.google.zxing.integration.android.IntentIntegrator
import java.util.Locale
import com.presyohan.app.helper.ISwipeAdapter
import com.presyohan.app.helper.ISwipeViewHolder
import com.presyohan.app.helper.SwipeRevealTouchHelper
import android.util.Log
import java.text.SimpleDateFormat
import android.net.Uri
import java.net.URLEncoder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

class CustomerHomeActivity : AppCompatActivity() {

    private lateinit var profileIconContainer: View
    private lateinit var profileIcon: ImageView
    private lateinit var searchEditText: EditText
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var layoutPricesTabContainer: View
    private lateinit var rvCustomerPrices: RecyclerView
    private lateinit var rvCustomerStores: RecyclerView
    private lateinit var layoutEmptyState: View
    private lateinit var emptyStateMessage: TextView
    private lateinit var ivEmptyStateIcon: ImageView
    private lateinit var shimmerPricesContainer: com.facebook.shimmer.ShimmerFrameLayout
    private lateinit var shimmerStoresContainer: com.facebook.shimmer.ShimmerFrameLayout

    // Internet Price Search Properties
    private var isInternetPriceSearchMode = false
    private var isSwitchingModes = false
    private var wasSearchQueryEmpty = true
    private lateinit var btnInternetSearchMode: View
    private lateinit var btnInternetSearchAction: TextView
    private lateinit var headerDivider: View
    private lateinit var headerProgressBar: android.widget.ProgressBar
    private lateinit var layoutInternetSearchProgress: View
    private lateinit var internetSkeletonLoader: SkeletonLoaderView
    private lateinit var imgInternetSearchMascot: ImageView
    private lateinit var tvInternetSearchProgressSubtitle: TextView
    private var internetMascotAnimator: ValueAnimator? = null
    private var internetTextShimmerAnimator: ValueAnimator? = null
    private var internetTextCycleJob: kotlinx.coroutines.Job? = null
    private var internetSearchJob: kotlinx.coroutines.Job? = null
    private lateinit var ivSearchInternetIcon: View
    private lateinit var btnBackToLocalStoresTop: View
    private lateinit var bottomNavigationContainer: View
    private lateinit var layoutInternetBottomCard: View
    private lateinit var tvInternetBottomCardText: TextView
    private lateinit var tvInternetBottomCardAction: TextView
    private lateinit var fabCameraSearch: ImageView
    private var tempCameraFile: File? = null
    private var tempCameraUri: Uri? = null
    private var internetSearchFailureCount = 0

    // Internet Search Cache — persists across app background/foreground transitions.
    // Only cleared when the user explicitly exits online search mode.
    private var cachedInternetSearchQuery: String? = null
    private var cachedInternetSearchResults: List<InternetSearchProduct>? = null

    private val internetSearchCacheJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    // Load More state properties
    private var visibleProductsLimit = 10
    private var isLoadMoreLoading = false

    // Bottom Navigation Views
    private lateinit var btnTabPrices: View
    private lateinit var btnTabStores: View
    private lateinit var btnNavAdd: View
    private lateinit var pricesIconContainer: View
    private lateinit var pricesIcon: ImageView
    private lateinit var pricesText: TextView
    private lateinit var storesIconContainer: View
    private lateinit var storesIcon: ImageView
    private lateinit var storesText: TextView

    // Bottom Sheet Views
    private lateinit var dimmedBackground: View
    private lateinit var addStoreBottomSheet: android.widget.LinearLayout
    private lateinit var btnBottomSheetAddSuki: View
    private lateinit var btnBottomSheetPresyohan: View



    private var activeAddSukiDialog: Dialog? = null


    // Data lists
    private var allStores: List<StoreDetailRow> = emptyList()
    private var allCategories: List<CategoryDetailRow> = emptyList()
    private var allProducts: List<ProductDetailRow> = emptyList()
    private var baseProducts: List<DisplayProduct> = emptyList()
    private var storeProductCounts: Map<String, Int> = emptyMap()
    private var searchJob: kotlinx.coroutines.Job? = null

    // Screen States
    private var activePillFilterId: Int = R.id.chipFilterAll
    private var isPricesTabActive = false
    private var currentSearchQuery = ""
    private var lastBackPress: Long = 0
    private var hasAutoOpenedBottomSheet = false

    // Adapters
    private lateinit var searchAdapter: CustomerSearchAdapter
    private lateinit var storeAdapter: CustomerStoreAdapter

    // Serialization Models
    @Serializable
    data class SukiRelationshipRow(val store_id: String, val status: String = "active")

    @Serializable
    data class StoreMemberCheckRow(val user_id: String)

    @Serializable
    data class StoreMemberRoleRow(val user_id: String, val role: String)

    @Serializable
    data class StoreProductCountRow(
        val store_id: String,
        val total_count: Int,
        val public_count: Int
    )

    @Serializable
    data class StoreDetailRow(
        val id: String,
        val name: String,
        val branch: String? = null,
        val type: String? = null,
        val is_public: Boolean = false,
        val is_standard_store: Boolean = false,
        val display_id: String? = null,
        val owner_id: String? = null,
        val subscription_tier: String? = "free"
    )

    @Serializable
    data class CategoryDetailRow(
        val id: String,
        val store_id: String,
        val name: String
    )

    @Serializable
    data class ProductDetailRow(
        val id: String,
        val store_id: String,
        val name: String,
        val description: String? = null,
        val price: Double = 0.0,
        val unit: String? = null,
        val is_public: Boolean = false,
        val category_id: String? = null
    )

    // UI Presentation Models
    data class DisplayProduct(
        val id: String,
        val name: String,
        val description: String?,
        val price: Double,
        val unit: String?,
        val storeId: String,
        val storeName: String,
        val storeLocation: String,
        val categoryName: String,
        val isPresyohan: Boolean = false
    )

    data class DisplayCategory(
        val categoryId: String,
        val categoryName: String,
        val storeId: String,
        val storeName: String,
        val storeLocation: String,
        val itemCount: Int
    )

    data class DisplayStore(
        val id: String,
        val name: String,
        val subtitle: String,
        val location: String,
        val typeTag: String,
        val isPresyohan: Boolean,
        val itemCount: Int,
        val displayId: String? = null
    )

    private class StoreSearchIndex(
        val storeDetails: List<String>,
        val contentStrings: List<String>,
        val productPrices: List<Double>
    )

    // Visual Search Activity Result Launchers
    private val gallerySearchLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            processImageForSearch(uri)
        }
    }

    private val cameraSearchLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val file = tempCameraFile
        if (success && file != null && file.exists()) {
            val uri = tempCameraUri ?: Uri.fromFile(file)
            processImageForSearch(uri)
        } else {
            cleanupTempCameraFile()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            launchCameraForSearch()
        } else {
            Toast.makeText(this, "Camera permission is needed to take a product photo.", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("unused")
    private val playInAppUpdateHelper = PlayInAppUpdateHelper(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_customer_home)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                android.app.Activity.OVERRIDE_TRANSITION_OPEN,
                R.anim.slide_in_up,
                R.anim.stay
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.slide_in_up, R.anim.stay)
        }

        // Set transparent status bar and make layout extend under it
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.TRANSPARENT
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }

        // Initialize Views
        searchEditText = findViewById(R.id.searchEditText)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        layoutPricesTabContainer = findViewById(R.id.layoutPricesTabContainer)
        rvCustomerPrices = findViewById(R.id.rvCustomerPrices)
        rvCustomerStores = findViewById(R.id.rvCustomerStores)
        layoutEmptyState = findViewById(R.id.layoutEmptyState)
        emptyStateMessage = findViewById(R.id.emptyStateMessage)
        ivEmptyStateIcon = findViewById(R.id.ivEmptyStateIcon)
        profileIconContainer = findViewById(R.id.profileIconContainer)
        profileIcon = findViewById(R.id.profileIcon)

        btnInternetSearchMode = findViewById(R.id.btnInternetSearchMode)
        btnInternetSearchAction = findViewById(R.id.btnInsideSearchAction)
        headerDivider = findViewById(R.id.headerDivider)
        headerProgressBar = findViewById(R.id.headerProgressBar)
        layoutInternetSearchProgress = findViewById(R.id.layoutInternetSearchProgress)
        internetSkeletonLoader = findViewById(R.id.internetSkeletonLoader)
        imgInternetSearchMascot = findViewById(R.id.imgInternetSearchMascot)
        tvInternetSearchProgressSubtitle = findViewById(R.id.tvInternetSearchProgressSubtitle)
        ivSearchInternetIcon = findViewById(R.id.ivSearchInternetIcon)
        btnBackToLocalStoresTop = findViewById(R.id.btnBackToLocalStoresTop)
        bottomNavigationContainer = findViewById(R.id.bottomNavigationContainer)
        layoutInternetBottomCard = findViewById(R.id.layoutInternetBottomCard)
        tvInternetBottomCardText = findViewById(R.id.tvInternetBottomCardText)
        tvInternetBottomCardAction = findViewById(R.id.tvInternetBottomCardAction)
        fabCameraSearch = findViewById(R.id.fabCameraSearch)

        fabCameraSearch.setOnClickListener {
            showVisualSearchChoiceDialog()
        }

        // Apply dynamic top padding to header layouts matching status bar height
        val headerPresyohan = findViewById<View>(R.id.headerPresyohan)
        val insetListener = androidx.core.view.OnApplyWindowInsetsListener { view, insets ->
            val statusBarHeight = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
            view.setPadding(
                view.paddingLeft,
                statusBarHeight + (4 * resources.displayMetrics.density).toInt(),
                view.paddingRight,
                view.paddingBottom
            )
            insets
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(headerPresyohan, insetListener)

        // Bottom Nav
        btnTabPrices = findViewById(R.id.btnTabPrices)
        btnTabStores = findViewById(R.id.btnTabStores)
        btnNavAdd = findViewById(R.id.btnNavAdd)
        pricesIconContainer = findViewById(R.id.pricesIconContainer)
        pricesIcon = findViewById(R.id.pricesIcon)
        pricesText = findViewById(R.id.pricesText)
        storesIconContainer = findViewById(R.id.storesIconContainer)
        storesIcon = findViewById(R.id.storesIcon)
        storesText = findViewById(R.id.storesText)

        // Bottom Sheet
        dimmedBackground = findViewById(R.id.dimmedBackground)
        addStoreBottomSheet = findViewById(R.id.addStoreBottomSheet)
        btnBottomSheetAddSuki = findViewById(R.id.btnBottomSheetAddSuki)
        btnBottomSheetPresyohan = findViewById(R.id.btnBottomSheetPresyohan)

        // Shimmer Layouts
        shimmerPricesContainer = findViewById(R.id.shimmerPricesContainer)
        shimmerStoresContainer = findViewById(R.id.shimmerStoresContainer)



        // Setup Avatar click to Settings
        profileIconContainer.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java)
            intent.putExtra("from_side", "customer")
            startActivity(intent)
        }

        // Setup notification icon click to NotificationActivity
        findViewById<View>(R.id.notifIcon).setOnClickListener {
            val intent = Intent(this, NotificationActivity::class.java)
            startActivity(intent)
        }

        // Setup Segmented Pill Filter Chips
        findViewById<TextView>(R.id.chipFilterAll)?.setOnClickListener { updatePillFilterSelection(R.id.chipFilterAll) }
        findViewById<TextView>(R.id.chipFilterPresyohan)?.setOnClickListener { updatePillFilterSelection(R.id.chipFilterPresyohan) }
        findViewById<TextView>(R.id.chipFilterSuki)?.setOnClickListener { updatePillFilterSelection(R.id.chipFilterSuki) }

        // Setup RecyclerViews
        rvCustomerPrices.layoutManager = LinearLayoutManager(this)
        rvCustomerStores.layoutManager = LinearLayoutManager(this)

        searchAdapter = CustomerSearchAdapter(
            items = emptyList(),
            onCategoryClick = { displayCategory ->
                val intent = Intent(this, StoreViewActivity::class.java).apply {
                    putExtra("STORE_ID", displayCategory.storeId)
                    putExtra("STORE_NAME", displayCategory.storeName)
                    putExtra("STORE_BRANCH", displayCategory.storeLocation)
                    val store = allStores.find { it.id == displayCategory.storeId }
                    putExtra("STORE_TYPE", store?.type ?: "General Store")
                    putExtra("IS_PRESYOHAN", store?.is_standard_store ?: false)
                    putExtra("FILTER_CATEGORY", displayCategory.categoryName)
                }
                val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                    this,
                    R.anim.slide_in_up,
                    R.anim.stay
                )
                startActivity(intent, options.toBundle())
            },
            onProductCategoryClick = { product ->
                showProductDetailModal(product)
            },
            onProductClick = { product ->
                showProductDetailModal(product)
            },
            onStoreClick = { displayStore ->
                val intent = Intent(this, StoreViewActivity::class.java).apply {
                    putExtra("STORE_ID", displayStore.id)
                    putExtra("STORE_NAME", displayStore.name)
                    putExtra("STORE_BRANCH", displayStore.location)
                    putExtra("STORE_TYPE", displayStore.subtitle)
                    putExtra("IS_PRESYOHAN", displayStore.isPresyohan)
                }
                val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                    this,
                    R.anim.slide_in_up,
                    R.anim.stay
                )
                startActivity(intent, options.toBundle())
            },
            onMoreClick = { store ->
                searchEditText.setText("${store.name} Categories: ")
                searchEditText.setSelection(searchEditText.text.length)
                searchEditText.requestFocus()
            },
            onViewAllClick = {
                searchEditText.setText("Category: ")
                searchEditText.setSelection(searchEditText.text.length)
                searchEditText.requestFocus()
            },
            onInternetSearchClick = { query ->
                enterInternetSearchMode(query)
            },
            onLoadMoreClick = {
                triggerLoadMorePrices()
            },
            onBackToLocalClick = {
                ReusableDialogHelper.showCustomDialog(
                    context = this,
                    title = "Close Internet Search",
                    message = "Are you sure you want to close the Internet Price Search?",
                    positiveButtonText = "Close",
                    positiveAction = {
                        exitInternetSearchMode()
                    },
                    negativeButtonText = "No",
                    negativeAction = {}
                )
            },
            onSukiRequestClick = { storeId, storeName ->
                handleSendSukiRequest(storeId, storeName)
            },
            getStoreRelationship = { storeId ->
                getStoreRelationship(storeId)
            },
            onInternetProductClick = { product ->
                showExternalRedirectDialog(product)
            }
        )
        storeAdapter = CustomerStoreAdapter(
            emptyList(),
            onStoreClick = { displayStore ->
                val intent = Intent(this, StoreViewActivity::class.java).apply {
                    putExtra("STORE_ID", displayStore.id)
                    putExtra("STORE_NAME", displayStore.name)
                    putExtra("STORE_BRANCH", displayStore.location)
                    putExtra("STORE_TYPE", displayStore.subtitle)
                    putExtra("IS_PRESYOHAN", displayStore.isPresyohan)
                }
                val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                    this,
                    R.anim.slide_in_up,
                    R.anim.stay
                )
                startActivity(intent, options.toBundle())
            },
            onViewClick = { displayStore ->
                showStoreDetailsDialog(displayStore)
            },
            onDeleteClick = { displayStore ->
                confirmRemoveStore(displayStore)
            }
        )

        rvCustomerPrices.adapter = searchAdapter
        rvCustomerStores.adapter = storeAdapter

        val swipeHelper = SwipeRevealTouchHelper(storeAdapter)
        androidx.recyclerview.widget.ItemTouchHelper(swipeHelper).attachToRecyclerView(rvCustomerStores)

        // Setup Tab Navigation clicks
        btnTabPrices.setOnClickListener { selectTab(true) }
        btnTabStores.setOnClickListener {
            if (isInternetPriceSearchMode) {
                ReusableDialogHelper.showCustomDialog(
                    context = this,
                    title = "Close Internet Search",
                    message = "Are you sure you want to close the Internet Price Search?",
                    positiveButtonText = "Close",
                    positiveAction = {
                        exitInternetSearchMode()
                        selectTab(false)
                    },
                    negativeButtonText = "No",
                    negativeAction = {}
                )
            } else {
                selectTab(false)
            }
        }

        // Internet Price Search click actions
        btnInternetSearchMode.setOnClickListener {
            enterInternetSearchMode()
        }
        btnInternetSearchAction.setOnClickListener {
            performInternetSearch()
        }
        btnBackToLocalStoresTop.setOnClickListener {
            ReusableDialogHelper.showCustomDialog(
                context = this,
                title = "Close Internet Search",
                message = "Are you sure you want to close the Internet Price Search?",
                positiveButtonText = "Close",
                positiveAction = {
                    exitInternetSearchMode()
                },
                negativeButtonText = "No",
                negativeAction = {}
            )
        }

        // Add Button triggers Bottom Sheet
        btnNavAdd.setOnClickListener { showBottomSheet() }
        dimmedBackground.setOnClickListener { hideBottomSheet() }

        // Bottom Sheet actions
        btnBottomSheetAddSuki.setOnClickListener {
            hideBottomSheet()
            showAddSukiDialog()
        }
        btnBottomSheetPresyohan.setOnClickListener {
            hideBottomSheet()
            val intent = Intent(this, SelectPresyohanActivity::class.java)
            val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                this,
                R.anim.slide_in_up,
                R.anim.stay
            )
            startActivity(intent, options.toBundle())
        }



        val btnClearSearch = findViewById<ImageView>(R.id.btnClearSearch)
        btnClearSearch.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            if (isInternetPriceSearchMode && currentSearchQuery.isNotEmpty()) {
                ReusableDialogHelper.showCustomDialog(
                    context = this,
                    title = "Cancel Search",
                    message = "Are you sure you want to cancel the search?",
                    positiveButtonText = "Cancel",
                    positiveAction = {
                        searchEditText.setText("")
                        searchEditText.clearFocus()
                        imm.hideSoftInputFromWindow(searchEditText.windowToken, 0)
                        btnClearSearch.visibility = View.GONE
                        cancelInternetSearch()
                        updateFilterTabVisibility()
                    },
                    negativeButtonText = "No",
                    negativeAction = {}
                )
            } else {
                searchEditText.setText("")
                searchEditText.clearFocus()
                imm.hideSoftInputFromWindow(searchEditText.windowToken, 0)
                btnClearSearch.visibility = View.GONE
                updateQuickSearchCardsVisibility()
                updateFilterTabVisibility()
                if (!isInternetPriceSearchMode && isPricesTabActive) {
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                    rvCustomerPrices.visibility = View.VISIBLE
                    filterAndRenderData(delayMillis = 0L)
                }
            }
        }

        // Search text watcher with debounce
        searchEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearchQuery = s?.toString()?.trim() ?: ""
                val isQueryEmpty = currentSearchQuery.isEmpty()
                
                if (isSwitchingModes) {
                    btnClearSearch.visibility = if (isQueryEmpty && !searchEditText.hasFocus()) View.GONE else View.VISIBLE
                    wasSearchQueryEmpty = isQueryEmpty
                    return
                }

                if (!isInternetPriceSearchMode && wasSearchQueryEmpty != isQueryEmpty) {
                    val curvedHeaderContainer = findViewById<android.view.ViewGroup>(R.id.curvedHeaderContainer)
                    android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer)
                }

                wasSearchQueryEmpty = isQueryEmpty
                btnClearSearch.visibility = if (isQueryEmpty && !searchEditText.hasFocus()) View.GONE else View.VISIBLE
                updateInternetSearchButtonVisibility()
                updateQuickSearchCardsVisibility()
                updateFilterTabVisibility()
                
                if (isInternetPriceSearchMode) {
                    if (isQueryEmpty) {
                        searchAdapter.updateList(emptyList())
                        toggleEmptyState(true, "Internet Price Search")
                    }
                    return
                }
                
                if (currentSearchQuery.isEmpty()) {
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                    if (searchEditText.hasFocus()) {
                        rvCustomerPrices.visibility = View.GONE
                        rvCustomerStores.visibility = if (isPricesTabActive) View.GONE else View.VISIBLE
                    } else {
                        rvCustomerPrices.visibility = if (isPricesTabActive) View.VISIBLE else View.GONE
                        rvCustomerStores.visibility = if (isPricesTabActive) View.GONE else View.VISIBLE
                        filterAndRenderData(delayMillis = 0L)
                    }
                } else {
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.VISIBLE
                    rvCustomerPrices.visibility = View.GONE
                    rvCustomerStores.visibility = View.GONE
                    filterAndRenderData(delayMillis = 1400L)
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        // Expand/Collapse Search Bar Animation and Key Actions
        searchEditText.setOnClickListener {
            btnClearSearch.visibility = View.VISIBLE
            updateQuickSearchCardsVisibility()
            updateFilterTabVisibility()
            if (!isInternetPriceSearchMode && isPricesTabActive && currentSearchQuery.isEmpty()) {
                findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                rvCustomerPrices.visibility = View.GONE
                toggleEmptyState(false, "")
            }
        }

        searchEditText.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) {
                searchEditText.postDelayed({ 
                    btnClearSearch.visibility = View.VISIBLE
                    updateQuickSearchCardsVisibility()
                    updateFilterTabVisibility()
                    if (!isInternetPriceSearchMode && isPricesTabActive && currentSearchQuery.isEmpty()) {
                        findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                        rvCustomerPrices.visibility = View.GONE
                        toggleEmptyState(false, "")
                    }
                }, 50)
            }
            false
        }

        searchEditText.setOnFocusChangeListener { _, hasFocus ->
            if (!isInternetPriceSearchMode) {
                val curvedHeaderContainer = findViewById<android.view.ViewGroup>(R.id.curvedHeaderContainer)
                android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer)
            }
            btnClearSearch.visibility = if (hasFocus || currentSearchQuery.isNotEmpty()) View.VISIBLE else View.GONE
            updateInternetSearchButtonVisibility()
            updateQuickSearchCardsVisibility()
            updateFilterTabVisibility()

            if (!isInternetPriceSearchMode && isPricesTabActive) {
                if (hasFocus && currentSearchQuery.isEmpty()) {
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                    rvCustomerPrices.visibility = View.GONE
                    toggleEmptyState(false, "")
                } else if (!hasFocus && currentSearchQuery.isEmpty()) {
                    rvCustomerPrices.visibility = View.VISIBLE
                    filterAndRenderData(delayMillis = 0L)
                }
            }
        }

        searchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                if (isInternetPriceSearchMode) {
                    performInternetSearch()
                } else {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.hideSoftInputFromWindow(searchEditText.windowToken, 0)
                }
                true
            } else {
                false
            }
        }

        // Swipe Refresh
        swipeRefreshLayout.setColorSchemeResources(R.color.presyo_orange)
        swipeRefreshLayout.setOnRefreshListener {
            loadCustomerData(showShimmer = false)
            loadUserProfile()
            loadNotifBadge()
        }

        // Bind 2-column Quick Search Grid Cards
        setupQuickSearchCards()

        // Handle Onboarding intent extras
        val shouldOpenAddStoreSheet = intent.getBooleanExtra("extra_open_add_store_sheet", false)
        if (shouldOpenAddStoreSheet) {
            rvCustomerPrices.postDelayed({ showBottomSheet() }, 400)
        }

        // Initial setup
        selectTab(true)
        loadCustomerData(showShimmer = true)
    }

    private fun setupQuickSearchCards() {
        val cardMap = mapOf(
            R.id.cardSearchRice to "Rice",
            R.id.cardSearchSoftdrinks to "Softdrinks",
            R.id.cardSearchCannedGoods to "Canned Goods",
            R.id.cardSearchMineralWater to "Mineral Water",
            R.id.cardSearchNoodles to "Instant Noodles",
            R.id.cardSearchCoffee to "Coffee",
            R.id.cardSearchMilk to "Powdered Milk",
            R.id.cardSearchBiscuits to "Biscuits"
        )

        cardMap.forEach { (viewId, query) ->
            findViewById<View>(viewId)?.setOnClickListener {
                if (isInternetPriceSearchMode) {
                    exitInternetSearchMode()
                }
                selectTab(true)
                searchEditText.setText(query)
                searchEditText.setSelection(searchEditText.text.length)
                searchEditText.requestFocus()
            }
        }
    }

    private fun updateQuickSearchCardsVisibility() {
        val layoutQuickSearchCards = findViewById<View>(R.id.layoutQuickSearchCards) ?: return

        // 1. Must be on Prices Tab
        if (!isPricesTabActive) {
            layoutQuickSearchCards.visibility = View.GONE
            return
        }

        // 2. Must NOT be in Internet Search Mode
        if (isInternetPriceSearchMode) {
            layoutQuickSearchCards.visibility = View.GONE
            return
        }

        // 3. Search query must NOT be active (must be empty/blank)
        val isSearchActive = currentSearchQuery.isNotBlank()
        if (isSearchActive) {
            layoutQuickSearchCards.visibility = View.GONE
            return
        }

        // 4. Show suggested searches ONLY when search bar is actively focused
        if (searchEditText.hasFocus()) {
            layoutQuickSearchCards.visibility = View.VISIBLE
            return
        }

        // Keep quick search cards hidden during normal home feed browsing
        layoutQuickSearchCards.visibility = View.GONE
    }

    private fun updateFilterTabVisibility(animate: Boolean = true) {
        val tabContainerFilter = findViewById<View>(R.id.tabContainerFilter) ?: return
        val curvedHeaderContainer = findViewById<android.view.ViewGroup>(R.id.curvedHeaderContainer)
        val hasSukiStores = searchAdapter.linkedStoreIds.isNotEmpty() || allStores.any { !it.is_standard_store }
        val isSearching = searchEditText.hasFocus() || currentSearchQuery.isNotBlank()
        val isCategoryQuery = currentSearchQuery.contains("Categories", ignoreCase = true) || 
                              currentSearchQuery.contains("Category", ignoreCase = true)
        val shouldShow = isPricesTabActive && !isInternetPriceSearchMode && hasSukiStores && isSearching && !isCategoryQuery

        tabContainerFilter.animate().cancel()

        if (shouldShow) {
            if (tabContainerFilter.visibility != View.VISIBLE) {
                if (curvedHeaderContainer != null && animate) {
                    android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer)
                }
                tabContainerFilter.visibility = View.VISIBLE
                tabContainerFilter.alpha = 1f
                tabContainerFilter.translationY = 0f
                tabContainerFilter.post {
                    val defaultChip = findViewById<TextView>(activePillFilterId) ?: return@post
                    val indicator = findViewById<View>(R.id.tabIndicatorFilter) ?: return@post
                    val parentView = defaultChip.parent as? View ?: return@post
                    val params = indicator.layoutParams
                    params.width = defaultChip.width
                    params.height = defaultChip.height
                    indicator.layoutParams = params
                    indicator.x = defaultChip.x + parentView.left
                    indicator.y = defaultChip.y + parentView.top
                }
            }
        } else {
            if (tabContainerFilter.visibility != View.GONE) {
                if (curvedHeaderContainer != null && animate) {
                    android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer)
                }
                tabContainerFilter.visibility = View.GONE
            }
        }
    }

    private fun dpToPx(dp: Float): Float {
        return dp * resources.displayMetrics.density
    }

    private fun animatePillTabIndicator(selectedChipId: Int) {
        val indicator = findViewById<View>(R.id.tabIndicatorFilter) ?: return
        val targetChip = findViewById<TextView>(selectedChipId) ?: return
        val parentView = targetChip.parent as? View ?: return

        val startX = indicator.x
        val startWidth = indicator.width
        val startHeight = indicator.height

        val endX = targetChip.x + parentView.left
        val endWidth = targetChip.width
        val endHeight = targetChip.height

        val animatorX = ValueAnimator.ofFloat(startX, endX)
        animatorX.addUpdateListener { animation ->
            indicator.x = animation.animatedValue as Float
        }

        val animatorW = ValueAnimator.ofInt(startWidth, endWidth)
        animatorW.addUpdateListener { animation ->
            val p = indicator.layoutParams
            p.width = animation.animatedValue as Int
            indicator.layoutParams = p
        }

        val animatorH = ValueAnimator.ofInt(startHeight, endHeight)
        animatorH.addUpdateListener { animation ->
            val p = indicator.layoutParams
            p.height = animation.animatedValue as Int
            indicator.layoutParams = p
        }

        val animatorSet = android.animation.AnimatorSet()
        animatorSet.playTogether(animatorX, animatorW, animatorH)
        animatorSet.duration = 220
        animatorSet.interpolator = android.view.animation.DecelerateInterpolator()
        animatorSet.start()
    }

    private fun updatePillFilterSelection(selectedChipId: Int) {
        if (activePillFilterId == selectedChipId) return
        activePillFilterId = selectedChipId

        val chips = listOf(
            R.id.chipFilterAll,
            R.id.chipFilterPresyohan,
            R.id.chipFilterSuki
        )

        for (id in chips) {
            val chip = findViewById<TextView>(id) ?: continue
            if (id == selectedChipId) {
                chip.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))
                chip.setTypeface(null, android.graphics.Typeface.BOLD)
            } else {
                chip.setTextColor(ContextCompat.getColor(this, R.color.edittext_hint))
                chip.setTypeface(null, android.graphics.Typeface.NORMAL)
            }
        }

        animatePillTabIndicator(selectedChipId)
        filterAndRenderData(delayMillis = 0L)
    }

    private fun handleSendSukiRequest(storeId: String, storeName: String) {
        val store = allStores.find { it.id == storeId }
        val isPresyohan = store?.is_standard_store ?: false
        if (isPresyohan) {
            handleAddPresyohanStore(storeId, storeName)
        } else {
            showReusableDialog(
                title = "Request Suki Partnership?",
                message = "Would you like to send a Suki request to \"$storeName\" to unlock their store catalog and receive price updates?",
                positiveButtonText = "Send Request",
                positiveAction = {
                    executeSendSukiRequest(storeId)
                },
                negativeButtonText = "Cancel"
            )
        }
    }

    private fun handleAddPresyohanStore(storeId: String, storeName: String) {
        showReusableDialog(
            title = "Add Presyohan Store?",
            message = "Would you like to add \"$storeName\" to your store list to access its reference price guide?",
            positiveButtonText = "Add Store",
            positiveAction = {
                executeAddPresyohanStore(storeId)
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun executeAddPresyohanStore(storeId: String) {
        lifecycleScope.launch {
            try {
                val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id ?: return@launch
                SupabaseProvider.client.postgrest["suki_relationships"].insert(
                    buildJsonObject {
                        put("user_id", JsonPrimitive(userId))
                        put("store_id", JsonPrimitive(storeId))
                        put("status", JsonPrimitive("active"))
                    }
                )
                Toast.makeText(this@CustomerHomeActivity, "Presyohan store added successfully!", Toast.LENGTH_SHORT).show()
                loadCustomerData(showShimmer = false)
            } catch (e: Exception) {
                val friendlyMsg = getFriendlySukiErrorMessage(e)
                Toast.makeText(this@CustomerHomeActivity, friendlyMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun executeSendSukiRequest(storeId: String) {
        lifecycleScope.launch {
            try {
                SupabaseProvider.client.postgrest.rpc(
                    "send_suki_request",
                    buildJsonObject { put("p_store_id", JsonPrimitive(storeId)) }
                )
                Toast.makeText(this@CustomerHomeActivity, "Suki request sent successfully!", Toast.LENGTH_LONG).show()
                loadCustomerData(showShimmer = false)
            } catch (e: Exception) {
                val friendlyMsg = getFriendlySukiErrorMessage(e)
                Toast.makeText(this@CustomerHomeActivity, friendlyMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        SessionManager.markCustomerHome(this)

        val prefs = getSharedPreferences("presyo_prefs", MODE_PRIVATE)

        // ── Internet Search Cache Guard ──────────────────────────────────────
        // If the user is in internet search mode (e.g. they left the app to browse a product
        // in the external browser and just came back), we must NOT reload local store data or
        // re-execute the online search. This would wipe their results, show a spinner, and
        // consume another precious daily search quota. Instead we restore from cache (or just
        // leave the existing in-memory list untouched) and return early from the heavy reload.
        if (isInternetPriceSearchMode) {
            loadUserProfile()
            loadNotifBadge()
            // If in-memory results were wiped by process death, try to restore from disk
            if (cachedInternetSearchResults == null) {
                val diskCache = loadInternetSearchFromDisk()
                if (diskCache != null) {
                    val (restoredQuery, restoredResults) = diskCache
                    cachedInternetSearchQuery = restoredQuery
                    cachedInternetSearchResults = restoredResults
                    val searchItems: List<SearchItem> =
                        restoredResults.map { SearchItem.InternetProduct(it) } + SearchItem.BackToLocalCard
                    rvCustomerPrices.visibility = View.VISIBLE
                    searchAdapter.updateList(searchItems)
                }
            }
            fabCameraSearch.visibility = View.VISIBLE
            ReusableDialogHelper.checkAndShowBroadcast(this, lifecycleScope)
            return
        }
        // ────────────────────────────────────────────────────────────────────

        // Reload in case the user joined a new store
        loadCustomerData(showShimmer = true)
        loadUserProfile()
        loadNotifBadge()

        // Handle pending onboarding actions
        val pendingAction = prefs.getString("onboarding_action_pending", null)
        if (pendingAction != null) {
            prefs.edit().remove("onboarding_action_pending").apply()
            if (pendingAction == "add_suki") {
                showAddSukiDialog()
            }
        }

        // Handle standard standard presyohan redirection to stores tab
        val redirectToStores = prefs.getBoolean("redirect_to_stores_tab", false)
        if (redirectToStores) {
            prefs.edit().remove("redirect_to_stores_tab").apply()
            selectTab(false) // Switch to Stores tab!
        }

        // Apply internet search setting updates on resume
        val enableInternetSearch = prefs.getBoolean("enable_internet_search", false)
        if (!enableInternetSearch && isInternetPriceSearchMode) {
            exitInternetSearchMode()
        }
        updateInternetSearchButtonVisibility()
        filterAndRenderData(delayMillis = 0L, resetLimit = false)

        ReusableDialogHelper.checkAndShowBroadcast(this, lifecycleScope)
    }

    private fun scrollToTopWithLimit(recyclerView: RecyclerView) {
        recyclerView.smoothScrollToPosition(0)
        lifecycleScope.launch {
            kotlinx.coroutines.delay(1200)
            recyclerView.scrollToPosition(0)
        }
    }

    override fun onBackPressed() {
        if (isInternetPriceSearchMode) {
            ReusableDialogHelper.showCustomDialog(
                context = this,
                title = "Close Internet Search",
                message = "Are you sure you want to close the Internet Price Search?",
                positiveButtonText = "Close",
                positiveAction = {
                    exitInternetSearchMode()
                },
                negativeButtonText = "No",
                negativeAction = {}
            )
            return
        }
        if (currentSearchQuery.isNotEmpty()) {
            searchEditText.setText("")
            return
        }
        if (!isPricesTabActive) {
            selectTab(true)
            return
        }
        if (isPricesTabActive) {
            val layoutManager = rvCustomerPrices.layoutManager as? LinearLayoutManager
            val firstVisible = layoutManager?.findFirstVisibleItemPosition() ?: 0
            if (firstVisible > 0) {
                scrollToTopWithLimit(rvCustomerPrices)
                return
            }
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

    private fun selectTab(isPrices: Boolean) {
        if (isPricesTabActive == isPrices) {
            if (isPrices) {
                scrollToTopWithLimit(rvCustomerPrices)
            } else {
                rvCustomerStores.smoothScrollToPosition(0)
            }
            return
        }
        searchJob?.cancel()
        isPricesTabActive = isPrices
        val orangeColor = ContextCompat.getColor(this, R.color.presyo_orange)
        val greyColor = Color.parseColor("#999A9A")

        if (shimmerPricesContainer.visibility == View.VISIBLE || shimmerStoresContainer.visibility == View.VISIBLE) {
            if (isPrices) {
                shimmerPricesContainer.visibility = View.VISIBLE
                shimmerPricesContainer.startShimmer()
                shimmerStoresContainer.visibility = View.GONE
                shimmerStoresContainer.stopShimmer()
            } else {
                shimmerStoresContainer.visibility = View.VISIBLE
                shimmerStoresContainer.startShimmer()
                shimmerPricesContainer.visibility = View.GONE
                shimmerPricesContainer.stopShimmer()
            }
        }

        val activePadding = (11 * resources.displayMetrics.density).toInt()
        val inactivePadding = (14 * resources.displayMetrics.density).toInt()

        if (isPrices) {
            // Prices Active
            pricesIcon.setColorFilter(orangeColor)
            pricesText.setTextColor(orangeColor)
            pricesIconContainer.setBackgroundResource(R.drawable.bg_nav_icon_active)
            pricesIconContainer.setPadding(activePadding, activePadding, activePadding, activePadding)

            // Stores Inactive
            storesIcon.setColorFilter(greyColor)
            storesText.setTextColor(greyColor)
            storesIconContainer.setBackgroundResource(R.drawable.bg_nav_icon_inactive)
            storesIconContainer.setPadding(inactivePadding, inactivePadding, inactivePadding, inactivePadding)

            layoutPricesTabContainer.visibility = if (shimmerPricesContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            rvCustomerStores.visibility = View.GONE

            searchEditText.hint = "Search Item.."
        } else {
            // Stores Active
            storesIcon.setColorFilter(orangeColor)
            storesText.setTextColor(orangeColor)
            storesIconContainer.setBackgroundResource(R.drawable.bg_nav_icon_active)
            storesIconContainer.setPadding(activePadding, activePadding, activePadding, activePadding)

            // Prices Inactive
            pricesIcon.setColorFilter(greyColor)
            pricesText.setTextColor(greyColor)
            pricesIconContainer.setBackgroundResource(R.drawable.bg_nav_icon_inactive)
            pricesIconContainer.setPadding(inactivePadding, inactivePadding, inactivePadding, inactivePadding)

            layoutPricesTabContainer.visibility = View.GONE
            rvCustomerStores.visibility = if (shimmerStoresContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE

            // Clear inputted search when user navigates to stores tab
            searchEditText.setText("")
            currentSearchQuery = ""

            searchEditText.hint = "Search Store..."
        }
        updateFilterTabVisibility()
        updateInternetSearchButtonVisibility()
        updateQuickSearchCardsVisibility()
        filterAndRenderData(delayMillis = 0)
    }

    private fun updateInternetSearchButtonVisibility() {
        if (isInternetPriceSearchMode) {
            btnInternetSearchMode.visibility = View.GONE
            return
        }
        
        // Ensure inside search button and internet icon are hidden when not in internet search mode
        ivSearchInternetIcon.visibility = View.GONE
        btnInternetSearchAction.visibility = View.GONE

        val enableInternetSearch = getSharedPreferences("presyo_prefs", MODE_PRIVATE).getBoolean("enable_internet_search", false)
        val shouldShow = enableInternetSearch && isPricesTabActive && currentSearchQuery.isEmpty()
        
        btnInternetSearchMode.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun enterInternetSearchMode(initialQuery: String? = null) {
        isSwitchingModes = true
        isInternetPriceSearchMode = true
        internetSearchFailureCount = 0

        val curvedHeaderContainer = findViewById<android.view.ViewGroup>(R.id.curvedHeaderContainer)
        val transition = android.transition.TransitionSet().apply {
            ordering = android.transition.TransitionSet.ORDERING_TOGETHER
            addTransition(android.transition.ChangeBounds())
            addTransition(android.transition.Fade())
            duration = 300
        }
        android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer, transition)

        headerDivider.visibility = View.VISIBLE
        findViewById<View>(R.id.searchEditTextContainer).background = 
            androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_customer_search_input_teal)
        ivSearchInternetIcon.visibility = View.VISIBLE
        btnBackToLocalStoresTop.visibility = View.VISIBLE
        btnInternetSearchAction.visibility = View.VISIBLE

        searchAdapter.updateList(emptyList())
        searchEditText.hint = "Find online prices..."
        btnInternetSearchMode.visibility = View.GONE
        layoutInternetBottomCard.visibility = View.GONE
        updateFilterTabVisibility()
        
        // Disable scroll up refresh
        swipeRefreshLayout.isEnabled = false

        // Slide down bottom navigation container to prevent interaction
        val bottomBarHeight = bottomNavigationContainer.height.toFloat()
        val slideDist = if (bottomBarHeight > 0) bottomBarHeight else 300f
        bottomNavigationContainer.animate()
            .translationY(slideDist)
            .setDuration(300)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
            .start()

        if (initialQuery != null) {
            searchEditText.setText(initialQuery)
            searchEditText.setSelection(initialQuery.length)
            performInternetSearch(initialQuery)
        } else {
            searchEditText.setText("")
            toggleEmptyState(true, "Internet Price Search")
        }
        updateQuickSearchCardsVisibility()
        fabCameraSearch.visibility = View.VISIBLE
        isSwitchingModes = false
    }

    private fun exitInternetSearchMode() {
        isSwitchingModes = true
        isInternetPriceSearchMode = false

        // Clear the search result cache — the user has explicitly chosen to leave online search
        clearInternetSearchCache()
        fabCameraSearch.visibility = View.GONE

        // Cancel jobs and stop animations
        internetSearchJob?.cancel()
        internetSearchJob = null
        stopInternetSearchAnimations()

        val curvedHeaderContainer = findViewById<android.view.ViewGroup>(R.id.curvedHeaderContainer)
        val transition = android.transition.TransitionSet().apply {
            ordering = android.transition.TransitionSet.ORDERING_TOGETHER
            addTransition(android.transition.ChangeBounds())
            addTransition(android.transition.Fade())
            duration = 300
        }
        android.transition.TransitionManager.beginDelayedTransition(curvedHeaderContainer, transition)

        headerDivider.visibility = View.GONE
        headerProgressBar.visibility = View.GONE
        layoutInternetSearchProgress.visibility = View.GONE
        btnInternetSearchAction.text = "Search"
        findViewById<View>(R.id.searchEditTextContainer).background = 
            androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_customer_search_input)
        ivSearchInternetIcon.visibility = View.GONE
        btnBackToLocalStoresTop.visibility = View.GONE
        btnInternetSearchAction.visibility = View.GONE

        searchEditText.setText("")
        searchEditText.hint = if (isPricesTabActive) "Search Item.." else "Search Store..."
        currentSearchQuery = ""
        layoutInternetBottomCard.visibility = View.GONE
        updateFilterTabVisibility()
        
        // Re-enable scroll up refresh
        swipeRefreshLayout.isEnabled = true

        // Slide back up bottom navigation container
        bottomNavigationContainer.animate()
            .translationY(0f)
            .setDuration(300)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
            .start()
        
        updateInternetSearchButtonVisibility()
        updateQuickSearchCardsVisibility()
        filterAndRenderData(delayMillis = 0L)
        isSwitchingModes = false
    }

    // ─── Internet Search Cache Helpers ────────────────────────────────────────

    /**
     * Persist the successful internet search result to disk so it survives process death
     * (e.g. Android kills the app after a long browser session and the user reopens it).
     */
    private fun saveInternetSearchToDisk(query: String, results: List<InternetSearchProduct>) {
        try {
            val json = internetSearchCacheJson.encodeToString(results)
            getSharedPreferences("presyo_prefs", MODE_PRIVATE).edit()
                .putString("cached_internet_query", query)
                .putString("cached_internet_results", json)
                .apply()
        } catch (e: Exception) {
            Log.w("CustomerHome", "Failed to save internet search cache: ${e.message}")
        }
    }

    /**
     * Restore a previously cached internet search result from disk.
     * Returns a Pair<query, results> or null if nothing is cached.
     */
    private fun loadInternetSearchFromDisk(): Pair<String, List<InternetSearchProduct>>? {
        return try {
            val prefs = getSharedPreferences("presyo_prefs", MODE_PRIVATE)
            val query = prefs.getString("cached_internet_query", null) ?: return null
            val json = prefs.getString("cached_internet_results", null) ?: return null
            val results = internetSearchCacheJson.decodeFromString<List<InternetSearchProduct>>(json)
            if (results.isEmpty()) null else Pair(query, results)
        } catch (e: Exception) {
            Log.w("CustomerHome", "Failed to load internet search cache: ${e.message}")
            null
        }
    }

    /**
     * Clear both the in-memory and on-disk internet search caches.
     * Called only when the user explicitly exits the online search mode.
     */
    private fun clearInternetSearchCache() {
        cachedInternetSearchQuery = null
        cachedInternetSearchResults = null
        getSharedPreferences("presyo_prefs", MODE_PRIVATE).edit()
            .remove("cached_internet_query")
            .remove("cached_internet_results")
            .apply()
    }

    // ─── External Redirect Helpers ────────────────────────────────────────────

    /**
     * Shows a centered confirmation pop-up before opening the product's external page.
     * Reuses [ReusableDialogHelper.showCustomDialog] (and its AppCompatButton styling)
     * to stay consistent with the existing dialog style across the whole app.
     */
    private fun showExternalRedirectDialog(product: InternetSearchProduct) {
        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = "Visit Store Website?",
            message = "You are about to view \"${product.itemName}\" on ${product.sourceName}.\n\nExternal websites may have different prices and availability.",
            positiveButtonText = "Open Website",
            positiveAction = { openExternalProductLink(product) },
            negativeButtonText = "Cancel"
        )
    }

    /**
     * Resolves the final URL for a product and opens it in the user's default external browser.
     *
     * - If [InternetSearchProduct.productUrl] is a valid URL it is used directly.
     * - Otherwise, a Google Search query is constructed as a safe fallback so the user
     *   is never left with a broken or dead link.
     */
    private fun openExternalProductLink(product: InternetSearchProduct) {
        val resolvedUrl = resolveProductUrl(product)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(resolvedUrl))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "No web browser found to open this link.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e("CustomerHome", "Failed to open URL: $resolvedUrl — ${e.message}")
            Toast.makeText(this, "Could not open the link.", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Returns a valid URL for the given product.
     * Uses [InternetSearchProduct.productUrl] if it is a proper http/https URL,
     * otherwise falls back to a Google search query combining the item name, source, and
     * "price philippines" so the user always reaches a useful page.
     */
    private fun resolveProductUrl(product: InternetSearchProduct): String {
        val directUrl = product.productUrl
        if (!directUrl.isNullOrBlank() &&
            (directUrl.startsWith("https://") || directUrl.startsWith("http://"))
        ) {
            return directUrl
        }
        // Fallback: build a targeted Google search query
        val searchTerms = "${product.itemName} ${product.sourceName} price philippines"
        val encoded = URLEncoder.encode(searchTerms, "UTF-8")
        return "https://www.google.com/search?q=$encoded"
    }

    // ─── Visual Search (Photo / Camera) Helpers ──────────────────────────────

    /**
     * Opens the reusable photo choice dialog with title "Search Product by Photo".
     */
    private fun showVisualSearchChoiceDialog() {
        ReusableDialogHelper.showPhotoChoiceDialog(
            context = this,
            title = "Search Product by Photo",
            onTakePhoto = {
                checkCameraPermissionAndLaunch()
            },
            onUploadPhoto = {
                gallerySearchLauncher.launch("image/*")
            }
        )
    }

    private fun checkCameraPermissionAndLaunch() {
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.CAMERA
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            launchCameraForSearch()
        } else {
            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
        }
    }

    private fun launchCameraForSearch() {
        try {
            cleanupTempCameraFile()
            val cameraDir = File(cacheDir, "shared_images").apply { mkdirs() }
            val file = File(cameraDir, "temp_search_${System.currentTimeMillis()}.jpg")
            tempCameraFile = file
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            tempCameraUri = uri
            cameraSearchLauncher.launch(uri)
        } catch (e: Exception) {
            Log.e("CustomerHome", "Error launching camera: ${e.message}")
            Toast.makeText(this, "Could not open camera.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cleanupTempCameraFile() {
        try {
            tempCameraFile?.delete()
            tempCameraFile = null
            tempCameraUri = null
        } catch (_: Exception) {}
    }

    /**
     * Reads image bytes, downscales/compresses to save bandwidth & speed up inference,
     * and sends to Gemini to extract the exact product query for online price search.
     */
    private fun processImageForSearch(uri: Uri) {
        // Clear previous search items, list, and cache immediately so the
        // loading state animation does not overlap old search results
        searchAdapter.updateList(emptyList())
        rvCustomerPrices.visibility = View.GONE
        layoutInternetBottomCard.visibility = View.GONE
        toggleEmptyState(false, "")
        clearInternetSearchCache()

        // Show progress overlay
        layoutInternetSearchProgress.visibility = View.VISIBLE
        tvInternetSearchProgressSubtitle.text = "Identifying product from photo..."
        startInternetSearchAnimations()
        headerProgressBar.visibility = View.VISIBLE
        btnInternetSearchAction.text = "Searching..."
        btnBackToLocalStoresTop.visibility = View.GONE

        lifecycleScope.launch(Dispatchers.IO) {
            var compressedBytes: ByteArray? = null
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val originalBitmap = BitmapFactory.decodeStream(stream)
                    if (originalBitmap != null) {
                        // Downscale to max 1024px to ensure super fast upload and inference
                        val maxDimension = 1024
                        val width = originalBitmap.width
                        val height = originalBitmap.height
                        val scaledBitmap = if (width > maxDimension || height > maxDimension) {
                            val ratio = width.toFloat() / height.toFloat()
                            val (targetW, targetH) = if (ratio > 1) {
                                Pair(maxDimension, (maxDimension / ratio).toInt())
                            } else {
                                Pair((maxDimension * ratio).toInt(), maxDimension)
                            }
                            Bitmap.createScaledBitmap(originalBitmap, targetW, targetH, true)
                        } else {
                            originalBitmap
                        }

                        val baos = ByteArrayOutputStream()
                        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 80, baos)
                        compressedBytes = baos.toByteArray()

                        if (scaledBitmap != originalBitmap) {
                            scaledBitmap.recycle()
                        }
                        originalBitmap.recycle()
                    }
                }
            } catch (e: Exception) {
                Log.e("CustomerHome", "Failed to read image stream: ${e.message}")
            } finally {
                cleanupTempCameraFile()
            }

            val imageBytes = compressedBytes
            if (imageBytes == null || imageBytes.isEmpty()) {
                withContext(Dispatchers.Main) {
                    layoutInternetSearchProgress.visibility = View.GONE
                    stopInternetSearchAnimations()
                    headerProgressBar.visibility = View.GONE
                    btnInternetSearchAction.text = "Search"
                    btnBackToLocalStoresTop.visibility = View.VISIBLE
                    Toast.makeText(this@CustomerHomeActivity, "Could not load selected photo.", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            try {
                val identifiedName = GeminiParser.identifyProductFromImage(imageBytes)

                withContext(Dispatchers.Main) {
                    if (!identifiedName.isNullOrBlank()) {
                        // Populate search bar so user sees the recognized product
                        searchEditText.setText(identifiedName)
                        searchEditText.setSelection(identifiedName.length)
                        // Trigger standard internet price search pipeline
                        performInternetSearch(identifiedName)
                    } else {
                        layoutInternetSearchProgress.visibility = View.GONE
                        stopInternetSearchAnimations()
                        headerProgressBar.visibility = View.GONE
                        btnInternetSearchAction.text = "Search"
                        btnBackToLocalStoresTop.visibility = View.VISIBLE
                        Toast.makeText(
                            this@CustomerHomeActivity,
                            "Could not clearly identify the product. Please try another angle or enter name manually.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                Log.e("CustomerHome", "Gemini visual identification failed: ${e.message}")
                withContext(Dispatchers.Main) {
                    layoutInternetSearchProgress.visibility = View.GONE
                    stopInternetSearchAnimations()
                    headerProgressBar.visibility = View.GONE
                    btnInternetSearchAction.text = "Search"
                    btnBackToLocalStoresTop.visibility = View.VISIBLE
                    Toast.makeText(
                        this@CustomerHomeActivity,
                        UiErrorFormatter.toUserMessage(e, "Service busy. Try again."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun isGibberish(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true
        
        // Split into words
        val words = trimmed.split(Regex("\\s+"))
        for (word in words) {
            val cleanWord = word.filter { it.isLetter() }.lowercase()
            if (cleanWord.length >= 4) {
                // Check if it has repeated characters (e.g. "aaaa", "xxxx")
                if (cleanWord.all { it == cleanWord[0] }) {
                    return true
                }
                // Check if it has any vowels (a, e, i, o, u, y)
                val vowels = cleanWord.filter { it in "aeiouy" }
                if (vowels.isEmpty()) {
                    return true
                }
                
                // Check for too many consecutive consonants (e.g. 5 or more)
                var consecutiveConsonants = 0
                var maxConsecutiveConsonants = 0
                for (char in cleanWord) {
                    if (char in "aeiouy") {
                        consecutiveConsonants = 0
                    } else {
                        consecutiveConsonants++
                        if (consecutiveConsonants > maxConsecutiveConsonants) {
                            maxConsecutiveConsonants = consecutiveConsonants
                        }
                    }
                }
                if (maxConsecutiveConsonants >= 5) {
                    return true
                }
            }
        }
        return false
    }

    private fun performInternetSearch(query: String = searchEditText.text.toString().trim()) {
        if (query.isEmpty()) {
            Toast.makeText(this, "Please enter a search query", Toast.LENGTH_SHORT).show()
            return
        }

        // Empty list and hide errors
        searchAdapter.updateList(emptyList())
        toggleEmptyState(false, "")
        layoutInternetBottomCard.visibility = View.GONE
        rvCustomerPrices.visibility = View.GONE

        // Check if query is gibberish locally first to avoid letting the user wait for a network call
        if (isGibberish(query)) {
            // Show loaders
            layoutInternetSearchProgress.visibility = View.VISIBLE
            startInternetSearchAnimations()
            headerProgressBar.visibility = View.VISIBLE
            btnInternetSearchAction.text = "Searching..."
            btnBackToLocalStoresTop.visibility = View.GONE

            lifecycleScope.launch {
                // Small delay to make it feel natural/professional but fast
                kotlinx.coroutines.delay(400)
                // Hide loaders
                layoutInternetSearchProgress.visibility = View.GONE
                stopInternetSearchAnimations()
                headerProgressBar.visibility = View.GONE
                btnInternetSearchAction.text = "Search"
                btnBackToLocalStoresTop.visibility = View.VISIBLE

                rvCustomerPrices.visibility = View.VISIBLE
                searchAdapter.updateList(emptyList())
                toggleEmptyState(true, "No items found on that search")
                
                tvInternetBottomCardText.text = "No Items Found"
                tvInternetBottomCardAction.text = "Search again"
                tvInternetBottomCardAction.setOnClickListener {
                    searchEditText.requestFocus()
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.showSoftInput(searchEditText, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
                layoutInternetBottomCard.visibility = View.VISIBLE
                layoutInternetBottomCard.alpha = 0f
                layoutInternetBottomCard.animate().alpha(1f).setDuration(250).start()
            }
            return
        }

        // Check dynamic internet search quota
        val uid = SupabaseAuthService.getCurrentUserId()
        val userDetails = SubscriptionManager.getCachedSubscriptionDetails(this)
        val userTier = userDetails.tierId
        val tierInfo = userDetails.tierInfo
        if (!SubscriptionManager.hasQuotaAvailable(this, uid, SubscriptionManager.DailyQuotaType.INTERNET_SEARCH, tierInfo.internetSearchQuota)) {
            SubscriptionManager.showQuotaExhaustedDialog(
                activity = this,
                quotaType = SubscriptionManager.DailyQuotaType.INTERNET_SEARCH,
                currentTierId = userTier,
                onBonusGranted = {
                    performInternetSearch(query)
                }
            )
            return
        }

        // Show loaders
        layoutInternetSearchProgress.visibility = View.VISIBLE
        startInternetSearchAnimations()
        headerProgressBar.visibility = View.VISIBLE
        btnInternetSearchAction.text = "Searching..."
        btnBackToLocalStoresTop.visibility = View.GONE

        internetSearchJob?.cancel()
        internetSearchJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                // Call Gemini search prices
                val results = GeminiParser.searchInternetPrices(query)

                // Increment daily internet search usage
                SubscriptionManager.consumeQuota(this@CustomerHomeActivity, uid, SubscriptionManager.DailyQuotaType.INTERNET_SEARCH, tierInfo.internetSearchQuota)

                // Cache the successful results so the user can leave the app and return
                // without triggering another API call or consuming more quota
                if (results.isNotEmpty()) {
                    cachedInternetSearchQuery = query
                    cachedInternetSearchResults = results
                    saveInternetSearchToDisk(query, results)
                }

                // Map results to SearchItem and append BackToLocalCard at the very bottom
                val searchItems: List<SearchItem> = if (results.isNotEmpty()) {
                    results.map { SearchItem.InternetProduct(it) } + SearchItem.BackToLocalCard
                } else {
                    emptyList()
                }

                runOnUiThread {
                    internetSearchFailureCount = 0 // Reset failure count on success
                    
                    // Hide loaders
                    layoutInternetSearchProgress.visibility = View.GONE
                    stopInternetSearchAnimations()
                    headerProgressBar.visibility = View.GONE
                    btnInternetSearchAction.text = "Search"
                    btnBackToLocalStoresTop.visibility = if (results.isNotEmpty()) View.GONE else View.VISIBLE

                    rvCustomerPrices.visibility = View.VISIBLE
                    searchAdapter.updateList(searchItems)

                    if (results.isEmpty()) {
                        toggleEmptyState(true, "No items found on that search")
                        tvInternetBottomCardText.text = "No Items Found"
                        tvInternetBottomCardAction.text = "Search again"
                        tvInternetBottomCardAction.setOnClickListener {
                            searchEditText.requestFocus()
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                            imm.showSoftInput(searchEditText, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        }
                        layoutInternetBottomCard.visibility = View.VISIBLE
                        layoutInternetBottomCard.alpha = 0f
                        layoutInternetBottomCard.animate().alpha(1f).setDuration(250).start()
                    } else {
                        toggleEmptyState(false, "")
                        layoutInternetBottomCard.visibility = View.GONE
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    // Hide loaders
                    layoutInternetSearchProgress.visibility = View.GONE
                    stopInternetSearchAnimations()
                    headerProgressBar.visibility = View.GONE
                    btnInternetSearchAction.text = "Search"
                    btnBackToLocalStoresTop.visibility = View.VISIBLE

                    searchAdapter.updateList(emptyList())
                    
                    internetSearchFailureCount++
                    
                    if (internetSearchFailureCount >= 3) {
                        internetSearchFailureCount = 0 // Reset failure count when dialog is shown
                        
                        ReusableDialogHelper.showCustomDialog(
                            context = this@CustomerHomeActivity,
                            title = "Connection Lost",
                            message = "Failed to connect to online search. Would you like to continue trying or switch back to local stores search?",
                            positiveButtonText = "Continue",
                            positiveAction = {
                                performInternetSearch(query)
                            },
                            negativeButtonText = "Local Stores",
                            negativeAction = {
                                exitInternetSearchMode()
                            }
                        )
                    } else {
                        toggleEmptyState(true, "Connection lost. Please try again.")
                        tvInternetBottomCardText.text = "Connection Lost"
                        tvInternetBottomCardAction.text = "Reload"
                        tvInternetBottomCardAction.setOnClickListener {
                            performInternetSearch(query)
                        }
                        layoutInternetBottomCard.visibility = View.VISIBLE
                        layoutInternetBottomCard.alpha = 0f
                        layoutInternetBottomCard.animate().alpha(1f).setDuration(250).start()
                    }
                }
            }
        }
    }

    private fun startInternetSearchAnimations() {
        internetSkeletonLoader.resumeAnimations()

        internetMascotAnimator?.cancel()
        val density = resources.displayMetrics.density
        val ampX = 80f * density // Large infinity loop path
        val ampY = 30f * density
        
        internetMascotAnimator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 5000
            interpolator = android.view.animation.LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val tx = ampX * Math.sin(t.toDouble()).toFloat()
                val ty = ampY * Math.sin(2.0 * t.toDouble()).toFloat()
                imgInternetSearchMascot.translationX = tx
                imgInternetSearchMascot.translationY = ty
            }
            start()
        }

        internetTextCycleJob?.cancel()
        val phrases = listOf(
            "Finding the best prices...",
            "Comparing stores online...",
            "Retrieving latest item details...",
            "Sorting results for you...",
            "Almost there...",
            "Checking local availability...",
            "Analyzing Philippine market prices..."
        )
        
        internetTextCycleJob = lifecycleScope.launch {
            var index = 0
            while (isActive) {
                val text = phrases[index]
                withContext(Dispatchers.Main) {
                    tvInternetSearchProgressSubtitle.text = text
                }
                delay(4000)
                index = (index + 1) % phrases.size
            }
        }

        internetTextShimmerAnimator?.cancel()
        tvInternetSearchProgressSubtitle.post {
            val width = tvInternetSearchProgressSubtitle.width.toFloat()
            if (width <= 0) return@post

            val baseColor = tvInternetSearchProgressSubtitle.currentTextColor
            val highlightColor = Color.parseColor("#DDDDDD")
            
            val shader = android.graphics.LinearGradient(
                0f, 0f, width * 0.4f, 0f,
                intArrayOf(baseColor, highlightColor, baseColor),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            tvInternetSearchProgressSubtitle.paint.shader = shader

            internetTextShimmerAnimator = ValueAnimator.ofFloat(0f, width * 1.5f).apply {
                duration = 2500
                interpolator = android.view.animation.LinearInterpolator()
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { animator ->
                    val offset = animator.animatedValue as Float
                    val matrix = android.graphics.Matrix()
                    matrix.setTranslate(offset - width * 0.5f, 0f)
                    shader.setLocalMatrix(matrix)
                    tvInternetSearchProgressSubtitle.invalidate()
                }
                start()
            }
        }
    }

    private fun stopInternetSearchAnimations() {
        internetSkeletonLoader.stopAnimations()
        
        internetMascotAnimator?.cancel()
        internetMascotAnimator = null
        imgInternetSearchMascot.translationX = 0f
        imgInternetSearchMascot.translationY = 0f

        internetTextCycleJob?.cancel()
        internetTextCycleJob = null

        internetTextShimmerAnimator?.cancel()
        internetTextShimmerAnimator = null
        tvInternetSearchProgressSubtitle.paint.shader = null
        tvInternetSearchProgressSubtitle.invalidate()
    }

    private fun cancelInternetSearch() {
        internetSearchJob?.cancel()
        internetSearchJob = null
        runOnUiThread {
            headerProgressBar.visibility = View.GONE
            layoutInternetSearchProgress.visibility = View.GONE
            stopInternetSearchAnimations()
            btnInternetSearchAction.text = "Search"
            btnBackToLocalStoresTop.visibility = View.VISIBLE
            searchAdapter.updateList(emptyList())
            toggleEmptyState(true, "Internet Price Search")
        }
    }

    private fun triggerLoadMorePrices() {
        if (isLoadMoreLoading) return
        isLoadMoreLoading = true
        
        // Notify the adapter to show the loading spinner on the load more item
        filterAndRenderData(delayMillis = 0L, resetLimit = false)
        
        lifecycleScope.launch {
            // Wait for 800ms to show the simple but professional loading state
            kotlinx.coroutines.delay(800)
            
            // Increase visible limit by 50
            visibleProductsLimit += 20
            isLoadMoreLoading = false
            
            // Re-render data without resetting limit
            filterAndRenderData(delayMillis = 0L, resetLimit = false)
        }
    }

    private fun showBottomSheet() {
        dimmedBackground.visibility = View.VISIBLE
        addStoreBottomSheet.visibility = View.VISIBLE
        addStoreBottomSheet.post {
            val height = addStoreBottomSheet.height.toFloat()
            addStoreBottomSheet.translationY = height
            addStoreBottomSheet.animate()
                .translationY(0f)
                .setDuration(300)
                .start()
        }
        dimmedBackground.alpha = 0f
        dimmedBackground.animate()
            .alpha(1f)
            .setDuration(300)
            .start()
    }

    private fun hideBottomSheet() {
        val height = addStoreBottomSheet.height.toFloat()
        addStoreBottomSheet.animate()
            .translationY(height)
            .setDuration(300)
            .withEndAction {
                addStoreBottomSheet.visibility = View.GONE
                dimmedBackground.visibility = View.GONE
            }
            .start()

        dimmedBackground.animate()
            .alpha(0f)
            .setDuration(300)
            .start()
    }

    class SukiStoreSearchAdapter(
        private var stores: List<StoreDetailRow>,
        private val onSelectionChanged: (List<StoreDetailRow>) -> Unit
    ) : RecyclerView.Adapter<SukiStoreSearchAdapter.ViewHolder>() {
        private val selectedStoreIds = mutableSetOf<String>()

        fun getSelectedStores(): List<StoreDetailRow> {
            return stores.filter { it.id in selectedStoreIds }
        }

        fun updateData(newStores: List<StoreDetailRow>) {
            stores = newStores
            selectedStoreIds.clear()
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_suki_store_result, parent, false)
            return ViewHolder(view)
        }

        override fun getItemCount(): Int = stores.size

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val store = stores[position]
            holder.bind(store, store.id in selectedStoreIds)
            holder.itemView.setOnClickListener {
                if (store.id in selectedStoreIds) {
                    selectedStoreIds.remove(store.id)
                } else {
                    selectedStoreIds.add(store.id)
                }
                notifyItemChanged(holder.adapterPosition)
                onSelectionChanged(getSelectedStores())
            }
        }

        class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val tvStoreName = itemView.findViewById<TextView>(R.id.tvStoreName)
            private val tvStoreType = itemView.findViewById<TextView>(R.id.tvStoreType)
            private val tvStoreBranch = itemView.findViewById<TextView>(R.id.tvStoreBranch)
            private val tvPrivateBadge = itemView.findViewById<TextView>(R.id.tvPrivateBadge)
            private val ivSelectIndicator = itemView.findViewById<ImageView>(R.id.ivSelectIndicator)

            fun bind(store: StoreDetailRow, isSelected: Boolean) {
                tvStoreName.text = store.name
                tvStoreType.text = store.type ?: "General Merchandise"
                tvStoreBranch.text = store.branch ?: "Main Branch"
                
                tvPrivateBadge.visibility = if (!store.is_public) View.VISIBLE else View.GONE
                
                itemView.setBackgroundResource(R.drawable.bg_card_unselected)
                ivSelectIndicator.imageTintList = null
                if (isSelected) {
                    ivSelectIndicator.setImageResource(R.drawable.ic_radio_checked_orange)
                } else {
                    ivSelectIndicator.setImageResource(R.drawable.ic_radio_unchecked)
                }
            }
        }
    }

    private fun showAddSukiDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_add_suki)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val etStoreId = dialog.findViewById<EditText>(R.id.etStoreId)
        val btnDialogEnter = dialog.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnDialogEnter)
        val btnDialogScanQr = dialog.findViewById<ImageView>(R.id.btnDialogScanQr)
        val btnDialogBack = dialog.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnDialogBack)
        val btnDialogAdd = dialog.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnDialogAdd)

        val rvStoreResults = dialog.findViewById<RecyclerView>(R.id.rvStoreResults)
        val layoutPlaceholder = dialog.findViewById<View>(R.id.layoutPlaceholder)
        val tvPlaceholderText = dialog.findViewById<TextView>(R.id.tvPlaceholderText)

        rvStoreResults.layoutManager = LinearLayoutManager(this)
        val resultsAdapter = SukiStoreSearchAdapter(emptyList()) { selectedList ->
            btnDialogAdd.isEnabled = selectedList.isNotEmpty()
        }
        rvStoreResults.adapter = resultsAdapter

        etStoreId.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val input = s?.toString()?.trim() ?: ""
                btnDialogEnter.isEnabled = input.length >= 2
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnDialogEnter.setOnClickListener {
            val rawId = etStoreId.text.toString().trim()
            val queryPattern = "%${rawId}%"
            
            Toast.makeText(this, "Searching for store...", Toast.LENGTH_SHORT).show()
            
            lifecycleScope.launch {
                try {
                    val stores = SupabaseProvider.client.postgrest["stores"]
                        .select(Columns.list("id", "name", "branch", "type", "is_public", "is_standard_store", "display_id", "subscription_tier")) {
                            filter {
                                eq("is_public", true)
                                or {
                                    ilike("name", queryPattern)
                                    eq("display_id", rawId.uppercase())
                                }
                            }
                        }
                        .decodeList<StoreDetailRow>()
                        
                    val filtered = stores.filter { !it.is_standard_store }
                    val hasStandardStoresExcluded = stores.any { it.is_standard_store }

                    runOnUiThread {
                        if (filtered.isEmpty()) {
                            if (hasStandardStoresExcluded) {
                                tvPlaceholderText?.text = "Store not found (standard comparator stores cannot be partnered)."
                            } else {
                                tvPlaceholderText?.text = "No store found in our system"
                            }
                            resultsAdapter.updateData(emptyList())
                            layoutPlaceholder.visibility = View.VISIBLE
                            rvStoreResults.visibility = View.GONE
                            btnDialogAdd.isEnabled = false
                        } else {
                            resultsAdapter.updateData(filtered)
                            layoutPlaceholder.visibility = View.GONE
                            rvStoreResults.visibility = View.VISIBLE
                            btnDialogAdd.isEnabled = false // Wait for selection

                            val density = resources.displayMetrics.density
                            val layoutParams = rvStoreResults.layoutParams
                            if (filtered.size >= 3) {
                                layoutParams.height = (190 * density).toInt()
                            } else {
                                layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                            }
                            rvStoreResults.layoutParams = layoutParams
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    runOnUiThread {
                        Toast.makeText(this@CustomerHomeActivity, UiErrorFormatter.toUserMessage(e, "Could not search right now."), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        btnDialogScanQr.setOnClickListener {
            activeAddSukiDialog = dialog
            val integrator = IntentIntegrator(this@CustomerHomeActivity)
            integrator.setPrompt("Scan Store QR Code")
            integrator.setOrientationLocked(false)
            integrator.setCaptureActivity(CustomScannerActivity::class.java)
            integrator.initiateScan()
        }

        btnDialogBack.setOnClickListener {
            dialog.dismiss()
        }

        btnDialogAdd.setOnClickListener {
            val selectedStores = resultsAdapter.getSelectedStores()
            val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
            if (selectedStores.isNotEmpty() && userId != null) {
                lifecycleScope.launch {
                    var successCount = 0
                    val failMessages = mutableListOf<String>()

                    for (store in selectedStores) {
                        try {
                            val isMember = try {
                                val members = SupabaseProvider.client.postgrest["store_members"]
                                    .select {
                                        filter {
                                            eq("store_id", store.id)
                                            eq("user_id", userId)
                                        }
                                    }
                                    .decodeList<StoreMemberCheckRow>()
                                members.isNotEmpty()
                            } catch (e: Exception) {
                                false
                            }

                            if (isMember) {
                                failMessages.add("${store.name}: Staff members cannot partner with their own stores.")
                                continue
                            }

                            val existing = try {
                                SupabaseProvider.client.postgrest["suki_relationships"]
                                    .select {
                                        filter {
                                            eq("user_id", userId)
                                            eq("store_id", store.id)
                                        }
                                    }
                                    .decodeList<SukiRelationshipRow>()
                            } catch (e: Exception) {
                                emptyList()
                            }

                            if (existing.isNotEmpty()) {
                                val status = existing.first().status
                                if (status == "active") {
                                    failMessages.add("${store.name}: Already a Suki.")
                                } else if (status == "pending") {
                                    failMessages.add("${store.name}: Partnership request is already pending.")
                                }
                                continue
                            }

                            val senderProfile = try { SupabaseAuthService.getUserProfile() } catch (e: Exception) { null }
                            val senderName = senderProfile?.name ?: "A user"

                            // Ensure the user profile exists in app_users to satisfy the foreign key constraint
                            try {
                                val currentUser = SupabaseProvider.client.auth.currentUserOrNull()
                                if (currentUser != null) {
                                    val email = currentUser.email ?: ""
                                    try {
                                        SupabaseProvider.client.postgrest["app_users"].upsert(
                                            mapOf(
                                                "id" to userId,
                                                "name" to senderName,
                                                "email" to email
                                            )
                                        )
                                    } catch (_: Exception) {}
                                }
                            } catch (uErr: Exception) {
                                uErr.printStackTrace()
                            }

                            // Call send_suki_request RPC to insert suki relationship and insert notifications for all parties
                            SupabaseProvider.client.postgrest.rpc(
                                "send_suki_request",
                                buildJsonObject {
                                    put("p_store_id", store.id)
                                }
                            )

                            successCount++
                        } catch (e: Exception) {
                            e.printStackTrace()
                            val friendlyMsg = getFriendlySukiErrorMessage(e)
                            failMessages.add("${store.name}: $friendlyMsg")
                        }
                    }

                    if (successCount > 0) {
                        Toast.makeText(this@CustomerHomeActivity, "Successfully requested Suki partnership for $successCount store(s)!", Toast.LENGTH_SHORT).show()
                    }
                    if (failMessages.isNotEmpty()) {
                        Toast.makeText(this@CustomerHomeActivity, failMessages.joinToString("\n"), Toast.LENGTH_LONG).show()
                    }
                    dialog.dismiss()
                    loadCustomerData()
                }
            }
        }

        dialog.show()
    }

    private fun normalizeStoreId(input: String): String {
        val trimmed = input.trim().uppercase()
        val regex = Regex("^SID(\\d{2})-(\\d+)$")
        val matchResult = regex.matchEntire(trimmed)
        if (matchResult != null) {
            val year = matchResult.groupValues[1]
            val numStr = matchResult.groupValues[2]
            val paddedNum = numStr.padStart(4, '0')
            return "SID$year-$paddedNum"
        }
        return trimmed
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result != null) {
            if (result.contents == null) {
                Toast.makeText(this, "Scanning cancelled", Toast.LENGTH_SHORT).show()
            } else {
                val scannedContent = result.contents
                val displayIdRegex = Regex("SID\\d{2}-\\d+")
                val match = displayIdRegex.find(scannedContent.uppercase())
                val extractedId = match?.value ?: scannedContent.trim()
                
                val dialog = activeAddSukiDialog
                if (dialog != null && dialog.isShowing) {
                    val etStoreId = dialog.findViewById<EditText>(R.id.etStoreId)
                    val btnDialogEnter = dialog.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnDialogEnter)
                    if (etStoreId != null && btnDialogEnter != null) {
                        etStoreId.setText(extractedId)
                        btnDialogEnter.performClick()
                    }
                }
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }


    private fun loadUserProfile() {
        profileIcon.setImageResource(R.drawable.avatar_default)
        profileIcon.clearColorFilter()

        val cachedDetails = SubscriptionManager.getCachedSubscriptionDetails(this)
        val cachedTier = if (cachedDetails.isExpired) "free" else cachedDetails.tierId
        AvatarStatusHelper.applyStatusBorder(profileIconContainer, cachedTier)

        lifecycleScope.launch {
            try {
                SupabaseAuthService.refreshSessionIfExpired()
            } catch (_: Exception) {}

            val profile = SupabaseAuthService.getUserProfile()
            if (profile != null) {
                val details = SubscriptionManager.calculateSubscriptionDetails(
                    tierId = profile.subscription_tier ?: "free",
                    expiresAtIso = profile.subscription_expires_at,
                    isAutoRenew = profile.subscription_auto_renew ?: false
                )
                val liveTier = if (details.isExpired) "free" else details.tierId
                AvatarStatusHelper.applyStatusBorder(profileIconContainer, liveTier)

                if (!profile.avatar_url.isNullOrBlank()) {
                    profileIcon.clearColorFilter()
                    profileIcon.load(profile.avatar_url) {
                        crossfade(true)
                        transformations(CircleCropTransformation())
                        error(R.drawable.avatar_default)
                    }
                } else {
                    profileIcon.setImageResource(R.drawable.avatar_default)
                    profileIcon.clearColorFilter()
                }
            } else {
                AvatarStatusHelper.applyStatusBorder(profileIconContainer, "free")
                profileIcon.setImageResource(R.drawable.avatar_default)
                profileIcon.clearColorFilter()
            }
        }
    }

    private fun loadCustomerData(showShimmer: Boolean = true) {
        if (showShimmer) {
            if (isPricesTabActive) {
                shimmerPricesContainer.visibility = View.VISIBLE
                shimmerPricesContainer.startShimmer()
                shimmerStoresContainer.visibility = View.GONE
                shimmerStoresContainer.stopShimmer()
            } else {
                shimmerStoresContainer.visibility = View.VISIBLE
                shimmerStoresContainer.startShimmer()
                shimmerPricesContainer.visibility = View.GONE
                shimmerPricesContainer.stopShimmer()
            }
            swipeRefreshLayout.visibility = View.GONE
            layoutEmptyState.visibility = View.GONE
        } else {
            swipeRefreshLayout.isRefreshing = true
        }

        lifecycleScope.launch {
            try {
                try {
                    SupabaseAuthService.refreshSessionIfExpired()
                } catch (_: Exception) {}
                val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
                if (userId == null) {
                    if (showShimmer) {
                        shimmerPricesContainer.stopShimmer()
                        shimmerPricesContainer.visibility = View.GONE
                        shimmerStoresContainer.stopShimmer()
                        shimmerStoresContainer.visibility = View.GONE
                        swipeRefreshLayout.visibility = View.VISIBLE
                    } else {
                        swipeRefreshLayout.isRefreshing = false
                    }
                    return@launch
                }

                // 1. Fetch suki store links
                val sukiLinks = try {
                    SupabaseProvider.client.postgrest["suki_relationships"]
                        .select {
                            filter { eq("user_id", userId) }
                        }
                        .decodeList<SukiRelationshipRow>()
                } catch (e: Exception) {
                    emptyList()
                }

                val sukiStoreIds = sukiLinks.filter { it.status == "active" }.map { it.store_id }.toSet()
                searchAdapter.updateLinkedStores(sukiStoreIds)
                updateQuickSearchCardsVisibility()

                if (sukiStoreIds.isEmpty()) {
                    allStores = emptyList()
                    allCategories = emptyList()
                    allProducts = emptyList()
                    baseProducts = emptyList()
                    filterAndRenderData()
                    if (showShimmer) {
                        shimmerPricesContainer.stopShimmer()
                        shimmerPricesContainer.visibility = View.GONE
                        shimmerStoresContainer.stopShimmer()
                        shimmerStoresContainer.visibility = View.GONE
                        swipeRefreshLayout.visibility = View.VISIBLE
                        if (isPricesTabActive) {
                            rvCustomerPrices.visibility = View.VISIBLE
                            rvCustomerStores.visibility = View.GONE
                        } else {
                            rvCustomerPrices.visibility = View.GONE
                            rvCustomerStores.visibility = View.VISIBLE
                        }
                    } else {
                        swipeRefreshLayout.isRefreshing = false
                    }
                    return@launch
                }

                // 2. Fetch ONLY Suki stores for default load
                val fetchedStores = try {
                    SupabaseProvider.client.postgrest["stores"]
                        .select {
                            filter {
                                isIn("id", sukiStoreIds.toList())
                            }
                            limit(1000)
                        }
                        .decodeList<StoreDetailRow>()
                } catch (e: Exception) {
                    android.util.Log.e("CustomerHomeActivity", "Failed to fetch stores", e)
                    emptyList()
                }

                allStores = fetchedStores.distinctBy { it.id }
                val sukiStoreIdsAll = (sukiStoreIds + allStores.filter { !it.is_standard_store }.map { it.id }).toSet()
                searchAdapter.updateLinkedStores(sukiStoreIdsAll)
                updateQuickSearchCardsVisibility()
                updateFilterTabVisibility(animate = false)
                val accessibleStoreIds = allStores.map { it.id }

                if (accessibleStoreIds.isEmpty()) {
                    allCategories = emptyList()
                    allProducts = emptyList()
                    baseProducts = emptyList()
                    filterAndRenderData()
                    if (showShimmer) {
                        shimmerPricesContainer.stopShimmer()
                        shimmerPricesContainer.visibility = View.GONE
                        shimmerStoresContainer.stopShimmer()
                        shimmerStoresContainer.visibility = View.GONE
                        swipeRefreshLayout.visibility = View.VISIBLE
                    } else {
                        swipeRefreshLayout.isRefreshing = false
                    }
                    return@launch
                }

                // 3 & 4. Fetch Categories & Products from Suki stores concurrently
                val (allCategoriesResult, allProductsResult) = coroutineScope {
                    val categoryDeferred = async {
                        try {
                            SupabaseProvider.client.postgrest["categories"]
                                .select {
                                    filter { isIn("store_id", accessibleStoreIds) }
                                    limit(5000)
                                }
                                .decodeList<CategoryDetailRow>()
                        } catch (e: Exception) {
                            android.util.Log.e("CustomerHomeActivity", "Failed to fetch categories", e)
                            emptyList<CategoryDetailRow>()
                        }
                    }

                    val productDeferred = async {
                        try {
                            SupabaseProvider.client.postgrest["products"]
                                .select {
                                    filter {
                                        isIn("store_id", accessibleStoreIds)
                                        eq("is_public", true)
                                    }
                                    limit(10000)
                                }
                                .decodeList<ProductDetailRow>()
                        } catch (e: Exception) {
                            android.util.Log.e("CustomerHomeActivity", "Failed to fetch public products", e)
                            emptyList<ProductDetailRow>()
                        }
                    }

                    Pair(categoryDeferred.await(), productDeferred.await())
                }

                allCategories = allCategoriesResult
                allProducts = allProductsResult

                // 5. Fetch product counts from database
                try {
                    val counts = SupabaseProvider.client.postgrest.rpc(
                        "get_store_product_counts",
                        kotlinx.serialization.json.buildJsonObject {
                            put("p_store_ids", kotlinx.serialization.json.buildJsonArray {
                                accessibleStoreIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                            })
                        }
                    ).decodeList<StoreProductCountRow>()
                    storeProductCounts = counts.associate { it.store_id to it.public_count }
                } catch (e: Exception) {
                    storeProductCounts = allProducts.groupBy { it.store_id }.mapValues { it.value.size }
                }

                // Precompute baseProducts once data is loaded
                val storeMap = allStores.associateBy { it.id }
                val categoryMap = allCategories.associateBy { it.id }

                baseProducts = allProducts.map { prod ->
                    val store = storeMap[prod.store_id]
                    val category = categoryMap[prod.category_id]
                    DisplayProduct(
                        id = prod.id,
                        name = prod.name,
                        description = prod.description,
                        price = prod.price,
                        unit = prod.unit,
                        storeId = prod.store_id,
                        storeName = store?.name ?: "Unknown Store",
                        storeLocation = store?.branch ?: "Main Branch",
                        categoryName = category?.name ?: "PRICELIST",
                        isPresyohan = store?.is_standard_store ?: false
                    )
                }.shuffled()

                visibleProductsLimit = 10
                isLoadMoreLoading = false
                if (isInternetPriceSearchMode) {
                    // Cache-aware guard: if we already have results for the active query in
                    // memory, do NOT call performInternetSearch again. This prevents the app
                    // from draining the user's daily search quota when they simply switch
                    // back from the external browser or another app.
                    val cached = cachedInternetSearchResults
                    val cachedQuery = cachedInternetSearchQuery
                    if (cached != null && !cached.isEmpty() && cachedQuery == currentSearchQuery) {
                        // Results are already displayed — just ensure the list stays intact
                        val searchItems: List<SearchItem> =
                            cached.map { SearchItem.InternetProduct(it) } + SearchItem.BackToLocalCard
                        rvCustomerPrices.visibility = View.VISIBLE
                        searchAdapter.updateList(searchItems)
                    } else if (currentSearchQuery.isNotEmpty()) {
                        // A genuinely new query — go ahead and fetch
                        performInternetSearch(currentSearchQuery)
                    } else {
                        searchAdapter.updateList(emptyList())
                        toggleEmptyState(true, "Search prices online...")
                    }
                } else {
                    filterAndRenderData()
                }
                ReusableDialogHelper.resetReloadCount()
            } catch (e: Exception) {
                e.printStackTrace()
                val handled = ReusableDialogHelper.handleNetworkError(this@CustomerHomeActivity, e) {
                    loadCustomerData(showShimmer = true)
                }
                if (!handled) {
                    Toast.makeText(this@CustomerHomeActivity, UiErrorFormatter.toUserMessage(e, "Could not load data."), Toast.LENGTH_SHORT).show()
                }
            } finally {
                swipeRefreshLayout.isRefreshing = false
                if (showShimmer) {
                    shimmerPricesContainer.stopShimmer()
                    shimmerPricesContainer.visibility = View.GONE
                    shimmerStoresContainer.stopShimmer()
                    shimmerStoresContainer.visibility = View.GONE
                    swipeRefreshLayout.visibility = View.VISIBLE

                    // Ensure the correct RecyclerView is visible after shimmer
                    if (isPricesTabActive) {
                        rvCustomerPrices.visibility = View.VISIBLE
                        rvCustomerStores.visibility = View.GONE
                    } else {
                        rvCustomerPrices.visibility = View.GONE
                        rvCustomerStores.visibility = View.VISIBLE
                    }
                }

                if (allStores.isEmpty() && !hasAutoOpenedBottomSheet) {
                    hasAutoOpenedBottomSheet = true
                    showBottomSheet()
                }
            }
        }
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        return com.presyohan.app.helper.SearchHelper.levenshteinDistance(s1, s2)
    }

    private fun isFuzzyMatch(token: String, text: String): Boolean {
        return com.presyohan.app.helper.SearchHelper.isFuzzyMatch(token, text)
    }

    private fun matchPrice(token: String, price: Double): Boolean {
        return com.presyohan.app.helper.SearchHelper.matchPrice(token, price)
    }

    private fun matchesProduct(tokens: List<String>, product: DisplayProduct): Boolean {
        val name = product.name.lowercase(Locale.getDefault())
        val desc = (product.description ?: "").lowercase(Locale.getDefault())
        val cat = product.categoryName.lowercase(Locale.getDefault())
        val store = product.storeName.lowercase(Locale.getDefault())
        val unit = (product.unit ?: "").lowercase(Locale.getDefault())

        for (token in tokens) {
            if (token.isEmpty()) continue
            val t = token.lowercase(Locale.getDefault())

            val matchesName = name.contains(t)
            val matchesDesc = desc.contains(t)
            val matchesCat = cat.contains(t)
            val matchesStore = store.contains(t)
            val matchesUnit = unit.contains(t)
            val matchesPrice = com.presyohan.app.helper.SearchHelper.matchPrice(t, product.price)

            if (!matchesName && !matchesDesc && !matchesCat && !matchesStore && !matchesUnit && !matchesPrice) {
                return false
            }
        }
        return true
    }

    private fun calculateMatchScore(query: String, product: DisplayProduct): Double {
        val q = query.lowercase(Locale.getDefault()).trim()
        if (q.isEmpty()) return 0.0

        val name = product.name.lowercase(Locale.getDefault()).trim()
        val desc = (product.description ?: "").lowercase(Locale.getDefault()).trim()
        val cat = product.categoryName.lowercase(Locale.getDefault()).trim()
        val store = product.storeName.lowercase(Locale.getDefault()).trim()

        var score = 0.0

        // Tier 1: Product Name Exact / Start / Substring Match (HIGHEST PRIORITY)
        if (name == q) {
            score += 10000.0
        } else if (name.startsWith(q)) {
            score += 5000.0
        } else if (name.contains(q)) {
            score += 2000.0
        }

        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (token in tokens) {
            if (name.contains(token)) {
                score += 1000.0
            }
            if (desc.contains(token)) {
                score += 300.0
            }
            // Tier 3: Category match (Lower priority than direct product name match)
            if (cat.contains(token)) {
                score += 100.0
            }
            if (store.contains(token)) {
                score += 50.0
            }
        }

        return score
    }

    private fun matchesCategoryName(query: String, categoryName: String): Boolean {
        if (query.isEmpty()) return false
        val q = query.lowercase(Locale.getDefault())
        val c = categoryName.lowercase(Locale.getDefault())
        if (!c.contains(q) && !q.contains(c)) return false
        return q.length >= 6 || (q.length.toDouble() / c.length.toDouble()) >= 0.6
    }

    private fun matchesCategoryTokens(categoryQuery: String, categoryName: String): Boolean {
        val tokens = categoryQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { token -> isFuzzyMatch(token, categoryName) }
    }

    private fun filterAndRenderData(delayMillis: Long = 0, resetLimit: Boolean = true) {
        val query = currentSearchQuery.trim()
        val isPrices = isPricesTabActive
        
        if (resetLimit) {
            visibleProductsLimit = 10
            isLoadMoreLoading = false
        }
        
        // Take snapshots of data for thread-safe background processing
        val snapshotStores = allStores
        val snapshotCategories = allCategories
        val snapshotProducts = allProducts
        val snapshotBaseProducts = baseProducts

        val isCategoryQueryEarly = query.contains("Categories", ignoreCase = true) || query.contains("Category", ignoreCase = true)
        searchJob?.cancel()
        searchJob = lifecycleScope.launch {
            val effectiveDelay = if (isCategoryQueryEarly) 0L else delayMillis
            if (effectiveDelay > 0) {
                kotlinx.coroutines.delay(effectiveDelay)
            }

            if (isPrices) {
                if (isInternetPriceSearchMode) {
                    return@launch
                }
                
                updateFilterTabVisibility()
                
                // If query is empty, render default prices tab
                if (query.isEmpty()) {
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                    if (searchEditText.hasFocus()) {
                        rvCustomerPrices.visibility = View.GONE
                    } else {
                        rvCustomerPrices.visibility = View.VISIBLE
                    }

                    val searchItems: List<SearchItem> = if (snapshotStores.isEmpty()) {
                        emptyList()
                    } else {
                        val defaultHeader = SearchItem.DefaultHeader(
                            stores = snapshotStores.shuffled(),
                            categories = snapshotCategories,
                            products = snapshotProducts,
                            storeProductCounts = storeProductCounts
                        )
                        val filteredBaseProducts = when (activePillFilterId) {
                            R.id.chipFilterPresyohan -> snapshotBaseProducts.filter { it.isPresyohan }
                            R.id.chipFilterSuki -> snapshotBaseProducts.filter { searchAdapter.linkedStoreIds.contains(it.storeId) && !it.isPresyohan }
                            else -> snapshotBaseProducts
                        }
                        val limitedProducts = filteredBaseProducts.take(visibleProductsLimit).map { SearchItem.Product(it) }
                        val loadMore = if (filteredBaseProducts.size > visibleProductsLimit) {
                            listOf(SearchItem.LoadMorePrices(isLoadMoreLoading))
                        } else {
                            emptyList()
                        }
                        val enableInternetSearch = getSharedPreferences("presyo_prefs", MODE_PRIVATE).getBoolean("enable_internet_search", false)
                        val internetCard = if (enableInternetSearch) listOf(SearchItem.InternetSearchCard("")) else emptyList()
                        listOf(defaultHeader) + limitedProducts + loadMore + internetCard
                    }

                    searchAdapter.updateList(searchItems)
                    toggleEmptyState(false, "")
                    return@launch
                }

                // Handle Category Search (e.g. "Category: ", "StoreName Categories: ", etc.)
                val isCategorySearch = query.contains("Categories:", ignoreCase = true) ||
                        query.contains("Category:", ignoreCase = true) ||
                        query.contains("Categories :", ignoreCase = true) ||
                        query.contains("Category :", ignoreCase = true) ||
                        query.equals("Categories", ignoreCase = true) ||
                        query.equals("Category", ignoreCase = true) ||
                        query.startsWith("Categories ", ignoreCase = true) ||
                        query.startsWith("Category ", ignoreCase = true) ||
                        query.endsWith("Categories", ignoreCase = true) ||
                        query.endsWith("Category", ignoreCase = true) ||
                        query.contains(" Categories ", ignoreCase = true) ||
                        query.contains(" Category ", ignoreCase = true)

                if (isCategorySearch) {
                    val delimiterRegex = Regex("Categories:|Category:|Categories :|Category :|Categories|Category", RegexOption.IGNORE_CASE)
                    val match = delimiterRegex.find(query)
                    val (storePrefix, filterQuery) = if (match != null) {
                        val prefix = query.substring(0, match.range.first).trim()
                        val filter = query.substring(match.range.last + 1).trim().removePrefix(":").trim()
                        Pair(prefix, filter)
                    } else {
                        Pair("", "")
                    }

                    val matchingStore = if (storePrefix.isNotEmpty()) {
                        snapshotStores.find { it.name.equals(storePrefix, ignoreCase = true) }
                            ?: snapshotStores.find { it.name.contains(storePrefix, ignoreCase = true) || isFuzzyMatch(storePrefix, it.name) }
                    } else null

                    val eligibleStores = if (storePrefix.isNotEmpty()) {
                        if (matchingStore != null) listOf(matchingStore) else emptyList()
                    } else {
                        snapshotStores
                    }

                    val eligibleStoreIds = eligibleStores.map { it.id }.toSet()
                    val storeMap = snapshotStores.associateBy { it.id }

                    val matchingCategories = snapshotCategories.filter { cat ->
                        eligibleStoreIds.contains(cat.store_id) &&
                            (filterQuery.isEmpty() || cat.name.contains(filterQuery, ignoreCase = true) || isFuzzyMatch(filterQuery, cat.name))
                    }

                    val sortedCategories = matchingCategories.sortedWith(
                        compareBy<CategoryDetailRow> { it.name.lowercase(Locale.getDefault()) }
                            .thenBy { storeMap[it.store_id]?.name?.lowercase(Locale.getDefault()) ?: "" }
                    )

                    val categorySearchItems: List<SearchItem> = sortedCategories.mapNotNull { cat ->
                        val store = storeMap[cat.store_id] ?: return@mapNotNull null
                        val count = snapshotProducts.count { it.category_id == cat.id }
                        val displayCat = DisplayCategory(
                            categoryId = cat.id,
                            categoryName = cat.name,
                            storeId = store.id,
                            storeName = store.name,
                            storeLocation = store.branch ?: "Main Branch",
                            itemCount = count
                        )
                        SearchItem.Category(displayCat)
                    }

                    searchAdapter.updateList(categorySearchItems)
                    findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                    rvCustomerPrices.visibility = View.VISIBLE
                    rvCustomerStores.visibility = View.GONE

                    val emptyMsg = when {
                        storePrefix.isNotEmpty() && matchingStore == null -> "Store \"$storePrefix\" not found in your store list"
                        matchingStore != null && filterQuery.isNotEmpty() -> "No categories matching \"$filterQuery\" in ${matchingStore.name}"
                        matchingStore != null -> "No categories found for ${matchingStore.name}"
                        filterQuery.isNotEmpty() -> "No categories matching \"$filterQuery\""
                        else -> "No categories found"
                    }
                    toggleEmptyState(categorySearchItems.isEmpty(), emptyMsg)
                    return@launch
                }

                // If query is NOT empty: dynamically fetch products & categories from Supabase and render matching items
                val publicProductsResult: List<DisplayProduct> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val pattern = "%$query%"

                        // 1. Direct product query by name or description (ONLY public products)
                        val directProducts = SupabaseProvider.client.postgrest["products"].select {
                            filter {
                                eq("is_public", true)
                                or {
                                    ilike("name", pattern)
                                    ilike("description", pattern)
                                }
                            }
                            limit(200)
                        }.decodeList<ProductDetailRow>()

                        // 2. Category query by name
                        val matchingCategories = SupabaseProvider.client.postgrest["categories"].select {
                            filter {
                                ilike("name", pattern)
                            }
                            limit(100)
                        }.decodeList<CategoryDetailRow>()

                        val categoryProductIds = if (matchingCategories.isNotEmpty()) {
                            val catIds = matchingCategories.map { it.id }
                            SupabaseProvider.client.postgrest["products"].select {
                                filter {
                                    eq("is_public", true)
                                    isIn("category_id", catIds)
                                }
                                limit(200)
                            }.decodeList<ProductDetailRow>()
                        } else emptyList()

                        val combinedProducts = (directProducts + categoryProductIds).distinctBy { it.id }
                        if (combinedProducts.isEmpty()) return@withContext emptyList()

                        // 3. Fetch store and category metadata ONLY for matching product IDs (ultra-fast & lightweight)
                        val storeIds = combinedProducts.map { it.store_id }.distinct()
                        val categoryIds = combinedProducts.mapNotNull { it.category_id }.distinct()

                        val fetchedStores = if (storeIds.isNotEmpty()) {
                            SupabaseProvider.client.postgrest["stores"].select {
                                filter { isIn("id", storeIds) }
                            }.decodeList<StoreDetailRow>()
                        } else emptyList()

                        val fetchedCategories = if (categoryIds.isNotEmpty()) {
                            SupabaseProvider.client.postgrest["categories"].select {
                                filter { isIn("id", categoryIds) }
                            }.decodeList<CategoryDetailRow>()
                        } else emptyList()

                        val combinedStoreMap = (fetchedStores + snapshotStores).distinctBy { it.id }.associateBy { it.id }
                        val combinedCategoryMap = (fetchedCategories + snapshotCategories).distinctBy { it.id }.associateBy { it.id }

                        val eligibleProducts = combinedProducts.filter { prod ->
                            if (!prod.is_public) return@filter false
                            val st = combinedStoreMap[prod.store_id] ?: return@filter false
                            val isSuki = searchAdapter.linkedStoreIds.contains(prod.store_id)
                            val isStandard = st.is_standard_store
                            val isStorePublic = st.is_public
                            isSuki || isStandard || isStorePublic
                        }

                        eligibleProducts.map { prod ->
                            val st = combinedStoreMap[prod.store_id]
                            val cat = combinedCategoryMap[prod.category_id]
                            DisplayProduct(
                                id = prod.id,
                                name = prod.name,
                                description = prod.description,
                                price = prod.price,
                                unit = prod.unit,
                                storeId = prod.store_id,
                                storeName = st?.name ?: "Unknown Store",
                                storeLocation = st?.branch ?: "Main Branch",
                                categoryName = cat?.name ?: "PRICELIST",
                                isPresyohan = st?.is_standard_store ?: false
                            )
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        snapshotBaseProducts
                    }
                }

                val cleanTokens = query.split(Regex("\\s+")).filter { it.isNotEmpty() }
                
                val hasSukiStores = searchAdapter.linkedStoreIds.isNotEmpty()
                val filteredByPill = if (!hasSukiStores) {
                    publicProductsResult
                } else {
                    when (activePillFilterId) {
                        R.id.chipFilterPresyohan -> publicProductsResult.filter { it.isPresyohan }
                        R.id.chipFilterSuki -> publicProductsResult.filter { searchAdapter.linkedStoreIds.contains(it.storeId) }
                        else -> publicProductsResult
                    }
                }

                val matchedProducts = filteredByPill.filter { prod ->
                    matchesProduct(cleanTokens, prod)
                }.sortedByDescending { calculateMatchScore(query, it) }

                val enableInternetSearch = getSharedPreferences("presyo_prefs", MODE_PRIVATE).getBoolean("enable_internet_search", false)
                val limitedProducts = matchedProducts.take(visibleProductsLimit).map { SearchItem.Product(it) }
                val loadMore = if (matchedProducts.size > visibleProductsLimit) {
                    listOf(SearchItem.LoadMorePrices(isLoadMoreLoading))
                } else {
                    emptyList()
                }
                val internetCard = if (enableInternetSearch) listOf(SearchItem.InternetSearchCard(query)) else emptyList()
                val searchItems = limitedProducts + loadMore + internetCard

                searchAdapter.updateList(searchItems)
                findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                rvCustomerPrices.visibility = View.VISIBLE
                val emptyMessage = "No products found matching \"$query\""
                val hasActualResults = limitedProducts.isNotEmpty()
                toggleEmptyState(!hasActualResults, emptyMessage)
            } else {
                // Render Stores Tab (Displays ONLY Suki stores)
                val filteredStores = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val tokens = query.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    
                    val displayStores = snapshotStores.map { store ->
                        val productCount = (storeProductCounts[store.id] ?: 0)
                        val isPresyohan = store.is_standard_store
                        val typeTag = if (isPresyohan) "Presyohan" else if (store.is_public) "Public" else "Private"

                        DisplayStore(
                            id = store.id,
                            name = store.name,
                            subtitle = store.type ?: "General Store",
                            location = store.branch ?: "Main Branch",
                            typeTag = typeTag,
                            isPresyohan = isPresyohan,
                            itemCount = productCount,
                            displayId = store.display_id
                        )
                    }

                    if (tokens.isEmpty()) {
                        displayStores
                    } else {
                        val storeSearchIndexes = snapshotStores.associate { store ->
                            val catNames = snapshotCategories.filter { it.store_id == store.id }.map { it.name }
                            val storeProducts = snapshotBaseProducts.filter { it.storeId == store.id }
                            val contents = catNames + storeProducts.flatMap { listOfNotNull(it.name, it.description, it.unit) }
                            val prices = storeProducts.map { it.price }
                            
                            store.id to StoreSearchIndex(
                                storeDetails = listOfNotNull(store.name, store.branch, store.type),
                                contentStrings = contents,
                                productPrices = prices
                            )
                        }

                        displayStores.filter { store ->
                            val index = storeSearchIndexes[store.id] ?: return@filter false
                            tokens.all { token ->
                                index.storeDetails.any { isFuzzyMatch(token, it) } ||
                                index.contentStrings.any { isFuzzyMatch(token, it) } ||
                                index.productPrices.any { matchPrice(token, it) }
                            }
                        }
                    }
                }.sortedWith(
                    compareBy<DisplayStore> { it.typeTag == "Private" }
                        .thenBy { it.name.lowercase(Locale.getDefault()) }
                )

                storeAdapter.updateList(filteredStores)
                findViewById<View>(R.id.layoutSearchLoading).visibility = View.GONE
                rvCustomerStores.visibility = View.VISIBLE
                val emptyMessage = if (snapshotStores.isEmpty() && query.isEmpty()) {
                    "No stores yet."
                } else if (query.isEmpty()) {
                    "No stores found."
                } else {
                    "No stores found matching \"$query\""
                }
                toggleEmptyState(filteredStores.isEmpty(), emptyMessage)
            }
        }
    }

    private fun toggleEmptyState(isEmpty: Boolean, message: String) {
        if (isPricesTabActive && !isInternetPriceSearchMode && currentSearchQuery.isBlank()) {
            layoutEmptyState.visibility = View.GONE
            return
        }

        if (isEmpty) {
            layoutEmptyState.visibility = View.VISIBLE
            emptyStateMessage.text = message
            emptyStateMessage.setTextColor(android.graphics.Color.parseColor("#B3B3B3"))
            ivEmptyStateIcon.visibility = View.GONE
        } else {
            layoutEmptyState.visibility = View.GONE
        }
    }

    private fun showReusableDialog(
        title: String,
        message: String,
        positiveButtonText: String = "OK",
        positiveAction: (() -> Unit)? = null,
        negativeButtonText: String? = null,
        negativeAction: (() -> Unit)? = null
    ) {
        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = title,
            message = message,
            positiveButtonText = positiveButtonText,
            positiveAction = positiveAction,
            negativeButtonText = negativeButtonText,
            negativeAction = negativeAction
        )
    }

    private class SlashDrawable(private val baseDrawable: android.graphics.drawable.Drawable, private val strokeColor: Int, private val density: Float) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            strokeWidth = 4f * density
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        override fun draw(canvas: android.graphics.Canvas) {
            baseDrawable.bounds = bounds
            baseDrawable.draw(canvas)

            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val paddingX = w * 0.15f
            val paddingY = h * 0.15f
            canvas.drawLine(
                bounds.left + paddingX,
                bounds.top + paddingY,
                bounds.right - paddingX,
                bounds.bottom - paddingY,
                paint
            )
        }

        override fun setAlpha(alpha: Int) {
            baseDrawable.alpha = alpha
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            baseDrawable.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int {
            @Suppress("DEPRECATION")
            return baseDrawable.opacity
        }
    }

    // --- RECYCLERVIEW ADAPTERS ---

    // --- RECYCLERVIEW ADAPTERS ---

    sealed class SearchItem {
        data class DefaultHeader(
            val stores: List<StoreDetailRow>,
            val categories: List<CategoryDetailRow>,
            val products: List<ProductDetailRow>,
            val storeProductCounts: Map<String, Int>
        ) : SearchItem()
        data class Category(val category: DisplayCategory) : SearchItem()
        data class Product(val product: DisplayProduct) : SearchItem()
        data class InternetSearchCard(val query: String) : SearchItem()
        data class InternetProduct(val product: InternetSearchProduct) : SearchItem()
        data class LoadMorePrices(val isLoading: Boolean = false) : SearchItem()
        object BackToLocalCard : SearchItem()
    }

    private class StoresCarouselAdapter(
        private val stores: List<StoreDetailRow>,
        private val categories: List<CategoryDetailRow>,
        private val products: List<ProductDetailRow>,
        private val storeProductCounts: Map<String, Int>,
        private val isSingleStore: Boolean,
        private val onCategoryClick: (DisplayCategory) -> Unit,
        private val onStoreClick: (DisplayStore) -> Unit,
        private val onMoreClick: (StoreDetailRow) -> Unit
    ) : RecyclerView.Adapter<StoresCarouselAdapter.StoreCardViewHolder>() {

        class StoreCardViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvStoreNameBranch: TextView = view.findViewById(R.id.tvStoreNameBranch)
            val tvViewStore: TextView = view.findViewById(R.id.tvViewStore)
            val layoutCategoriesContainer: LinearLayout = view.findViewById(R.id.layoutCategoriesContainer)
            val btnMoreDropdown: View = view.findViewById(R.id.btnMoreDropdown)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StoreCardViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_customer_store_category_card, parent, false)
            return StoreCardViewHolder(view)
        }

        override fun onBindViewHolder(holder: StoreCardViewHolder, position: Int) {
            val store = stores[position]
            holder.tvStoreNameBranch.text = "${store.name} - ${store.branch ?: "Main Branch"}"
            
            val cardHeight = (360 * holder.view.resources.displayMetrics.density).toInt()
            val lp = holder.itemView.layoutParams ?: ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                cardHeight
            )
            val marginLp = lp as ViewGroup.MarginLayoutParams
            marginLp.height = cardHeight
            if (isSingleStore) {
                marginLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                marginLp.setMargins(
                    (12 * holder.view.resources.displayMetrics.density).toInt(),
                    (4 * holder.view.resources.displayMetrics.density).toInt(),
                    (12 * holder.view.resources.displayMetrics.density).toInt(),
                    (4 * holder.view.resources.displayMetrics.density).toInt()
                )
            } else {
                marginLp.width = (290 * holder.view.resources.displayMetrics.density).toInt()
                marginLp.setMargins(
                    (4 * holder.view.resources.displayMetrics.density).toInt(),
                    (4 * holder.view.resources.displayMetrics.density).toInt(),
                    (4 * holder.view.resources.displayMetrics.density).toInt(),
                    (4 * holder.view.resources.displayMetrics.density).toInt()
                )
            }
            holder.itemView.layoutParams = marginLp

            holder.tvViewStore.setOnClickListener {
                val displayStore = DisplayStore(
                    id = store.id,
                    name = store.name,
                    subtitle = store.type ?: "General Store",
                    location = store.branch ?: "Main Branch",
                    typeTag = if (store.is_standard_store) "Presyohan" else if (store.is_public) "Public" else "Private",
                    isPresyohan = store.is_standard_store,
                    itemCount = storeProductCounts[store.id] ?: 0,
                    displayId = store.display_id
                )
                onStoreClick(displayStore)
            }

            holder.btnMoreDropdown.setOnClickListener {
                onMoreClick(store)
            }

            holder.layoutCategoriesContainer.removeAllViews()
            val storeCategories = categories.filter { it.store_id == store.id }.shuffled()
            val displayedCategories = storeCategories.take(5)

            for (category in displayedCategories) {
                val rowView = LayoutInflater.from(holder.view.context).inflate(R.layout.item_customer_category_row, holder.layoutCategoriesContainer, false)
                val tvName = rowView.findViewById<TextView>(R.id.tvCategoryName)
                val tvCount = rowView.findViewById<TextView>(R.id.tvCategoryItemCount)

                tvName.text = category.name.uppercase(Locale.getDefault())
                val count = products.count { it.category_id == category.id }
                tvCount.text = "$count Items"

                rowView.setOnClickListener {
                    val displayCat = DisplayCategory(
                        categoryId = category.id,
                        categoryName = category.name,
                        storeId = store.id,
                        storeName = store.name,
                        storeLocation = store.branch ?: "Main Branch",
                        itemCount = count
                    )
                    onCategoryClick(displayCat)
                }

                holder.layoutCategoriesContainer.addView(rowView)
            }
        }

        override fun getItemCount(): Int = stores.size
    }

    private class CustomerSearchAdapter(
        private var items: List<SearchItem>,
        private val onCategoryClick: (DisplayCategory) -> Unit,
        private val onProductCategoryClick: (DisplayProduct) -> Unit,
        private val onStoreClick: (DisplayStore) -> Unit,
        private val onMoreClick: (StoreDetailRow) -> Unit,
        private val onViewAllClick: () -> Unit,
        private val onInternetSearchClick: (String) -> Unit,
        private val onLoadMoreClick: () -> Unit,
        private val onBackToLocalClick: () -> Unit,
        private val onSukiRequestClick: ((storeId: String, storeName: String) -> Unit)? = null,
        private val onProductClick: ((DisplayProduct) -> Unit)? = null,
        private val getStoreRelationship: ((String) -> String?)? = null,
        private val onInternetProductClick: ((InternetSearchProduct) -> Unit)? = null
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        var linkedStoreIds: Set<String> = emptySet()

        fun updateLinkedStores(storeIds: Set<String>) {
            linkedStoreIds = storeIds
            notifyDataSetChanged()
        }

        companion object {
            private const val TYPE_CATEGORY = 0
            private const val TYPE_PRODUCT = 1
            private const val TYPE_DEFAULT_HEADER = 2
            private const val TYPE_INTERNET_SEARCH = 3
            private const val TYPE_INTERNET_PRODUCT = 4
            private const val TYPE_LOAD_MORE = 5
            private const val TYPE_BACK_TO_LOCAL = 6
        }

        class BackToLocalViewHolder(val view: View) : RecyclerView.ViewHolder(view)

        class CategoryViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvCategoryName: TextView = view.findViewById(R.id.tvCategoryName)
            val tvCategoryStoreName: TextView = view.findViewById(R.id.tvCategoryStoreName)
            val tvCategoryLocation: TextView = view.findViewById(R.id.tvCategoryLocation)
            val tvCategoryItemCount: TextView = view.findViewById(R.id.tvCategoryItemCount)
        }

        class ProductViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvStoreNameBranch: TextView = view.findViewById(R.id.tvStoreNameBranch)
            val tvProductCategory: TextView = view.findViewById(R.id.tvProductCategory)
            val tvProductName: TextView = view.findViewById(R.id.tvProductName)
            val tvProductDescription: TextView = view.findViewById(R.id.tvProductDescription)
            val tvProductUnits: TextView = view.findViewById(R.id.tvProductUnits)
            val tvProductPrice: TextView = view.findViewById(R.id.tvProductPrice)
            val btnRequestSuki: TextView? = view.findViewById(R.id.btnRequestSuki)
        }

        class DefaultHeaderViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvViewAll: TextView = view.findViewById(R.id.tvViewAll)
            val rvStoresCarousel: RecyclerView = view.findViewById(R.id.rvStoresCarousel)
            val tvTotalItems: TextView = view.findViewById(R.id.tvTotalItems)
        }

        class InternetSearchCardViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvSearchHeader: TextView = view.findViewById(R.id.tvSearchHeader)
            val tvSearchSubtext: TextView = view.findViewById(R.id.tvSearchSubtext)
            val dividerLine: View = view.findViewById(R.id.dividerLine)
        }

        class InternetProductViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val tvSourceName: TextView = view.findViewById(R.id.tvSourceName)
            val tvProductName: TextView = view.findViewById(R.id.tvProductName)
            val tvProductDescription: TextView = view.findViewById(R.id.tvProductDescription)
            val tvProductUnits: TextView = view.findViewById(R.id.tvProductUnits)
            val tvProductPrice: TextView = view.findViewById(R.id.tvProductPrice)
        }

        class LoadMoreViewHolder(val view: View) : RecyclerView.ViewHolder(view) {
            val normalStateContainer: View = view.findViewById(R.id.normalStateContainer)
            val loadingStateContainer: View = view.findViewById(R.id.loadingStateContainer)
        }

        override fun getItemViewType(position: Int): Int {
            return when (items[position]) {
                is SearchItem.Category -> TYPE_CATEGORY
                is SearchItem.Product -> TYPE_PRODUCT
                is SearchItem.DefaultHeader -> TYPE_DEFAULT_HEADER
                is SearchItem.InternetSearchCard -> TYPE_INTERNET_SEARCH
                is SearchItem.InternetProduct -> TYPE_INTERNET_PRODUCT
                is SearchItem.LoadMorePrices -> TYPE_LOAD_MORE
                is SearchItem.BackToLocalCard -> TYPE_BACK_TO_LOCAL
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return when (viewType) {
                TYPE_DEFAULT_HEADER -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_customer_default_header, parent, false)
                    DefaultHeaderViewHolder(view)
                }
                TYPE_CATEGORY -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_customer_category, parent, false)
                    CategoryViewHolder(view)
                }
                TYPE_INTERNET_SEARCH -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_internet_search_card, parent, false)
                    InternetSearchCardViewHolder(view)
                }
                TYPE_INTERNET_PRODUCT -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_internet_product, parent, false)
                    InternetProductViewHolder(view)
                }
                TYPE_LOAD_MORE -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_load_more_prices, parent, false)
                    LoadMoreViewHolder(view)
                }
                TYPE_BACK_TO_LOCAL -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_back_to_local_stores, parent, false)
                    BackToLocalViewHolder(view)
                }
                else -> {
                    val view = LayoutInflater.from(parent.context).inflate(R.layout.item_customer_product, parent, false)
                    ProductViewHolder(view)
                }
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is SearchItem.DefaultHeader -> {
                    val headerHolder = holder as DefaultHeaderViewHolder
                    headerHolder.tvViewAll.setOnClickListener {
                        onViewAllClick()
                    }
                    headerHolder.tvTotalItems.text = "Total: ${item.products.size}"
                    
                    val context = headerHolder.view.context
                    val isSingle = item.stores.size == 1
                    headerHolder.rvStoresCarousel.layoutManager = LinearLayoutManager(
                        context,
                        if (isSingle) LinearLayoutManager.VERTICAL else LinearLayoutManager.HORIZONTAL,
                        false
                    )
                    headerHolder.rvStoresCarousel.adapter = StoresCarouselAdapter(
                        stores = item.stores,
                        categories = item.categories,
                        products = item.products,
                        storeProductCounts = item.storeProductCounts,
                        isSingleStore = isSingle,
                        onCategoryClick = onCategoryClick,
                        onStoreClick = onStoreClick,
                        onMoreClick = onMoreClick
                    )
                }
                is SearchItem.Category -> {
                    val catHolder = holder as CategoryViewHolder
                    val data = item.category
                    catHolder.tvCategoryName.text = data.categoryName.uppercase(Locale.getDefault())
                    catHolder.tvCategoryStoreName.text = data.storeName
                    catHolder.tvCategoryLocation.text = data.storeLocation
                    catHolder.tvCategoryItemCount.text = "${data.itemCount} Items"
                    catHolder.itemView.setOnClickListener {
                        onCategoryClick(data)
                    }
                }
                is SearchItem.Product -> {
                    val prodHolder = holder as ProductViewHolder
                    val data = item.product
                    prodHolder.tvStoreNameBranch.text = "${data.storeName} - ${data.storeLocation}"
                    prodHolder.tvProductCategory.text = data.categoryName.uppercase(Locale.getDefault())
                    prodHolder.tvProductName.text = data.name
                    prodHolder.tvProductDescription.text = data.description ?: ""
                    prodHolder.tvProductDescription.visibility = if (data.description.isNullOrBlank()) View.GONE else View.VISIBLE
                    prodHolder.tvProductUnits.text = data.unit ?: ""
                    prodHolder.tvProductUnits.visibility = if (data.unit.isNullOrBlank()) View.GONE else View.VISIBLE
                    prodHolder.tvProductPrice.text = String.format(Locale.US, "₱ %,.2f", data.price)
                    prodHolder.tvProductCategory.setOnClickListener {
                        onProductCategoryClick(data)
                    }
                    prodHolder.itemView.setOnClickListener {
                        onProductClick?.invoke(data)
                    }

                    val relationship = getStoreRelationship?.invoke(data.storeId)
                    if (relationship != null) {
                        prodHolder.btnRequestSuki?.visibility = View.VISIBLE
                        prodHolder.btnRequestSuki?.background = null
                        prodHolder.btnRequestSuki?.text = relationship
                        prodHolder.btnRequestSuki?.setTextColor(ContextCompat.getColor(prodHolder.view.context, R.color.presyo_teal))
                        prodHolder.btnRequestSuki?.setTypeface(null, android.graphics.Typeface.BOLD)
                    } else {
                        prodHolder.btnRequestSuki?.visibility = View.GONE
                    }
                }
                is SearchItem.InternetSearchCard -> {
                    val cardHolder = holder as InternetSearchCardViewHolder
                    if (item.query.isEmpty()) {
                        cardHolder.tvSearchSubtext.visibility = View.GONE
                    } else {
                        cardHolder.tvSearchSubtext.visibility = View.VISIBLE
                        cardHolder.tvSearchSubtext.text = "Search for '${item.query}' online"
                    }
                    cardHolder.dividerLine.visibility = if (position > 0) View.VISIBLE else View.GONE
                    
                    val params = cardHolder.itemView.layoutParams as ViewGroup.MarginLayoutParams
                    if (position == 0) {
                        params.topMargin = (12 * cardHolder.itemView.resources.displayMetrics.density).toInt()
                    } else {
                        params.topMargin = 0
                    }
                    cardHolder.itemView.layoutParams = params
                    
                    cardHolder.itemView.setOnClickListener {
                        onInternetSearchClick(item.query)
                    }
                }
                is SearchItem.InternetProduct -> {
                    val prodHolder = holder as InternetProductViewHolder
                    val data = item.product
                    prodHolder.tvSourceName.text = data.sourceName
                    prodHolder.tvProductName.text = data.itemName
                    prodHolder.tvProductDescription.text = data.description ?: ""
                    prodHolder.tvProductDescription.visibility = if (data.description.isNullOrBlank()) View.GONE else View.VISIBLE
                    prodHolder.tvProductUnits.text = data.unit ?: ""
                    prodHolder.tvProductUnits.visibility = if (data.unit.isNullOrBlank()) View.GONE else View.VISIBLE
                    prodHolder.tvProductPrice.text = String.format(Locale.US, "₱ %,.2f", data.price)
                    prodHolder.itemView.setOnClickListener {
                        onInternetProductClick?.invoke(data)
                    }
                }
                is SearchItem.LoadMorePrices -> {
                    val lmHolder = holder as LoadMoreViewHolder
                    if (item.isLoading) {
                        lmHolder.loadingStateContainer.visibility = View.VISIBLE
                        lmHolder.normalStateContainer.visibility = View.GONE
                    } else {
                        lmHolder.loadingStateContainer.visibility = View.GONE
                        lmHolder.normalStateContainer.visibility = View.VISIBLE
                        lmHolder.itemView.setOnClickListener {
                            onLoadMoreClick()
                        }
                    }
                }
                is SearchItem.BackToLocalCard -> {
                    val backHolder = holder as BackToLocalViewHolder
                    backHolder.itemView.setOnClickListener {
                        onBackToLocalClick()
                    }
                }
            }
        }

        override fun getItemCount(): Int = items.size

        fun updateList(newItems: List<SearchItem>) {
            items = newItems
            notifyDataSetChanged()
        }
    }

    private fun showStoreDetailsDialog(store: DisplayStore) {
        val dialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_store_details_customer, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Set Dialog Width to 90% of Screen
        val width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)

        val txtStoreName = view.findViewById<TextView>(R.id.dialogStoreName)
        val txtStoreBranch = view.findViewById<TextView>(R.id.dialogStoreBranch)
        val txtStoreCategory = view.findViewById<TextView>(R.id.dialogStoreCategory)
        val dialogStoreIcon = view.findViewById<ImageView>(R.id.dialogStoreIcon)

        txtStoreName.text = store.name
        txtStoreBranch.text = store.location
        txtStoreCategory.text = store.subtitle

        if (store.isPresyohan) {
            dialogStoreIcon.setImageResource(R.drawable.icon_presyohan)
            dialogStoreIcon.rotation = -45f
        } else {
            dialogStoreIcon.setImageResource(R.drawable.icon_store)
            dialogStoreIcon.rotation = 0f
        }

        val txtCategoriesCount = view.findViewById<TextView>(R.id.dialogCategoriesCount)
        val txtItemsCount = view.findViewById<TextView>(R.id.dialogItemsCount)
        val txtSukiCount = view.findViewById<TextView>(R.id.dialogSukiCount)
        val txtStoreId = view.findViewById<TextView>(R.id.dialogStoreId)
        val txtCreatedAt = view.findViewById<TextView>(R.id.dialogCreatedAt)
        val txtVisibilityStatus = view.findViewById<TextView>(R.id.dialogVisibilityStatus)

        // Set BACK button action
        val btnBack = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnBack)
        btnBack.setOnClickListener {
            dialog.dismiss()
        }

        // Set local info
        txtStoreId.text = store.displayId ?: store.id
        txtCategoriesCount.text = allCategories.count { it.store_id == store.id }.toString()
        txtItemsCount.text = store.itemCount.toString()

        val shimmerLayout = view.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.dialogShimmerLayout)
        val statsTable = view.findViewById<android.widget.TableLayout>(R.id.dialogStatsTable)

        shimmerLayout.startShimmer()
        shimmerLayout.visibility = android.view.View.VISIBLE
        statsTable.visibility = android.view.View.GONE

        lifecycleScope.launch {
            try {
                // Use RPC to bypass RLS and get actual suki count
                val sukiCount = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_store_suki_count",
                        kotlinx.serialization.json.buildJsonObject { put("p_store_id", kotlinx.serialization.json.JsonPrimitive(store.id)) }
                    ).decodeAs<Int>()
                } catch (e: Exception) {
                    0
                }
                txtSukiCount.text = sukiCount.toString()

                // Fetch store metadata (created_at, is_public)
                @Serializable
                data class StoreMeta(
                    val created_at: String? = null,
                    val is_public: Boolean = false
                )
                val metaRows = SupabaseProvider.client.postgrest["stores"].select {
                    filter { eq("id", store.id) }
                    limit(1)
                }.decodeList<StoreMeta>()

                val meta = metaRows.firstOrNull()
                if (meta != null) {
                    val rawDate = meta.created_at?.split("T")?.firstOrNull() ?: ""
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
                    txtCreatedAt.text = dateText
                    txtVisibilityStatus.text = if (meta.is_public) "Public" else "Private"
                }
            } catch (e: Exception) {
                Log.e("CustomerHomeActivity", "Failed to load store metadata", e)
            } finally {
                shimmerLayout.stopShimmer()
                shimmerLayout.visibility = android.view.View.GONE
                statsTable.visibility = android.view.View.VISIBLE
            }
        }

        dialog.show()
    }

    private fun showProductDetailModal(product: DisplayProduct) {
        val dialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_customer_product_detail, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)

        val tvCategory = view.findViewById<TextView>(R.id.tvModalCategory)
        val tvProductName = view.findViewById<TextView>(R.id.tvModalProductName)
        val tvDescription = view.findViewById<TextView>(R.id.tvModalDescription)
        val tvPrice = view.findViewById<TextView>(R.id.tvModalPrice)
        val tvUnit = view.findViewById<TextView>(R.id.tvModalUnit)
        val tvStoreName = view.findViewById<TextView>(R.id.tvModalStoreName)
        val tvStoreLocation = view.findViewById<TextView>(R.id.tvModalStoreLocation)
        val btnStoreAction = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnModalStoreAction)
        val btnCloseBottom = view.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.btnModalClose)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseDialog)

        tvCategory.text = product.categoryName.uppercase(Locale.getDefault())
        tvProductName.text = product.name
        if (product.description.isNullOrBlank()) {
            tvDescription.visibility = View.GONE
        } else {
            tvDescription.visibility = View.VISIBLE
            tvDescription.text = product.description
        }
        tvPrice.text = String.format(Locale.US, "₱ %,.2f", product.price)
        tvUnit.text = if (product.unit.isNullOrBlank()) "" else "/ ${product.unit}"
        tvStoreName.text = product.storeName
        tvStoreLocation.text = product.storeLocation

        val tvStoreRelationship = view.findViewById<TextView>(R.id.tvModalStoreRelationship)
        val relationship = getStoreRelationship(product.storeId)

        if (relationship != null) {
            tvStoreRelationship?.visibility = View.VISIBLE
            tvStoreRelationship?.text = "Relationship: $relationship"
        } else {
            tvStoreRelationship?.visibility = View.GONE
        }

        val isSukiOrYourStore = relationship != null
        btnStoreAction?.setBackgroundResource(R.drawable.button_round)

        if (isSukiOrYourStore) {
            btnStoreAction?.text = "View Store"
            androidx.core.view.ViewCompat.setBackgroundTintList(
                btnStoreAction!!,
                androidx.core.content.ContextCompat.getColorStateList(this, R.color.presyo_teal)
            )
            btnStoreAction?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this, StoreViewActivity::class.java).apply {
                    putExtra("STORE_ID", product.storeId)
                    putExtra("STORE_NAME", product.storeName)
                    putExtra("STORE_BRANCH", product.storeLocation)
                }
                startActivity(intent)
            }
        } else {
            androidx.core.view.ViewCompat.setBackgroundTintList(
                btnStoreAction!!,
                androidx.core.content.ContextCompat.getColorStateList(this, R.color.presyo_orange)
            )
            if (product.isPresyohan) {
                btnStoreAction?.text = "+ Add Store"
                btnStoreAction?.setOnClickListener {
                    dialog.dismiss()
                    handleAddPresyohanStore(product.storeId, product.storeName)
                }
            } else {
                btnStoreAction?.text = "Request Suki"
                btnStoreAction?.setOnClickListener {
                    dialog.dismiss()
                    handleSendSukiRequest(product.storeId, product.storeName)
                }
            }
        }

        btnCloseBottom?.setOnClickListener { dialog.dismiss() }
        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun getStoreRelationship(storeId: String): String? {
        val currentUserId = SupabaseProvider.client.auth.currentUserOrNull()?.id
        val store = allStores.find { it.id == storeId }
        if (store?.owner_id != null && currentUserId != null && store.owner_id == currentUserId) {
            return "Your Store"
        }
        val isSuki = searchAdapter.linkedStoreIds.contains(storeId) || allStores.any { it.id == storeId }
        if (isSuki) {
            return "Suki"
        }
        return null
    }

    private fun confirmRemoveStore(store: DisplayStore) {
        showReusableDialog(
            title = if (store.isPresyohan) "Remove Presyohan" else "Remove Suking Tindahan",
            message = if (store.isPresyohan) {
                "Are you sure you want to remove this presyohan from your list?\n\nYou will lose quick access to its reference price guides, but you can add it back anytime."
            } else {
                "Are you sure you want to remove this suking tindahan?\n\nYou will no longer be a suki to \"${store.name}\" and lose access to their prices."
            },
            positiveButtonText = "Remove",
            positiveAction = {
                performRemoveStore(store.id)
            },
            negativeButtonText = "Cancel",
            negativeAction = {
                // Do nothing
            }
        )
    }

    private fun performRemoveStore(storeId: String) {
        lifecycleScope.launch {
            try {
                val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
                if (userId != null) {
                    SupabaseProvider.client.postgrest["suki_relationships"].delete {
                        filter {
                            eq("user_id", userId)
                            eq("store_id", storeId)
                        }
                    }
                    Toast.makeText(this@CustomerHomeActivity, "Store removed successfully", Toast.LENGTH_SHORT).show()
                    loadCustomerData(showShimmer = false)
                }
            } catch (e: Exception) {
                Log.e("CustomerHomeActivity", "Failed to remove store", e)
                Toast.makeText(this@CustomerHomeActivity, "Failed to remove store", Toast.LENGTH_SHORT).show()
            }
        }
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
                } catch (e: Exception) {
                    notifDot.visibility = View.GONE
                }
            }
        } else if (notifDot != null) {
            notifDot.visibility = View.GONE
        }
    }

    private fun getFriendlySukiErrorMessage(e: Exception): String {
        val rawMsg = e.message ?: ""
        
        // If it's a Supabase JSON error, extract the "message" value
        val jsonMsgRegex = "\"message\"\\s*:\\s*\"([^\"]+)\"".toRegex()
        val match = jsonMsgRegex.find(rawMsg)
        val msg = if (match != null) match.groupValues[1] else rawMsg

        return when {
            msg.contains("Staff members cannot partner with their own stores", ignoreCase = true) -> {
                "Staff members cannot partner with their own stores."
            }
            msg.contains("already pending or active", ignoreCase = true) || msg.contains("suki_user_store_unique", ignoreCase = true) || msg.contains("unique constraint", ignoreCase = true) -> {
                "A partnership request for this store is already pending or active."
            }
            msg.contains("suki_relationships_user_id_fkey", ignoreCase = true) || msg.contains("foreign key constraint", ignoreCase = true) -> {
                "Your profile information is not yet complete. Please update your profile name first."
            }
            msg.contains("row-level security", ignoreCase = true) || msg.contains("rls", ignoreCase = true) -> {
                "Access denied. Please log out and sign in again."
            }
            msg.isNotBlank() && 
                    !msg.contains("RestException", ignoreCase = true) && 
                    !msg.contains("PostgrestException", ignoreCase = true) &&
                    !msg.contains("column", ignoreCase = true) &&
                    !msg.contains("relation", ignoreCase = true) &&
                    !msg.contains("does not exist", ignoreCase = true) &&
                    !msg.contains("syntax", ignoreCase = true) &&
                    !msg.contains("violates", ignoreCase = true) &&
                    !msg.contains("constraint", ignoreCase = true) &&
                    !msg.contains("null value", ignoreCase = true) -> {
                msg
            }
            else -> {
                "Unable to request Suki partnership. Please try again."
            }
        }
    }

    // Store Adapter
    class CustomerStoreAdapter(
        private var items: List<DisplayStore>,
        private val onStoreClick: (DisplayStore) -> Unit,
        private val onViewClick: (DisplayStore) -> Unit,
        private val onDeleteClick: (DisplayStore) -> Unit
    ) : RecyclerView.Adapter<CustomerStoreAdapter.ViewHolder>(), ISwipeAdapter {

        var swipedPosition: Int = -1
            private set

        class ViewHolder(val view: View) : RecyclerView.ViewHolder(view), ISwipeViewHolder {
            override val foregroundCardView: View = view.findViewById(R.id.foregroundCardView)
            override val backgroundActionCard: View = view.findViewById(R.id.backgroundActionCard)
            val tvStoreTypeTag: TextView = view.findViewById(R.id.tvStoreTypeTag)
            val storeIconContainer: FrameLayout = view.findViewById(R.id.storeIconContainer)
            val ivStoreIcon: ImageView = view.findViewById(R.id.ivStoreIcon)
            val tvStoreName: TextView = view.findViewById(R.id.tvStoreName)
            val tvStoreSubtitle: TextView = view.findViewById(R.id.tvStoreSubtitle)
            val tvStoreLocation: TextView = view.findViewById(R.id.tvStoreLocation)
            val tvStoreItemCount: TextView = view.findViewById(R.id.tvStoreItemCount)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_customer_store, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.tvStoreTypeTag.text = item.typeTag
            holder.tvStoreName.text = item.name
            holder.tvStoreSubtitle.text = item.subtitle
            holder.tvStoreLocation.text = item.location
            holder.tvStoreItemCount.text = "${item.itemCount} Items"

            if (item.isPresyohan) {
                holder.storeIconContainer.setBackgroundResource(R.drawable.bg_rounded_store_icon)
                holder.ivStoreIcon.setImageResource(R.drawable.icon_presyohan)
                holder.ivStoreIcon.rotation = -45f
                holder.ivStoreIcon.setPadding(0, 0, 0, 0)
            } else {
                holder.storeIconContainer.setBackgroundResource(R.drawable.bg_rounded_store_icon)
                holder.ivStoreIcon.setImageResource(R.drawable.icon_store)
                holder.ivStoreIcon.rotation = 0f
                val paddingPx = (10 * holder.view.resources.displayMetrics.density).toInt()
                holder.ivStoreIcon.setPadding(paddingPx, paddingPx, paddingPx, paddingPx)
            }

            // Handle swiped translation
            val isSwiped = position == swipedPosition
            val density = holder.view.resources.displayMetrics.density
            val fallbackWidth = 120f * density
            val actionWidth = if (holder.backgroundActionCard.width > 0) holder.backgroundActionCard.width.toFloat() else fallbackWidth
            holder.foregroundCardView.translationX = if (isSwiped) -actionWidth else 0f

            // Action Button setup
            holder.view.findViewById<View>(R.id.btnAction1).setOnClickListener {
                closeSwipedItem()
                onViewClick(item)
            }
            holder.view.findViewById<View>(R.id.btnAction2).setOnClickListener {
                closeSwipedItem()
                onDeleteClick(item)
            }

            // Tap Behavior on Card
            holder.foregroundCardView.setOnClickListener {
                if (isSwiped(position)) {
                    closeSwipedItem()
                } else {
                    if (swipedPosition != -1) {
                        closeSwipedItem()
                    } else {
                        onStoreClick(item)
                    }
                }
            }

            holder.foregroundCardView.setOnLongClickListener {
                onItemSwiped(position)
                true
            }
        }

        override fun getItemCount(): Int = items.size

        fun updateList(newItems: List<DisplayStore>) {
            items = newItems
            swipedPosition = -1
            notifyDataSetChanged()
        }

        override fun onItemSwiped(position: Int) {
            val previousSwiped = swipedPosition
            if (swipedPosition == position) return
            swipedPosition = position
            if (previousSwiped != -1) {
                notifyItemChanged(previousSwiped)
            }
            notifyItemChanged(swipedPosition)
        }

        override fun isSwiped(position: Int): Boolean {
            return swipedPosition == position
        }

        override fun closeSwipedItem() {
            if (swipedPosition != -1) {
                val prev = swipedPosition
                swipedPosition = -1
                notifyItemChanged(prev)
            }
        }
    }
}
