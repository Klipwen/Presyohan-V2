package com.presyohan.app

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.facebook.shimmer.ShimmerFrameLayout
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Locale

class SubscriptionStatusActivity : AppCompatActivity() {

    private lateinit var btnBack: ImageView
    private lateinit var tvActiveTierName: TextView
    private lateinit var tvBillingEmail: TextView
    private lateinit var tvActiveTierBadge: TextView
    private lateinit var imgActiveTierIcon: ImageView

    // Status Pill & Expired Alert
    private lateinit var layoutActiveStatusPill: LinearLayout
    private lateinit var imgActiveStatusIcon: ImageView
    private lateinit var tvActiveSubscriptionStatus: TextView
    private lateinit var layoutExpiredNoticeBox: LinearLayout
    private lateinit var tvExpiredNoticeMessage: TextView

    // Active Card Action Buttons
    private lateinit var layoutActiveCardActions: LinearLayout
    private lateinit var btnActiveUpgradeAction: AppCompatButton
    private lateinit var btnActiveCancelAction: AppCompatButton

    // Capacity Stats
    private lateinit var tvStatStoresVal: TextView
    private lateinit var progressStores: ProgressBar
    private lateinit var tvStatItemsVal: TextView
    private lateinit var progressItems: ProgressBar
    private lateinit var tvStatMembersVal: TextView
    private lateinit var progressMembers: ProgressBar
    private lateinit var tvStatAiVal: TextView
    private lateinit var progressAi: ProgressBar
    private lateinit var tvStatPhotoVal: TextView
    private lateinit var progressPhoto: ProgressBar
    private lateinit var tvStatSearchVal: TextView
    private lateinit var progressSearch: ProgressBar

    // Dynamic Plan Cards Container
    private lateinit var layoutPlanCardsContainer: LinearLayout
    private lateinit var loadingOverlay: View
    private lateinit var shimmerContainer: ShimmerFrameLayout
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var scrollViewContent: NestedScrollView

