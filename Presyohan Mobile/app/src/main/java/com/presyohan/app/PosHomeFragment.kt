package com.presyohan.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil.load
import coil.transform.CircleCropTransformation
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PosHomeFragment : Fragment() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var resolvedUserRole: String = "employee"
    private var currentUserId: String = ""

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var layoutHomeRootContainer: ViewGroup
    private lateinit var tvHomeRolePill: TextView
    private lateinit var cardOfflineSyncBanner: View
    private lateinit var tvOfflineSyncBannerText: TextView
    private lateinit var btnSyncOfflineNow: TextView

    private lateinit var cardHeroSales: View
    private lateinit var layoutHeroExpandable: View
    private lateinit var btnToggleHeroExpand: View
    private lateinit var tvHeroToggleLabel: TextView
    private lateinit var ivHeroToggleArrow: ImageView
    private var isHeroExpanded: Boolean = false

    private lateinit var tvPosStoreNameBranch: TextView
    private lateinit var tvTodaySalesAmount: TextView
    private lateinit var tvSalesLabel: TextView
    private lateinit var tvSalesSubtitle: TextView
    private lateinit var tvSalesMixSummary: TextView
    private lateinit var layoutNetProfitRow: View
    private lateinit var tvTodayNetProfit: TextView
    private lateinit var tvHeroExpensesToday: TextView

    private lateinit var posSalesBarChart: PosSalesBarChartView
    private lateinit var tvHomeSelectedBarSummary: TextView

    private lateinit var cardActiveBasket: View
    private lateinit var tvActiveBasketTitle: TextView
    private lateinit var tvActiveBasketTotal: TextView
    private lateinit var btnHoldActiveBasket: AppCompatButton
    private lateinit var btnCheckoutActiveBasket: AppCompatButton

    private lateinit var tvStoreProductsBrief: TextView
    private lateinit var tvHomeLowStockPill: TextView

    private lateinit var cardMemberSales: View
    private lateinit var tvMemberSalesCountBadge: TextView
    private lateinit var llMemberSalesContainer: LinearLayout

    private lateinit var tvPendingOrdersHeader: TextView
    private lateinit var rvPendingOrders: RecyclerView
    private lateinit var layoutPendingEmpty: View
    private lateinit var pendingAdapter: PosPendingOrdersAdapter

    private lateinit var cardTopProducts: View
    private lateinit var llTopProductsContainer: LinearLayout

    private val cartListener: (String) -> Unit = { changedStoreId ->
        if (changedStoreId == storeId && isAdded) {
            activity?.runOnUiThread { updateActiveBasketCard() }
        }
    }

    companion object {
        fun newInstance(storeId: String?, storeName: String?, branchName: String?): PosHomeFragment {
            return PosHomeFragment().apply {
                arguments = Bundle().apply {
                    putString("storeId", storeId ?: "")
                    putString("storeName", storeName ?: "Store")
                    putString("branchName", branchName)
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
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_pos_home, container, false)
        initViews(view)
        refreshDashboard()
        return view
    }

    override fun onStart() {
        super.onStart()
        PosCartManager.addListener(cartListener)
        updateActiveBasketCard()
        updateOfflineSyncBanner()
    }

    override fun onStop() {
        super.onStop()
        PosCartManager.removeListener(cartListener)
    }

    private fun initViews(view: View) {
        currentUserId = SupabaseProvider.client.auth.currentUserOrNull()?.id.orEmpty()
        resolvedUserRole = (activity as? PosHomeActivity)?.userRole ?: "employee"

        swipeRefresh = view.findViewById(R.id.swipeRefreshPosHome)
        layoutHomeRootContainer = view.findViewById(R.id.layoutHomeRootContainer)
        tvHomeRolePill = view.findViewById(R.id.tvHomeRolePill)
        cardOfflineSyncBanner = view.findViewById(R.id.cardOfflineSyncBanner)
        tvOfflineSyncBannerText = view.findViewById(R.id.tvOfflineSyncBannerText)
        btnSyncOfflineNow = view.findViewById(R.id.btnSyncOfflineNow)

        cardHeroSales = view.findViewById(R.id.cardHeroSales)
        layoutHeroExpandable = view.findViewById(R.id.layoutHeroExpandable)
        btnToggleHeroExpand = view.findViewById(R.id.btnToggleHeroExpand)
        tvHeroToggleLabel = view.findViewById(R.id.tvHeroToggleLabel)
        ivHeroToggleArrow = view.findViewById(R.id.ivHeroToggleArrow)

        tvPosStoreNameBranch = view.findViewById(R.id.tvPosStoreNameBranch)
        tvTodaySalesAmount = view.findViewById(R.id.tvTodaySalesAmount)
        tvSalesLabel = view.findViewById(R.id.tvSalesLabel)
        tvSalesSubtitle = view.findViewById(R.id.tvSalesSubtitle)
        tvSalesMixSummary = view.findViewById(R.id.tvSalesMixSummary)
        layoutNetProfitRow = view.findViewById(R.id.layoutNetProfitRow)
        tvTodayNetProfit = view.findViewById(R.id.tvTodayNetProfit)
        tvHeroExpensesToday = view.findViewById(R.id.tvHeroExpensesToday)

        posSalesBarChart = view.findViewById(R.id.posSalesBarChart)
        tvHomeSelectedBarSummary = view.findViewById(R.id.tvHomeSelectedBarSummary)
        posSalesBarChart.onBucketSelected = { bucket ->
            tvHomeSelectedBarSummary.text = posSalesBarChart.formatBucketSummary(bucket)
        }

        cardActiveBasket = view.findViewById(R.id.cardActiveBasket)
        tvActiveBasketTitle = view.findViewById(R.id.tvActiveBasketTitle)
        tvActiveBasketTotal = view.findViewById(R.id.tvActiveBasketTotal)
        btnHoldActiveBasket = view.findViewById(R.id.btnHoldActiveBasket)
        btnCheckoutActiveBasket = view.findViewById(R.id.btnCheckoutActiveBasket)

        tvStoreProductsBrief = view.findViewById(R.id.tvStoreProductsBrief)
        tvHomeLowStockPill = view.findViewById(R.id.tvHomeLowStockPill)

        cardMemberSales = view.findViewById(R.id.cardMemberSales)
        tvMemberSalesCountBadge = view.findViewById(R.id.tvMemberSalesCountBadge)
        llMemberSalesContainer = view.findViewById(R.id.llMemberSalesContainer)

        tvPendingOrdersHeader = view.findViewById(R.id.tvPendingOrdersHeader)
        rvPendingOrders = view.findViewById(R.id.rvPendingOrders)
        layoutPendingEmpty = view.findViewById(R.id.layoutPendingEmpty)

        cardTopProducts = view.findViewById(R.id.cardTopProducts)
        llTopProductsContainer = view.findViewById(R.id.llTopProductsContainer)

        tvHomeRolePill.text = PosRepository.formatRoleDisplay(resolvedUserRole)
        tvSalesLabel.text = if (resolvedUserRole == "owner") "Store Sales Today" else "Your Sales Today"

        val branchLabel = if (!branchName.isNullOrBlank()) branchName else "Main Branch"
        val fullStoreHeader = "$storeName | $branchLabel"
        val styledStore = SpannableString(fullStoreHeader).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, storeName.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.NORMAL), storeName.length, fullStoreHeader.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tvPosStoreNameBranch.text = styledStore

        val dateFormatter = SimpleDateFormat("MMMM d, yyyy", Locale.US)
        tvSalesSubtitle.text = dateFormatter.format(Date())

        val prefs = requireContext().getSharedPreferences("presyo_pos_ui", Context.MODE_PRIVATE)
        isHeroExpanded = prefs.getBoolean("pos_hero_expanded", false)
        applyHeroExpandedState(animate = false)

        val toggleClickListener = View.OnClickListener {
            isHeroExpanded = !isHeroExpanded
            prefs.edit().putBoolean("pos_hero_expanded", isHeroExpanded).apply()
            applyHeroExpandedState(animate = true)
        }
        cardHeroSales.setOnClickListener(toggleClickListener)
        btnToggleHeroExpand.setOnClickListener(toggleClickListener)

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { refreshDashboard() }

        view.findViewById<View>(R.id.btnBackToStores).setOnClickListener {
            (activity as? PosHomeActivity)?.navigateBackToStores()
        }

        view.findViewById<View>(R.id.btnNewOrder).setOnClickListener {
            val activeLines = PosCartManager.getLines(requireContext(), storeId)
            if (activeLines.isNotEmpty()) {
                openActiveBasketCheckout()
            } else {
                (activity as? PosHomeActivity)?.switchToTab("items")
            }
        }

        view.findViewById<View>(R.id.btnViewStoreProducts).setOnClickListener {
            (activity as? PosHomeActivity)?.switchToTab("items")
        }

        view.findViewById<View>(R.id.btnViewAllPending).setOnClickListener {
            (activity as? PosHomeActivity)?.switchToTab("transactions")
        }

        btnHoldActiveBasket.setOnClickListener { holdActiveBasket() }
        btnCheckoutActiveBasket.setOnClickListener { openActiveBasketCheckout() }

        cardOfflineSyncBanner.setOnClickListener { syncOfflineNow() }

        rvPendingOrders.layoutManager = LinearLayoutManager(requireContext())
        pendingAdapter = PosPendingOrdersAdapter(
            items = emptyList(),
            canDeleteOrder = { order ->
                resolvedUserRole == "owner" ||
                    resolvedUserRole == "manager" ||
                    (currentUserId.isNotBlank() && order.cashierUserId == currentUserId)
            },
            onCheckoutClick = { pendingOrder ->
                val lines = pendingOrder.items.map {
                    PosCartLine(
                        productId = it.productId,
                        productName = it.productName,
                        unit = it.unit,
                        unitPrice = it.unitPrice,
                        quantity = it.quantity
                    )
                }
                PosCheckoutDialogHelper.showCheckoutDialog(
                    context = requireContext(),
                    scope = viewLifecycleOwner.lifecycleScope,
                    storeId = storeId,
                    storeName = storeName,
                    branchName = branchName,
                    initialItems = lines,
                    pendingOrderId = pendingOrder.id,
                    pendingOrderNumber = pendingOrder.orderNumber,
                    prefillCustomerName = pendingOrder.customerName,
                    clearCartOnComplete = false,
                    inventoryEnabled = (activity as? PosHomeActivity)?.isInventoryTrackingEnabled ?: false,
                    onOrderCompleted = {
                        refreshDashboard()
                    }
                )
            },
            onDeleteClick = { pendingOrder ->
                confirmDeletePendingOrder(pendingOrder)
            }
        )
        rvPendingOrders.adapter = pendingAdapter

        updateActiveBasketCard()
        updateOfflineSyncBanner()
    }

    fun refreshDashboard() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            val summaryRes = PosRepository.fetchDashboardSummary(storeId)
            val pendingRes = PosRepository.fetchPendingOrders(storeId)
            if (!isAdded) return@launch
            swipeRefresh.isRefreshing = false

            summaryRes.getOrNull()?.let { summary ->
                if (summary.activeStoreMode.equals("standard", ignoreCase = true)) {
                    (activity as? PosHomeActivity)?.openStandardHomeView()
                    return@launch
                }
                (activity as? PosHomeActivity)?.updateResolvedRole(summary.userRole)
                (activity as? PosHomeActivity)?.updateInventoryTrackingEnabled(summary.inventoryTrackingEnabled)
                bindSummary(summary)
            }

            val pendingOrders = pendingRes.getOrDefault(emptyList())
            tvPendingOrdersHeader.text = "Pending Orders (${pendingOrders.size})"
            pendingAdapter.updateData(pendingOrders)
            layoutPendingEmpty.visibility = if (pendingOrders.isEmpty()) View.VISIBLE else View.GONE

            updateActiveBasketCard()
            updateOfflineSyncBanner()
        }
    }

    private fun bindSummary(summary: PosDashboardSummary) {
        val isOwner = summary.userRole.equals("owner", ignoreCase = true)
        resolvedUserRole = summary.userRole.lowercase(Locale.US).trim()
        tvHomeRolePill.text = PosRepository.formatRoleDisplay(resolvedUserRole)
        tvSalesLabel.text = if (isOwner) "Store Sales Today" else "Your Sales Today"

        val offlineOrders = PosOfflineQueue.getForStore(requireContext(), storeId)
        val offlineTodayTotal = offlineOrders
            .filter { PosRepository.isSameLocalDay(it.createdAtIso) }
            .sumOf { it.totalAmount }

        val displayGross = summary.todayGrossSales + offlineTodayTotal
        tvTodaySalesAmount.text = PosRepository.formatPeso(displayGross)

        val dateFormatter = SimpleDateFormat("MMMM d, yyyy", Locale.US)
        val totalOrders = summary.todayOrderCount + offlineOrders.count { PosRepository.isSameLocalDay(it.createdAtIso) }
        val dateText = dateFormatter.format(Date())
        tvSalesSubtitle.text = if (totalOrders > 0) {
            "$dateText  ($totalOrders ${if (totalOrders == 1) "order" else "orders"})"
        } else {
            dateText
        }

        tvSalesMixSummary.text =
            "Cash: ${PosRepository.formatPeso(summary.todayCashSales)}  |  " +
                "GCash: ${PosRepository.formatPeso(summary.todayGcashSales)}  |  " +
                "Utang: ${PosRepository.formatPeso(summary.todayUtangSales)}"

        // Store Net Profit & Expenses Today: strictly OWNER ONLY (hidden from Manager & Sales Staff)
        if (isOwner && summary.canViewFinancials && summary.todayNetProfit != null) {
            layoutNetProfitRow.visibility = View.VISIBLE
            val netWithOffline = summary.todayNetProfit + offlineTodayTotal
            tvTodayNetProfit.text = PosRepository.formatPeso(netWithOffline)
            tvTodayNetProfit.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (netWithOffline >= 0) R.color.presyo_teal else R.color.presyo_orange
                )
            )
            tvHeroExpensesToday.text = PosRepository.formatPeso(summary.todayExpenses ?: 0.0)
        } else {
            layoutNetProfitRow.visibility = View.GONE
        }

        // Inventory brief & low-stock badge (Clean product count only when Inventory is OFF)
        val invOn = summary.inventoryTrackingEnabled
        tvStoreProductsBrief.text = if (summary.totalProductCount > 0) {
            if (invOn) {
                String.format(
                    Locale.US,
                    "%d products  |  %,d stocks",
                    summary.totalProductCount,
                    summary.totalStockUnits
                )
            } else {
                val prodWord = if (summary.totalProductCount == 1) "product" else "products"
                "${summary.totalProductCount} $prodWord"
            }
        } else {
            "View products"
        }
        if (invOn && summary.lowStockCount > 0) {
            tvHomeLowStockPill.visibility = View.VISIBLE
            tvHomeLowStockPill.text = "${summary.lowStockCount} Low"
        } else {
            tvHomeLowStockPill.visibility = View.GONE
        }

        val buckets = if (summary.threeHourSales.size == 8) {
            summary.threeHourSales
        } else {
            PosRepository.buildThreeHourBucketsFromHourly(summary.hourlySales)
        }
        posSalesBarChart.setBuckets(buckets, autoSelectPeak = true)

        renderMemberSales(summary.memberSales, isOwner)
        renderTopProducts(summary.topProducts)
    }

    private fun applyHeroExpandedState(animate: Boolean) {
        if (animate && ::layoutHomeRootContainer.isInitialized) {
            TransitionManager.beginDelayedTransition(
                layoutHomeRootContainer,
                ChangeBounds().apply { duration = 200L }
            )
        }
        layoutHeroExpandable.visibility = if (isHeroExpanded) View.VISIBLE else View.GONE
        tvHeroToggleLabel.text = if (isHeroExpanded) "Hide details" else "Show chart & details"
        val targetRotation = if (isHeroExpanded) 270f else 90f
        if (animate) {
            ivHeroToggleArrow.animate().rotation(targetRotation).setDuration(200).start()
        } else {
            ivHeroToggleArrow.rotation = targetRotation
        }
    }

    private fun renderMemberSales(memberSales: List<PosMemberSaleStat>, isOwner: Boolean) {
        llMemberSalesContainer.removeAllViews()
        if (!isOwner || memberSales.isEmpty()) {
            cardMemberSales.visibility = View.GONE
            return
        }
        cardMemberSales.visibility = View.VISIBLE
        tvMemberSalesCountBadge.text = "${memberSales.size} ${if (memberSales.size == 1) "member" else "members"}"
        val dp = resources.displayMetrics.density

        memberSales.forEachIndexed { idx, stat ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (7 * dp).toInt(), 0, (7 * dp).toInt())
            }

            val avatarSize = (34 * dp).toInt()
            val ivAvatar = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
                    marginEnd = (10 * dp).toInt()
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.bg_pos_avatar_circle)
                val photoUrl = stat.avatarUrl?.takeIf { it.isNotBlank() }
                load(photoUrl ?: R.drawable.avatar_default) {
                    placeholder(R.drawable.avatar_default)
                    error(R.drawable.avatar_default)
                    fallback(R.drawable.avatar_default)
                    transformations(CircleCropTransformation())
                }
            }

            val leftCol = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvName = TextView(requireContext()).apply {
                text = stat.name
                setTextColor(Color.parseColor("#023047"))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
            }

            val orderWord = if (stat.orderCount == 1) "order" else "orders"
            val tvMeta = TextView(requireContext()).apply {
                text = "${PosRepository.formatRoleDisplay(stat.role)}  |  ${stat.orderCount} $orderWord"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11.5f
            }
            leftCol.addView(tvName)
            leftCol.addView(tvMeta)

            val tvAmount = TextView(requireContext()).apply {
                text = PosRepository.formatPeso(stat.totalSales)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_orange))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }

            row.addView(ivAvatar)
            row.addView(leftCol)
            row.addView(tvAmount)
            llMemberSalesContainer.addView(row)

            if (idx < memberSales.lastIndex) {
                val divider = View(requireContext()).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1 * dp).toInt()
                    )
                    setBackgroundColor(Color.parseColor("#F1F5F9"))
                }
                llMemberSalesContainer.addView(divider)
            }
        }
    }

    private fun renderTopProducts(topProducts: List<PosTopProductStat>) {
        llTopProductsContainer.removeAllViews()
        if (topProducts.isEmpty()) {
            cardTopProducts.visibility = View.GONE
            return
        }
        cardTopProducts.visibility = View.VISIBLE
        val dp = resources.displayMetrics.density

        topProducts.forEachIndexed { index, item ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (5 * dp).toInt(), 0, (5 * dp).toInt())
            }

            val tvRank = TextView(requireContext()).apply {
                text = "${index + 1}."
                setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_teal))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams((22 * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val tvName = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                val unitPart = if (item.unit.isNotBlank()) " (${item.unit})" else ""
                text = "${item.productName}$unitPart"
                setTextColor(Color.parseColor("#023047"))
                textSize = 13f
                maxLines = 1
            }

            val tvStats = TextView(requireContext()).apply {
                text = "${item.quantitySold} sold  |  ${PosRepository.formatPeso(item.revenue)}"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
            }

            row.addView(tvRank)
            row.addView(tvName)
            row.addView(tvStats)
            llTopProductsContainer.addView(row)
        }
    }

    private fun updateActiveBasketCard() {
        if (!isAdded || !::cardActiveBasket.isInitialized) return
        val count = PosCartManager.getItemCount(requireContext(), storeId)
        val total = PosCartManager.getTotal(requireContext(), storeId)
        if (count > 0) {
            cardActiveBasket.visibility = View.VISIBLE
            tvActiveBasketTitle.text = "Active Counter Basket ($count ${if (count == 1) "item" else "items"})"
            tvActiveBasketTotal.text = PosRepository.formatPeso(total)
        } else {
            cardActiveBasket.visibility = View.GONE
        }
    }

    private fun updateOfflineSyncBanner() {
        if (!isAdded || !::cardOfflineSyncBanner.isInitialized) return
        val count = PosOfflineQueue.getCountForStore(requireContext(), storeId)
        if (count > 0) {
            cardOfflineSyncBanner.visibility = View.VISIBLE
            tvOfflineSyncBannerText.text =
                "$count offline ${if (count == 1) "order" else "orders"} waiting to sync"
        } else {
            cardOfflineSyncBanner.visibility = View.GONE
        }
    }

    private fun syncOfflineNow() {
        btnSyncOfflineNow.text = "Syncing..."
        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosRepository.syncOfflineQueue(requireContext(), storeId)
            if (!isAdded) return@launch
            btnSyncOfflineNow.text = "Sync Now"
            when {
                res.syncedCount > 0 && res.failedCount == 0 ->
                    Toast.makeText(
                        requireContext(),
                        "Synced ${res.syncedCount} ${if (res.syncedCount == 1) "order" else "orders"}.",
                        Toast.LENGTH_SHORT
                    ).show()
                res.syncedCount > 0 ->
                    Toast.makeText(
                        requireContext(),
                        "Synced ${res.syncedCount}. ${res.failedCount} still pending.",
                        Toast.LENGTH_SHORT
                    ).show()
                else ->
                    Toast.makeText(
                        requireContext(),
                        "No internet. Saved offline.",
                        Toast.LENGTH_SHORT
                    ).show()
            }
            refreshDashboard()
        }
    }

    private fun holdActiveBasket() {
        val lines = PosCartManager.getLines(requireContext(), storeId)
        if (lines.isEmpty()) return
        btnHoldActiveBasket.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val res = PosRepository.holdPendingOrder(storeId, items = lines)
            if (!isAdded) return@launch
            btnHoldActiveBasket.isEnabled = true
            if (res.isSuccess) {
                PosCartManager.clear(requireContext(), storeId)
                Toast.makeText(requireContext(), "Order saved to pending.", Toast.LENGTH_SHORT).show()
                refreshDashboard()
            } else {
                Toast.makeText(
                    requireContext(),
                    UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not hold order."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun openActiveBasketCheckout() {
        val lines = PosCartManager.getLines(requireContext(), storeId)
        if (lines.isEmpty()) return
        PosCheckoutDialogHelper.showCheckoutDialog(
            context = requireContext(),
            scope = viewLifecycleOwner.lifecycleScope,
            storeId = storeId,
            storeName = storeName,
            branchName = branchName,
            initialItems = lines,
            clearCartOnComplete = true,
            inventoryEnabled = (activity as? PosHomeActivity)?.isInventoryTrackingEnabled ?: false,
            onOrderCompleted = {
                refreshDashboard()
            }
        )
    }

    private fun confirmDeletePendingOrder(order: PosOrderRecord) {
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Delete Pending Order",
            message = "Remove held order ${order.orderNumber} (${PosRepository.formatPeso(order.totalAmount)}) from the pending queue?",
            positiveButtonText = "Delete",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = PosRepository.deletePendingOrder(order.id)
                    if (!isAdded) return@launch
                    if (res.isSuccess) {
                        Toast.makeText(
                            requireContext(),
                            "Pending order removed.",
                            Toast.LENGTH_SHORT
                        ).show()
                        refreshDashboard()
                    } else {
                        Toast.makeText(
                            requireContext(),
                            UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not remove order."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }
}
