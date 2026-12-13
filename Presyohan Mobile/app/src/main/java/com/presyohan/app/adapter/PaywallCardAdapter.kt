package com.presyohan.app.adapter

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.presyohan.app.BillingMode
import com.presyohan.app.GooglePlayBillingManager
import com.presyohan.app.R
import com.presyohan.app.SubscriptionConfig
import com.presyohan.app.SubscriptionTierInfo
import java.util.Locale

class PaywallCardAdapter(
    private var tiers: List<SubscriptionTierInfo>,
    private val onOpenFullBenefits: (String) -> Unit
) : RecyclerView.Adapter<PaywallCardAdapter.CardViewHolder>() {

    private var isYearlyBilling: Boolean = false
    private var livePlayOffers: Map<String, GooglePlayBillingManager.LivePlayOffer> = emptyMap()

    fun updateTiers(newTiers: List<SubscriptionTierInfo>) {
        this.tiers = newTiers
        notifyDataSetChanged()
    }

    fun updateBillingState(
        isYearly: Boolean,
        offers: Map<String, GooglePlayBillingManager.LivePlayOffer>
    ) {
        this.isYearlyBilling = isYearly
        this.livePlayOffers = offers
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.layout_paywall_tier_card, parent, false)
        return CardViewHolder(view)
    }

    override fun onBindViewHolder(holder: CardViewHolder, position: Int) {
        val tier = tiers[position]
        holder.bind(tier, isYearlyBilling, livePlayOffers[tier.id], onOpenFullBenefits)
    }

    override fun getItemCount(): Int = tiers.size

    class CardViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cardContainer: LinearLayout = itemView.findViewById(R.id.cardContainer)
        private val imgCardTierIcon: ImageView = itemView.findViewById(R.id.imgCardTierIcon)
        private val tvCardTierTitle: TextView = itemView.findViewById(R.id.tvCardTierTitle)
        private val tvCardEffectivePrice: TextView = itemView.findViewById(R.id.tvCardEffectivePrice)
        private val tvCardOriginalPrice: TextView = itemView.findViewById(R.id.tvCardOriginalPrice)
        private val tvCardPeriod: TextView = itemView.findViewById(R.id.tvCardPeriod)
        private val tvCardPromoExpiration: TextView = itemView.findViewById(R.id.tvCardPromoExpiration)
        private val tvCardPromoBadge: TextView = itemView.findViewById(R.id.tvCardPromoBadge)
        private val tvCardDescription: TextView = itemView.findViewById(R.id.tvCardDescription)
        private val dividerCard: View = itemView.findViewById(R.id.dividerCard)
        private val layoutCardBenefitsContainer: LinearLayout = itemView.findViewById(R.id.layoutCardBenefitsContainer)
        private val btnCardViewFullBenefits: TextView = itemView.findViewById(R.id.btnCardViewFullBenefits)

        fun bind(
            tier: SubscriptionTierInfo,
            isYearlyBilling: Boolean,
            liveOffer: GooglePlayBillingManager.LivePlayOffer?,
            onOpenFullBenefits: (String) -> Unit
        ) {
            val context = itemView.context
            val isVip = com.presyohan.app.SubscriptionManager.isVipTier(tier.id)
            val isGooglePlayMode = SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING

            // Card Border & Background
            cardContainer.setBackgroundResource(if (isVip) R.drawable.bg_paywall_card_vip else R.drawable.bg_paywall_card_pro)

            // Header Icon
            imgCardTierIcon.setImageResource(if (isVip) R.drawable.icon_vip else R.drawable.icon_pro)
            imgCardTierIcon.clearColorFilter()

            // Title & Accent Colors
            val primaryColor = ContextCompat.getColor(context, if (isVip) R.color.presyo_teal else R.color.presyo_orange)
            tvCardTierTitle.text = tier.name
            tvCardTierTitle.setTextColor(primaryColor)

            // Prices (Google Play live localized pricing in GOOGLE_PLAY_BILLING mode)
            tvCardEffectivePrice.setTextColor(primaryColor)
            if (isGooglePlayMode) {
                if (liveOffer != null) {
                    tvCardEffectivePrice.text = liveOffer.formattedPrice
                    tvCardPeriod.text = if (isYearlyBilling) "/ year" else "/ month"
                    tvCardOriginalPrice.visibility = View.GONE
                } else {
                    tvCardEffectivePrice.text = if (isYearlyBilling) tier.effectiveYearlyPriceText else tier.effectivePriceText
                    tvCardPeriod.text = if (isYearlyBilling) "/ year" else "/ month"
                    if (!isYearlyBilling && tier.originalPriceText != null) {
                        tvCardOriginalPrice.text = tier.originalPriceText
                        tvCardOriginalPrice.paintFlags = tvCardOriginalPrice.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                        tvCardOriginalPrice.visibility = View.VISIBLE
                    } else {
                        tvCardOriginalPrice.visibility = View.GONE
                    }
                }
            } else {
                tvCardEffectivePrice.text = tier.effectivePriceText
                if (tier.originalPriceText != null) {
                    tvCardOriginalPrice.text = tier.originalPriceText
                    tvCardOriginalPrice.paintFlags = tvCardOriginalPrice.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    tvCardOriginalPrice.visibility = View.VISIBLE
                } else {
                    tvCardOriginalPrice.visibility = View.GONE
                }
                tvCardPeriod.text = tier.periodText
            }

            // Promo expiration
            if (!tier.promoExpirationText.isNullOrBlank() && !isYearlyBilling) {
                tvCardPromoExpiration.text = tier.promoExpirationText
                tvCardPromoExpiration.visibility = View.VISIBLE
            } else {
                tvCardPromoExpiration.visibility = View.GONE
            }

            // Promo / Trial / Yearly Badge Chip
            val badgeText = when {
                isGooglePlayMode && !liveOffer?.freeTrialLabel.isNullOrBlank() ->
                    liveOffer?.freeTrialLabel?.uppercase(Locale.US)
                isGooglePlayMode && isYearlyBilling ->
                    "SAVE WITH YEARLY"
                else -> tier.effectiveBadgeText
            }
            if (!badgeText.isNullOrBlank()) {
                tvCardPromoBadge.text = badgeText
                tvCardPromoBadge.setBackgroundResource(if (isVip) R.drawable.bg_promo_chip_teal else R.drawable.bg_promo_chip_orange)
                tvCardPromoBadge.setTextColor(primaryColor)
                tvCardPromoBadge.visibility = View.VISIBLE
            } else {
                tvCardPromoBadge.visibility = View.GONE
            }

            // Description
            tvCardDescription.text = tier.description

            // Divider color
            dividerCard.setBackgroundColor(Color.parseColor(if (isVip) "#99F6E4" else "#FED7AA"))

            // Render Dynamic Benefit Checkmarks (Up to 14 checks maximum to prevent screen overflow)
            renderBenefitsList(tier, isVip)

            // View Full Benefits Click
            btnCardViewFullBenefits.setOnClickListener {
                onOpenFullBenefits(tier.id)
            }
        }

        private fun renderBenefitsList(tier: SubscriptionTierInfo, isVip: Boolean) {
            val context = itemView.context
            layoutCardBenefitsContainer.removeAllViews()

            val primaryColor = ContextCompat.getColor(context, if (isVip) R.color.presyo_teal else R.color.presyo_orange)
            val checkIconRes = if (isVip) R.drawable.ic_check_circle_teal else R.drawable.ic_check_circle_orange
            val density = context.resources.displayMetrics.density

            // 1. Gather Merchant Benefits (up to 6 max)
            val rawMerchant = mutableListOf<String>()
            if (isVip && tier.maxPosStores > 0) {
                val posLabel = com.presyohan.app.SubscriptionManager.formatPosSlotsLabel(tier.maxPosStores)
                val alreadyHasPos = tier.merchantBenefits.any { it.contains("POS", ignoreCase = true) }
                if (!alreadyHasPos) {
                    rawMerchant.add(posLabel)
                }
            }
            if (tier.merchantBenefits.isNotEmpty()) {
                rawMerchant.addAll(tier.merchantBenefits)
            } else {
                rawMerchant.add(if (tier.storeLimit > 900) "Unlimited Stores" else "Up to ${tier.storeLimit} Stores")
                rawMerchant.add(if (tier.itemsPerStoreLimit > 9000) "Unlimited items / store" else "${tier.itemsPerStoreLimit} items / store")
                rawMerchant.add(if (tier.categoriesPerStoreLimit > 900) "Unlimited Categories" else "${tier.categoriesPerStoreLimit} categories / store")
                rawMerchant.add(if (tier.membersPerStoreLimit > 900) "Unlimited staff / store" else "${tier.membersPerStoreLimit} staff / store")
                rawMerchant.add("${tier.aiQuotaDaily} AI parses / day")
                if (tier.allowCustomerPairing) rawMerchant.add("Unlocked Customer Pairing (suki)")
                if (tier.allowPdfExport) rawMerchant.add("Convert to PDF")
                if (tier.allowExcelExport) rawMerchant.add("Convert to Excel")
                if (tier.allowPriceCloning) rawMerchant.add("Price Cloning & Export")
            }

            val merchantList = rawMerchant.mapNotNull { raw ->
                val clean = raw.replace(Regex("^[\\p{So}\\p{Sk}\\p{Sm}\\p{Sc}\\s•\\-]+"), "").trim()
                if (clean.isNotEmpty()) clean else null
            }.take(6) // Max 6 merchant benefits

            // 2. Gather Customer & Suki Partner Benefits (up to 6 max)
            val rawCustomer = mutableListOf<String>()
            if (tier.customerBenefits.isNotEmpty()) {
                rawCustomer.addAll(tier.customerBenefits)
            } else {
                rawCustomer.add(if (tier.sukiLimit > 900) "Unlimited Suking Tindahan Partners" else "Suking Tindahan Partners: ${tier.sukiLimit} Partners")
                rawCustomer.add(if (tier.presyohanStoresLimit > 900) "Unlimited Presyohan Stores" else "Presyohan Store Limit: ${tier.presyohanStoresLimit} Stores")
                if (tier.internetSearchQuota > 0) {
                    rawCustomer.add(if (tier.internetSearchQuota > 900) "Unlimited Internet Search Quota" else "Internet Search Quota: ${tier.internetSearchQuota} Searches / day")
                }
            }

            val customerList = rawCustomer.mapNotNull { raw ->
                val clean = raw.replace(Regex("^[\\p{So}\\p{Sk}\\p{Sm}\\p{Sc}\\s•\\-]+"), "").trim()
                if (clean.isNotEmpty()) clean else null
            }.take(6) // Max 6 customer benefits

            fun addSectionHeader(title: String, isFirstSection: Boolean) {
                val tvHeader = TextView(context).apply {
                    text = title
                    setTextColor(primaryColor)
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = if (isFirstSection) 0 else (8 * density).toInt()
                        bottomMargin = (4 * density).toInt()
                    }
                    layoutParams = lp
                }
                layoutCardBenefitsContainer.addView(tvHeader)
            }

            fun addBenefitRow(benefitText: String) {
                val rowLayout = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (3 * density).toInt()
                    }
                    layoutParams = lp
                }

                val checkIcon = ImageView(context).apply {
                    val iconSize = (15 * density).toInt()
                    layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
                    setImageResource(checkIconRes)
                }

                val textView = TextView(context).apply {
                    val tvLp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = (8 * density).toInt()
                    }
                    layoutParams = tvLp
                    text = benefitText
                    setTextColor(Color.parseColor("#334155"))
                    textSize = 11.5f
                    if (benefitText.contains("Unlimited", ignoreCase = true) || isVip) {
                        typeface = Typeface.DEFAULT_BOLD
                    }
                }

                rowLayout.addView(checkIcon)
                rowLayout.addView(textView)
                layoutCardBenefitsContainer.addView(rowLayout)
            }

            // Render Merchant Features Section
            if (merchantList.isNotEmpty()) {
                addSectionHeader("Store & Merchant Features", isFirstSection = true)
                merchantList.forEach { addBenefitRow(it) }
            }

            // Render Customer Features Section
            if (customerList.isNotEmpty()) {
                addSectionHeader("Customer & Suki Partner Features", isFirstSection = merchantList.isEmpty())
                customerList.forEach { addBenefitRow(it) }
            }
        }
    }
}