    private var currentDetails: UserSubscriptionDetails = SubscriptionManager.calculateSubscriptionDetails("free", null)
    private var livePlayOffers: Map<String, GooglePlayBillingManager.LivePlayOffer> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_subscription_status)
        loadingOverlay = LoadingOverlayHelper.attach(this)

        btnBack = findViewById(R.id.btnBack)
        tvActiveTierName = findViewById(R.id.tvActiveTierName)
        tvBillingEmail = findViewById(R.id.tvBillingEmail)
        tvActiveTierBadge = findViewById(R.id.tvActiveTierBadge)
        imgActiveTierIcon = findViewById(R.id.imgActiveTierIcon)

        layoutActiveStatusPill = findViewById(R.id.layoutActiveStatusPill)
        imgActiveStatusIcon = findViewById(R.id.imgActiveStatusIcon)
        tvActiveSubscriptionStatus = findViewById(R.id.tvActiveSubscriptionStatus)
        layoutExpiredNoticeBox = findViewById(R.id.layoutExpiredNoticeBox)
        tvExpiredNoticeMessage = findViewById(R.id.tvExpiredNoticeMessage)

        layoutActiveCardActions = findViewById(R.id.layoutActiveCardActions)
        btnActiveUpgradeAction = findViewById(R.id.btnActiveUpgradeAction)
        btnActiveCancelAction = findViewById(R.id.btnActiveCancelAction)

        tvStatStoresVal = findViewById(R.id.tvStatStoresVal)
        progressStores = findViewById(R.id.progressStores)
        tvStatItemsVal = findViewById(R.id.tvStatItemsVal)
        progressItems = findViewById(R.id.progressItems)
        tvStatMembersVal = findViewById(R.id.tvStatMembersVal)
        progressMembers = findViewById(R.id.progressMembers)
        tvStatAiVal = findViewById(R.id.tvStatAiVal)
        progressAi = findViewById(R.id.progressAi)
        tvStatPhotoVal = findViewById(R.id.tvStatPhotoVal)
        progressPhoto = findViewById(R.id.progressPhoto)
        tvStatSearchVal = findViewById(R.id.tvStatSearchVal)
        progressSearch = findViewById(R.id.progressSearch)

        layoutPlanCardsContainer = findViewById(R.id.layoutPlanCardsContainer)
        shimmerContainer = findViewById(R.id.shimmerContainer)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        scrollViewContent = findViewById(R.id.scrollViewContent)

        swipeRefreshLayout.setColorSchemeResources(R.color.presyo_orange)
        swipeRefreshLayout.setOnRefreshListener {
            loadSubscriptionData(showShimmer = false)
        }

        btnBack.setOnClickListener {
            finish()
        }

        loadSubscriptionData(showShimmer = true)
    }

    override fun onResume() {
        super.onResume()
        loadSubscriptionData(showShimmer = false)
    }

    private fun loadSubscriptionData(showShimmer: Boolean = true) {
        val quickEmail = SupabaseProvider.client.auth.currentUserOrNull()?.email
            ?: SupabaseProvider.client.auth.currentSessionOrNull()?.user?.email
        if (!quickEmail.isNullOrBlank()) {
            tvBillingEmail.text = "Account: $quickEmail"
        }

        if (showShimmer) {
            shimmerContainer.visibility = View.VISIBLE
            shimmerContainer.startShimmer()
            scrollViewContent.visibility = View.GONE
        }

        lifecycleScope.launch {
            try {
                try {
                    SupabaseAuthService.refreshSessionIfExpired()
                } catch (_: Exception) {}

                val resolvedEmail = SupabaseProvider.client.auth.currentUserOrNull()?.email
                    ?: SupabaseProvider.client.auth.currentSessionOrNull()?.user?.email
                    ?: SupabaseAuthService.getUserProfile()?.email
                tvBillingEmail.text = "Account: ${resolvedEmail?.takeIf { it.isNotBlank() } ?: "Signed-in Account"}"

                SubscriptionManager.fetchLiveTierConfigs(this@SubscriptionStatusActivity)
                currentDetails = SubscriptionManager.fetchUserSubscriptionDetails(this@SubscriptionStatusActivity)

                if (SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING) {
                    livePlayOffers = runCatching {
                        GooglePlayBillingManager.queryLiveOffers(this@SubscriptionStatusActivity, isYearly = false)
                    }.getOrDefault(emptyMap())
                }

                applyDetailsToUi(currentDetails)
                fetchLiveCapacityUsage(currentDetails.tierInfo)
            } catch (e: Exception) {
                e.printStackTrace()
                currentDetails = SubscriptionManager.getCachedSubscriptionDetails(this@SubscriptionStatusActivity)
                applyDetailsToUi(currentDetails)
            } finally {
                swipeRefreshLayout.isRefreshing = false
                if (showShimmer) {
                    shimmerContainer.stopShimmer()
                    shimmerContainer.visibility = View.GONE
                    scrollViewContent.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun tierRank(tierId: String): Int = when (tierId.lowercase(Locale.US)) {
        "pro" -> 1
        "vip" -> 2
        "vip_multi" -> 3
        "vip_chain" -> 4
        else -> 0
    }

    private fun applyDetailsToUi(details: UserSubscriptionDetails) {
        val tier = details.tierInfo
        tvActiveTierName.text = tier.name

        val layoutActiveHeader = findViewById<View>(R.id.layoutActiveHeader)
        val params = layoutActiveHeader.layoutParams as? LinearLayout.LayoutParams

        // 1. Active Subscription Status Pill
        tvActiveSubscriptionStatus.text = details.statusText

        when (details.statusType) {
            SubscriptionStatusType.TIME_BOUND_TRIAL -> {
                layoutActiveStatusPill.setBackgroundResource(R.drawable.bg_subscription_status_pill_orange)
                imgActiveStatusIcon.visibility = View.VISIBLE
                imgActiveStatusIcon.setImageResource(R.drawable.ic_calendar_clock)
                imgActiveStatusIcon.setColorFilter(ContextCompat.getColor(this, R.color.presyo_orange))
                tvActiveSubscriptionStatus.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))
                layoutExpiredNoticeBox.visibility = View.GONE
            }
            SubscriptionStatusType.AUTO_RENEW -> {
                layoutActiveStatusPill.setBackgroundResource(R.drawable.bg_subscription_status_pill_teal)
                imgActiveStatusIcon.visibility = View.GONE
                tvActiveSubscriptionStatus.setTextColor(Color.parseColor("#0E7490"))
                layoutExpiredNoticeBox.visibility = View.GONE
            }
            SubscriptionStatusType.LIFETIME -> {
                layoutActiveStatusPill.setBackgroundResource(R.drawable.bg_subscription_status_pill_orange)
                imgActiveStatusIcon.visibility = View.GONE
                tvActiveSubscriptionStatus.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))
                layoutExpiredNoticeBox.visibility = View.GONE
            }
            SubscriptionStatusType.EXPIRED -> {
                layoutActiveStatusPill.setBackgroundResource(R.drawable.bg_subscription_status_pill_grey)
                imgActiveStatusIcon.visibility = View.GONE
                tvActiveSubscriptionStatus.setTextColor(Color.parseColor("#475569"))

                val expiredName = details.expiredTierName ?: "PRO"
                tvExpiredNoticeMessage.text = "Your $expiredName plan has ended. Renew anytime to restore higher limits."
                layoutExpiredNoticeBox.visibility = View.VISIBLE
            }
            SubscriptionStatusType.FREE_TIER -> {
                layoutActiveStatusPill.setBackgroundResource(R.drawable.bg_subscription_status_pill_grey)
                imgActiveStatusIcon.visibility = View.GONE
                tvActiveSubscriptionStatus.setTextColor(Color.parseColor("#475569"))
                layoutExpiredNoticeBox.visibility = View.GONE
            }
        }

        // 2. Active Card Quick Action Buttons (clean, single-line labels)
        val manageLabel = if (isManagedByGooglePlay(details)) "MANAGE PLAN" else "CANCEL PLAN"
        when (details.tierId) {
            "pro" -> {
                imgActiveTierIcon.visibility = View.VISIBLE
                imgActiveTierIcon.setImageResource(R.drawable.icon_pro)
                imgActiveTierIcon.clearColorFilter()
                params?.marginStart = (12 * resources.displayMetrics.density).toInt()
                tvActiveTierName.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))

                btnActiveUpgradeAction.visibility = if (SubscriptionConfig.IS_VIP_VISIBLE) View.VISIBLE else View.GONE
                btnActiveUpgradeAction.text = "UPGRADE PLAN"
                btnActiveUpgradeAction.setBackgroundResource(R.drawable.bg_button_rect_teal)
                btnActiveUpgradeAction.setTextColor(Color.WHITE)
                btnActiveUpgradeAction.setOnClickListener {
                    SubscriptionPaywallDialog.show(this, "vip") {
                        loadSubscriptionData(showShimmer = false)
                    }
                }

                btnActiveCancelAction.visibility = View.VISIBLE
                btnActiveCancelAction.text = manageLabel
                (btnActiveCancelAction.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.marginStart = if (btnActiveUpgradeAction.visibility == View.VISIBLE) {
                        (8 * resources.displayMetrics.density).toInt()
                    } else {
                        0
                    }
                    btnActiveCancelAction.layoutParams = lp
                }
                btnActiveCancelAction.setBackgroundResource(R.drawable.bg_button_rect_outline_orange)
                btnActiveCancelAction.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))
                btnActiveCancelAction.setOnClickListener {
                    showCancelSubscriptionDialog(details)
                }
            }
            "vip", "vip_multi", "vip_chain" -> {
                imgActiveTierIcon.visibility = View.VISIBLE
                imgActiveTierIcon.setImageResource(R.drawable.icon_vip)
                imgActiveTierIcon.clearColorFilter()
                params?.marginStart = (12 * resources.displayMetrics.density).toInt()
                tvActiveTierName.setTextColor(ContextCompat.getColor(this, R.color.presyo_teal))

                val nextVipTarget = when (details.tierId) {
                    "vip" -> "vip_multi"
                    "vip_multi" -> "vip_chain"
                    else -> null
                }
                if (nextVipTarget != null && SubscriptionConfig.IS_VIP_VISIBLE) {
                    btnActiveUpgradeAction.visibility = View.VISIBLE
                    btnActiveUpgradeAction.text = "UPGRADE PLAN"
                    btnActiveUpgradeAction.setBackgroundResource(R.drawable.bg_button_rect_teal)
                    btnActiveUpgradeAction.setTextColor(Color.WHITE)
                    btnActiveUpgradeAction.setOnClickListener {
                        SubscriptionPaywallDialog.show(this, nextVipTarget) {
                            loadSubscriptionData(showShimmer = false)
                        }
                    }
                } else {
                    btnActiveUpgradeAction.visibility = View.GONE
                }

                btnActiveCancelAction.visibility = View.VISIBLE
                btnActiveCancelAction.text = manageLabel
                (btnActiveCancelAction.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.marginStart = if (btnActiveUpgradeAction.visibility == View.VISIBLE) {
                        (8 * resources.displayMetrics.density).toInt()
                    } else {
                        0
                    }
                    btnActiveCancelAction.layoutParams = lp
                }
                btnActiveCancelAction.setBackgroundResource(R.drawable.bg_button_rect_outline_orange)
                btnActiveCancelAction.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))
                btnActiveCancelAction.setOnClickListener {
                    showCancelSubscriptionDialog(details)
                }
            }
            else -> {
                imgActiveTierIcon.visibility = View.GONE
                params?.marginStart = 0
                tvActiveTierName.setTextColor(ContextCompat.getColor(this, R.color.presyo_orange))

                btnActiveUpgradeAction.visibility = View.VISIBLE
                btnActiveUpgradeAction.text = if (details.isExpired) "RENEW PLAN" else "UPGRADE PLAN"
                btnActiveUpgradeAction.setBackgroundResource(R.drawable.bg_solid_button_orange)
                btnActiveUpgradeAction.setTextColor(Color.WHITE)
                btnActiveUpgradeAction.setOnClickListener {
                    SubscriptionPaywallDialog.show(this, "pro") {
                        loadSubscriptionData(showShimmer = false)
                    }
                }
                btnActiveCancelAction.visibility = View.GONE
            }
        }
        layoutActiveHeader.layoutParams = params

        // 3. Dynamically render matching cards for all plans (PRO, VIP Single, VIP Multi, VIP Chain, Free)
        renderPlanCards(details)
    }

    private fun renderPlanCards(details: UserSubscriptionDetails) {
        layoutPlanCardsContainer.removeAllViews()
        val isGooglePlayMode = SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING
        val currentRank = tierRank(details.tierId)

        val tierIds = if (SubscriptionConfig.IS_VIP_VISIBLE) {
            listOf("pro", "vip", "vip_multi", "vip_chain", "free")
        } else {
            listOf("pro", "free")
        }

        val inflater = LayoutInflater.from(this)
        val orangeColor = ContextCompat.getColor(this, R.color.presyo_orange)
        val tealColor = ContextCompat.getColor(this, R.color.presyo_teal)
        val darkBlueColor = Color.parseColor("#023047")
        val slateColor = Color.parseColor("#475569")

        for (tierId in tierIds) {
            val info = SubscriptionManager.getTierInfo(tierId)
            val isVip = SubscriptionManager.isVipTier(tierId)
            val isPro = tierId == "pro"
            val isFree = tierId == "free"
            val isCurrent = details.tierId.equals(tierId, ignoreCase = true)

            val cardView = inflater.inflate(R.layout.item_subscription_plan_card, layoutPlanCardsContainer, false)
            val cardRoot = cardView.findViewById<LinearLayout>(R.id.cardPlanRoot)
            val imgIcon = cardView.findViewById<ImageView>(R.id.imgPlanIcon)
            val tvTitle = cardView.findViewById<TextView>(R.id.tvPlanTitle)
            val tvBadge = cardView.findViewById<TextView>(R.id.tvPlanBadge)
            val tvPrice = cardView.findViewById<TextView>(R.id.tvPlanPrice)
            val tvOriginalPrice = cardView.findViewById<TextView>(R.id.tvPlanOriginalPrice)
            val tvPeriod = cardView.findViewById<TextView>(R.id.tvPlanPeriod)
            val tvPromoExp = cardView.findViewById<TextView>(R.id.tvPlanPromoExpiration)
            val tvDesc = cardView.findViewById<TextView>(R.id.tvPlanDesc)
            val divider = cardView.findViewById<View>(R.id.dividerPlan)
            val featuresContainer = cardView.findViewById<LinearLayout>(R.id.layoutPlanFeatures)
            val btnAction = cardView.findViewById<AppCompatButton>(R.id.btnPlanAction)

            // Card container & accent styling
            val accentColor = when {
                isVip -> tealColor
                isPro -> orangeColor
                else -> orangeColor
            }
            cardRoot.setBackgroundResource(
                when {
                    isVip -> R.drawable.bg_card_selected_teal
                    isPro -> R.drawable.bg_card_selected_orange
                    else -> R.drawable.bg_card_unselected
                }
            )
            divider.setBackgroundColor(
                Color.parseColor(
                    when {
                        isVip -> "#99F6E4"
                        isPro -> "#FED7AA"
                        else -> "#E2E8F0"
                    }
                )
            )

            // Icon
            if (isFree) {
                imgIcon.visibility = View.GONE
            } else {
                imgIcon.visibility = View.VISIBLE
                imgIcon.setImageResource(if (isVip) R.drawable.icon_vip else R.drawable.icon_pro)
                imgIcon.clearColorFilter()
            }

            // Title
            tvTitle.text = info.name
            tvTitle.setTextColor(if (isFree) darkBlueColor else accentColor)

            // Live Google Play price in GOOGLE_PLAY_BILLING mode so cards always match Play Store
            val liveOffer = if (isGooglePlayMode && !isFree) livePlayOffers[tierId] else null
            val displayPrice: String
            if (isGooglePlayMode && !isFree) {
                displayPrice = liveOffer?.formattedPrice ?: run {
                    val base = info.priceValue
                    if (base % 1.0 == 0.0) "₱${base.toInt()}" else "₱%.2f".format(Locale.US, base)
                }
                tvPrice.text = displayPrice
                tvPeriod.text = "/ month"
                tvOriginalPrice.visibility = View.GONE
                tvPromoExp.visibility = View.GONE
            } else {
                displayPrice = info.effectivePriceText
                tvPrice.text = displayPrice
                tvPeriod.text = if (isFree) "/ forever" else info.periodText
                if (info.originalPriceText != null) {
                    tvOriginalPrice.text = info.originalPriceText
                    tvOriginalPrice.paintFlags = tvOriginalPrice.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    tvOriginalPrice.visibility = View.VISIBLE
                } else {
                    tvOriginalPrice.visibility = View.GONE
                }
                if (!info.promoExpirationText.isNullOrBlank()) {
                    tvPromoExp.text = info.promoExpirationText
                    tvPromoExp.visibility = View.VISIBLE
                } else {
                    tvPromoExp.visibility = View.GONE
                }
            }
            tvPrice.setTextColor(accentColor)

            // Badge chip
            val badgeText = when {
                isGooglePlayMode && !liveOffer?.freeTrialLabel.isNullOrBlank() ->
                    liveOffer?.freeTrialLabel?.uppercase(Locale.US)
                isVip && info.maxPosStores >= 999999 -> "UNLIMITED POS"
                isVip && info.maxPosStores == 1 -> "1 POS STORE"
                isVip && info.maxPosStores > 1 -> "${info.maxPosStores} POS STORES"
                else -> info.effectiveBadgeText
            }
            if (!badgeText.isNullOrBlank()) {
                tvBadge.text = badgeText
                tvBadge.setBackgroundResource(
                    when {
                        isVip -> R.drawable.bg_promo_chip_teal
                        isPro -> R.drawable.bg_promo_chip_orange
                        else -> R.drawable.bg_promo_chip_grey
                    }
                )
                tvBadge.setTextColor(
                    when {
                        isVip -> tealColor
                        isPro -> orangeColor
                        else -> Color.parseColor("#64748B")
                    }
                )
                tvBadge.visibility = View.VISIBLE
            } else {
                tvBadge.visibility = View.GONE
            }

            // Description & benefits
            tvDesc.text = info.description
            val checkRes = when {
                isVip -> R.drawable.ic_check_circle_teal
                isPro -> R.drawable.ic_check_circle_orange
                else -> R.drawable.ic_check_circle_grey
            }
            val rowTextColor = if (isFree) slateColor else Color.parseColor("#334155")
            renderTierFeatures(featuresContainer, tierId, checkRes, rowTextColor)

            // Matching action button
            val targetRank = tierRank(tierId)
            if (isCurrent) {
                btnAction.isEnabled = false
                btnAction.text = "CURRENT PLAN"
                btnAction.setBackgroundResource(if (isVip) R.drawable.bg_button_rect_outline_teal else R.drawable.bg_button_rect_outline_orange)
                btnAction.setTextColor(if (isVip) tealColor else orangeColor)
                btnAction.setOnClickListener(null)
            } else if (isFree) {
                btnAction.isEnabled = true
                btnAction.text = if (isManagedByGooglePlay(details)) "MANAGE PLAN" else "SWITCH TO FREE"
                btnAction.setBackgroundResource(R.drawable.bg_button_rect_outline_orange)
                btnAction.setTextColor(orangeColor)
                btnAction.setOnClickListener {
                    showCancelSubscriptionDialog(details)
                }
            } else {
                btnAction.isEnabled = true
                val upperName = info.name.uppercase(Locale.US)
                btnAction.text = if (targetRank > currentRank) {
                    "UPGRADE TO $upperName ($displayPrice/MO)"
                } else {
                    "SWITCH TO $upperName ($displayPrice/MO)"
                }
                if (targetRank > currentRank) {
                    btnAction.setBackgroundResource(if (isVip) R.drawable.bg_button_rect_teal else R.drawable.bg_solid_button_orange)
                    btnAction.setTextColor(Color.WHITE)
                } else {
                    btnAction.setBackgroundResource(if (isVip) R.drawable.bg_button_rect_outline_teal else R.drawable.bg_button_rect_outline_orange)
                    btnAction.setTextColor(if (isVip) tealColor else orangeColor)
                }
                btnAction.setOnClickListener {
                    SubscriptionPaywallDialog.show(this, tierId) {
                        loadSubscriptionData(showShimmer = false)
                    }
                }
            }

            layoutPlanCardsContainer.addView(cardView)
        }
    }

    private fun renderTierFeatures(container: LinearLayout, tierId: String, checkIconRes: Int, textColor: Int) {
        container.removeAllViews()

        val info = SubscriptionManager.getTierInfo(tierId)
        val isVip = SubscriptionManager.isVipTier(tierId)
        val isPro = tierId == "pro"
        val tierLabelColor = when {
            isVip -> ContextCompat.getColor(this, R.color.presyo_teal)
            isPro -> ContextCompat.getColor(this, R.color.presyo_orange)
            else -> Color.parseColor("#475569")
        }

        val rawMerchant = mutableListOf<String>()
        if (info.merchantBenefits.isNotEmpty()) {
            rawMerchant.addAll(info.merchantBenefits)
        } else {
            if (isVip && info.maxPosStores > 0) {
                rawMerchant.add(SubscriptionManager.formatPosSlotsLabel(info.maxPosStores))
            }
            rawMerchant.add(if (info.storeLimit > 900) "Unlimited Stores" else "Up to ${info.storeLimit} Stores")
            rawMerchant.add(if (info.membersPerStoreLimit > 900) "Unlimited staff / store" else "${info.membersPerStoreLimit} staff / store")
            rawMerchant.add(if (info.itemsPerStoreLimit > 9000) "Unlimited items / store" else "${info.itemsPerStoreLimit} items / store")
            rawMerchant.add(if (info.categoriesPerStoreLimit > 900) "Unlimited Categories" else "${info.categoriesPerStoreLimit} categories / store")
            rawMerchant.add("${info.aiQuotaDaily} AI parses / day")
            if (info.allowCustomerPairing) rawMerchant.add("Unlocked Customer Pairing (suki)")
            if (info.allowPdfExport) rawMerchant.add("Convert to PDF")
            if (info.allowExcelExport) rawMerchant.add("Convert to Excel")
            if (info.allowPriceCloning) rawMerchant.add("Price Cloning & Export")
        }

        val merchantList = rawMerchant.mapNotNull { raw ->
            val clean = raw.replace(Regex("^[\\p{So}\\p{Sk}\\p{Sm}\\p{Sc}\\s•\\-]+"), "").trim()
            if (clean.isNotEmpty()) clean else null
        }

        val rawCustomer = mutableListOf<String>()
        if (info.customerBenefits.isNotEmpty()) {
            rawCustomer.addAll(info.customerBenefits)
        } else {
            rawCustomer.add(if (info.sukiLimit > 900) "Suking Tindahan Partners: Unlimited Partners" else "Suking Tindahan Partners: ${info.sukiLimit} Partners")
            rawCustomer.add(if (info.presyohanStoresLimit > 900) "Presyohan Store Limit: Unlimited Stores" else "Presyohan Store Limit: ${info.presyohanStoresLimit} Stores")
            if (info.internetSearchQuota > 0) {
                rawCustomer.add(if (info.internetSearchQuota > 900) "Internet Search Quota: Unlimited Searches" else "Internet Search Quota: ${info.internetSearchQuota} Searches / day")
            }
        }

        val customerList = rawCustomer.mapNotNull { raw ->
            val clean = raw.replace(Regex("^[\\p{So}\\p{Sk}\\p{Sm}\\p{Sc}\\s•\\-]+"), "").trim()
            if (clean.isNotEmpty()) clean else null
        }

        val density = resources.displayMetrics.density

        fun addSectionHeader(title: String, isFirst: Boolean) {
            val tvHeader = TextView(this).apply {
                text = title
                setTextColor(tierLabelColor)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (isFirst) 0 else (12 * density).toInt()
                    bottomMargin = (4 * density).toInt()
                }
            }
            container.addView(tvHeader)
        }

        fun addBenefitRow(featureText: String) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (6 * density).toInt()
                }
            }

            val checkIcon = ImageView(this).apply {
                val iconSize = (17 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
                setImageResource(checkIconRes)
            }

            val tv = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (9 * density).toInt()
                }
                text = featureText
                setTextColor(textColor)
                textSize = 13f
                if (featureText.contains("Unlimited", ignoreCase = true) || isVip) {
                    typeface = Typeface.DEFAULT_BOLD
                }
            }

            rowLayout.addView(checkIcon)
            rowLayout.addView(tv)
            container.addView(rowLayout)
        }

        if (merchantList.isNotEmpty()) {
            addSectionHeader("Store & Merchant Features", isFirst = true)
            merchantList.forEach { addBenefitRow(it) }
        }

        if (customerList.isNotEmpty()) {
            addSectionHeader("Customer & Suki Partner Features", isFirst = merchantList.isEmpty())
            customerList.forEach { addBenefitRow(it) }
        }
    }

    private suspend fun fetchLiveCapacityUsage(tier: SubscriptionTierInfo) {
        val uid = SupabaseAuthService.getCurrentUserId() ?: return
        try {
            var ownedStoresCount = 0
            var maxItemsInAStore = 0
            var maxStaffInAStore = 0

            try {
                val userStores = try {
                    SupabaseProvider.client.postgrest.rpc("get_user_stores").decodeList<JsonObject>()
                } catch (_: Exception) {
                    emptyList()
                }

                val ownedUserStores = userStores.filter {
                    it["role"]?.jsonPrimitive?.contentOrNull?.equals("owner", ignoreCase = true) == true
                }

                val storeIds = if (ownedUserStores.isNotEmpty()) {
                    ownedStoresCount = ownedUserStores.size
                    ownedUserStores.mapNotNull { it["store_id"]?.jsonPrimitive?.contentOrNull }
                } else {
                    val stores = SupabaseProvider.client.postgrest["stores"].select {
                        filter { eq("owner_id", uid) }
                    }.decodeList<JsonObject>()
                    ownedStoresCount = stores.size
                    stores.mapNotNull { it["id"]?.jsonPrimitive?.contentOrNull }
                }

                if (ownedStoresCount > 0) {
                    maxStaffInAStore = 1
                }

                for (sId in storeIds) {
                    try {
                        val products = SupabaseProvider.client.postgrest["products"].select {
                            filter { eq("store_id", sId) }
                        }.decodeList<JsonObject>()
                        if (products.size > maxItemsInAStore) {
                            maxItemsInAStore = products.size
                        }
                    } catch (_: Exception) {}

                    try {
                        val members = SupabaseProvider.client.postgrest.rpc(
                            "get_store_members",
                            buildJsonObject { put("p_store_id", sId) }
                        ).decodeList<JsonObject>()
                        val count = members.size.coerceAtLeast(1)
                        if (count > maxStaffInAStore) {
                            maxStaffInAStore = count
                        }
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                ownedStoresCount = 0
            }

            val isStoreUnlimited = tier.storeLimit >= 999999 || SubscriptionManager.isVipTier(tier.id)
            if (isStoreUnlimited) {
                tvStatStoresVal.text = "$ownedStoresCount / Unlimited"
                progressStores.progress = 100
            } else {
                tvStatStoresVal.text = "$ownedStoresCount / ${tier.storeLimit}"
                val pct = if (tier.storeLimit > 0) ((ownedStoresCount.toFloat() / tier.storeLimit) * 100).toInt().coerceIn(0, 100) else 0
                progressStores.progress = pct
            }

            val isItemsUnlimited = tier.itemsPerStoreLimit >= 999999 || SubscriptionManager.isVipTier(tier.id)
            if (isItemsUnlimited) {
                tvStatItemsVal.text = "$maxItemsInAStore / Unlimited"
                progressItems.progress = 100
            } else {
                tvStatItemsVal.text = "$maxItemsInAStore / ${tier.itemsPerStoreLimit}"
                val pct = if (tier.itemsPerStoreLimit > 0) ((maxItemsInAStore.toFloat() / tier.itemsPerStoreLimit) * 100).toInt().coerceIn(0, 100) else 0
                progressItems.progress = pct
            }

            val isMembersUnlimited = tier.membersPerStoreLimit >= 999999 || SubscriptionManager.isVipTier(tier.id)
            if (isMembersUnlimited) {
                tvStatMembersVal.text = "$maxStaffInAStore / Unlimited"
                progressMembers.progress = 100
            } else {
                tvStatMembersVal.text = "$maxStaffInAStore / ${tier.membersPerStoreLimit}"
                val pct = if (tier.membersPerStoreLimit > 0) ((maxStaffInAStore.toFloat() / tier.membersPerStoreLimit) * 100).toInt().coerceIn(0, 100) else 0
                progressMembers.progress = pct
            }

            val isAiUnlimited = tier.aiQuotaDaily >= 999999
            if (isAiUnlimited) {
                val usedAi = SubscriptionManager.getDailyUsage(this, uid, SubscriptionManager.DailyQuotaType.AI_PARSE)
                tvStatAiVal.text = "$usedAi / Unlimited"
                progressAi.progress = 100
            } else {
                val remainingAi = SubscriptionManager.getRemainingBaseQuota(this, uid, SubscriptionManager.DailyQuotaType.AI_PARSE, tier.aiQuotaDaily)
                tvStatAiVal.text = "$remainingAi / ${tier.aiQuotaDaily} remaining"
                val pct = if (tier.aiQuotaDaily > 0) ((remainingAi.toFloat() / tier.aiQuotaDaily) * 100).toInt().coerceIn(0, 100) else 0
                progressAi.progress = pct
            }

            val isPhotoUnlimited = tier.photoScansQuotaDaily >= 999999
            if (isPhotoUnlimited) {
                val usedPhoto = SubscriptionManager.getDailyUsage(this, uid, SubscriptionManager.DailyQuotaType.PHOTO_SCAN)
                tvStatPhotoVal.text = "$usedPhoto / Unlimited"
                progressPhoto.progress = 100
            } else {
                val remainingPhoto = SubscriptionManager.getRemainingBaseQuota(this, uid, SubscriptionManager.DailyQuotaType.PHOTO_SCAN, tier.photoScansQuotaDaily)
                tvStatPhotoVal.text = "$remainingPhoto / ${tier.photoScansQuotaDaily} remaining"
                val pct = if (tier.photoScansQuotaDaily > 0) ((remainingPhoto.toFloat() / tier.photoScansQuotaDaily) * 100).toInt().coerceIn(0, 100) else 0
                progressPhoto.progress = pct
            }

            val isSearchUnlimited = tier.internetSearchQuota >= 999999 || SubscriptionManager.isVipTier(tier.id)
            if (isSearchUnlimited) {
                val usedSearch = SubscriptionManager.getDailyUsage(this, uid, SubscriptionManager.DailyQuotaType.INTERNET_SEARCH)
                tvStatSearchVal.text = "$usedSearch / Unlimited"
                progressSearch.progress = 100
            } else {
                val remainingSearch = SubscriptionManager.getRemainingBaseQuota(this, uid, SubscriptionManager.DailyQuotaType.INTERNET_SEARCH, tier.internetSearchQuota)
                tvStatSearchVal.text = "$remainingSearch / ${tier.internetSearchQuota} remaining"
                val pct = if (tier.internetSearchQuota > 0) ((remainingSearch.toFloat() / tier.internetSearchQuota) * 100).toInt().coerceIn(0, 100) else 0
                progressSearch.progress = pct
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun isManagedByGooglePlay(details: UserSubscriptionDetails): Boolean {
        if (details.subscriptionSource.equals("google_play", ignoreCase = true)) return true
        return SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING &&
            SubscriptionManager.isPaidTier(details.tierId) &&
            !details.subscriptionSource.equals("admin_override", ignoreCase = true)
    }

    private fun showCancelSubscriptionDialog(details: UserSubscriptionDetails) {
        val tierName = details.tierInfo.name
        if (isManagedByGooglePlay(details)) {
            val productId = details.googlePlayProductId ?: details.tierInfo.resolvePlayProductId()
            ReusableDialogHelper.showCustomDialog(
                context = this,
                title = "Manage Plan",
                message = "Your $tierName subscription is managed through Google Play. You can pause, change payment method, or cancel anytime in Google Play.",
                positiveButtonText = "OPEN PLAY",
                positiveAction = {
                    GooglePlayBillingManager.openGooglePlayManageSubscriptions(this, productId)
                },
                negativeButtonText = "CLOSE"
            )
            return
        }

        val message = if (details.isAutoRenew) {
            "Cancel auto-renewal for $tierName?\n\nYour account will switch to Free tier limits. Your stores and catalog items will remain safe."
        } else {
            "Cancel your $tierName plan?\n\nYour account will switch to Free tier limits. Your stores and catalog items will remain safe."
        }

        ReusableDialogHelper.showCustomDialog(
            context = this,
            title = "Cancel Plan",
            message = message,
            positiveButtonText = "CONFIRM",
            positiveAction = {
                processSubscriptionCancel()
            },
            negativeButtonText = "KEEP PLAN"
        )
    }

    private fun processSubscriptionCancel() {
        LoadingOverlayHelper.show(loadingOverlay)
        lifecycleScope.launch {
            try {
                val success = SubscriptionManager.cancelSubscription(this@SubscriptionStatusActivity)
                if (success) {
                    currentDetails = SubscriptionManager.calculateSubscriptionDetails("free", null)
                    applyDetailsToUi(currentDetails)
                    fetchLiveCapacityUsage(currentDetails.tierInfo)
                    Toast.makeText(
                        this@SubscriptionStatusActivity,
                        "Plan canceled. Switched to Free tier.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(this@SubscriptionStatusActivity, "Unable to cancel plan right now.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) return@launch
                Toast.makeText(this@SubscriptionStatusActivity, "Unable to cancel plan right now.", Toast.LENGTH_SHORT).show()
            } finally {
                LoadingOverlayHelper.hide(loadingOverlay)
            }
        }
    }
}
