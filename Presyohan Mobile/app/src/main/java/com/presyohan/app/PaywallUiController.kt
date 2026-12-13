package com.presyohan.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.viewpager2.widget.ViewPager2
import com.presyohan.app.adapter.PaywallCardAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * Shared paywall controller used by both SubscriptionPaywallActivity and SubscriptionPaywallDialog.
 * Supports all 4 paid tiers (pro, vip, vip_multi, vip_chain) with live Admin pricing, POS slot counts,
 * Monthly/Yearly Google Play Billing 9.2.1 checkout, and Restore Purchases.
 */
object PaywallUiController {

    private fun Context.findActivity(): Activity? {
        var ctx: Context? = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    fun bind(
        context: Context,
        rootView: View,
        scope: CoroutineScope,
        initialTierId: String?,
        onClose: () -> Unit,
        onSubscribed: (String) -> Unit
    ) {
        val btnClosePaywall = rootView.findViewById<FrameLayout>(R.id.btnClosePaywall)
        val hsvPaywallTabs = rootView.findViewById<HorizontalScrollView>(R.id.hsvPaywallTabs)
        val btnTabPro = rootView.findViewById<TextView>(R.id.btnTabPro)
        val btnTabVip = rootView.findViewById<TextView>(R.id.btnTabVip)
        val btnTabVipMulti = rootView.findViewById<TextView>(R.id.btnTabVipMulti)
        val btnTabVipChain = rootView.findViewById<TextView>(R.id.btnTabVipChain)
        val layoutBillingCycleToggle = rootView.findViewById<LinearLayout>(R.id.layoutBillingCycleToggle)
        val btnCycleMonthly = rootView.findViewById<TextView>(R.id.btnCycleMonthly)
        val btnCycleYearly = rootView.findViewById<TextView>(R.id.btnCycleYearly)
        val viewPagerCards = rootView.findViewById<ViewPager2>(R.id.viewPagerCards)
        val btnPaywallCta = rootView.findViewById<AppCompatButton>(R.id.btnPaywallCta)
        val tvPaywallFooterSubtitle = rootView.findViewById<TextView>(R.id.tvPaywallFooterSubtitle)
        val btnRestorePurchases = rootView.findViewById<TextView>(R.id.btnRestorePurchases)
        val paywallLoadingOverlay = rootView.findViewById<View>(R.id.paywallLoadingOverlay)

        val isGooglePlayMode = SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING
        var isYearlyBilling = false
        var livePlayOffers: Map<String, GooglePlayBillingManager.LivePlayOffer> = emptyMap()

        layoutBillingCycleToggle?.visibility = if (isGooglePlayMode) View.VISIBLE else View.GONE
        btnRestorePurchases?.visibility = if (isGooglePlayMode) View.VISIBLE else View.GONE

        val tierIds = if (SubscriptionConfig.IS_VIP_VISIBLE) {
            listOf("pro", "vip", "vip_multi", "vip_chain")
        } else {
            listOf("pro")
        }

        val tabButtons = listOf(
            "pro" to btnTabPro,
            "vip" to btnTabVip,
            "vip_multi" to btnTabVipMulti,
            "vip_chain" to btnTabVipChain
        )

        fun buildLiveTiers(): List<SubscriptionTierInfo> =
            tierIds.map { SubscriptionManager.getTierInfo(it) }

        val normalizedInitial = initialTierId?.lowercase()?.trim() ?: "pro"
        var selectedTier = if (normalizedInitial in tierIds) normalizedInitial else "pro"

        val adapter = PaywallCardAdapter(buildLiveTiers()) { tierId ->
            PlanBenefitsDialog.show(context, tierId)
        }
        viewPagerCards.adapter = adapter
        viewPagerCards.offscreenPageLimit = 1

        if (!SubscriptionConfig.IS_VIP_VISIBLE) {
            hsvPaywallTabs.visibility = View.GONE
            viewPagerCards.isUserInputEnabled = false
        } else {
            hsvPaywallTabs.visibility = View.VISIBLE
            viewPagerCards.isUserInputEnabled = true
        }

        viewPagerCards.setPageTransformer { page, position ->
            val absPos = abs(position)
            if (absPos >= 1) {
                page.scaleY = 0.88f
                page.scaleX = 0.88f
                page.alpha = 0.75f
            } else {
                val scale = 0.88f + (1 - absPos) * 0.12f
                page.scaleY = scale
                page.scaleX = scale
                page.alpha = 0.75f + (1 - absPos) * 0.25f
            }
        }

        fun updateCycleToggleUi() {
            if (!isGooglePlayMode || btnCycleMonthly == null || btnCycleYearly == null) return
            val isVip = SubscriptionManager.isVipTier(selectedTier)
            val activeBg = if (isVip) R.drawable.bg_paywall_tab_active_teal else R.drawable.bg_paywall_tab_active_orange
            val activeColor = ContextCompat.getColor(context, if (isVip) R.color.presyo_teal else R.color.presyo_orange)
            val inactiveColor = Color.parseColor("#64748B")

            if (isYearlyBilling) {
                btnCycleMonthly.setBackgroundResource(0)
                btnCycleMonthly.setTextColor(inactiveColor)
                btnCycleYearly.setBackgroundResource(activeBg)
                btnCycleYearly.setTextColor(activeColor)
            } else {
                btnCycleMonthly.setBackgroundResource(activeBg)
                btnCycleMonthly.setTextColor(activeColor)
                btnCycleYearly.setBackgroundResource(0)
                btnCycleYearly.setTextColor(inactiveColor)
            }
        }

        fun updateSelectedState(position: Int) {
            val safeIndex = position.coerceIn(0, tierIds.lastIndex)
            selectedTier = tierIds[safeIndex]
            val tierInfo = SubscriptionManager.getTierInfo(selectedTier)
            val isVip = SubscriptionManager.isVipTier(selectedTier)

            val orangeColor = ContextCompat.getColor(context, R.color.presyo_orange)
            val tealColor = ContextCompat.getColor(context, R.color.presyo_teal)
            val slateColor = Color.parseColor("#64748B")

            tabButtons.forEach { (id, tabView) ->
                if (id == selectedTier) {
                    if (SubscriptionManager.isVipTier(id)) {
                        tabView.setBackgroundResource(R.drawable.bg_paywall_tab_active_teal)
                        tabView.setTextColor(tealColor)
                    } else {
                        tabView.setBackgroundResource(R.drawable.bg_paywall_tab_active_orange)
                        tabView.setTextColor(orangeColor)
                    }
                    // Smoothly keep active tab visible inside horizontal scroll strip
                    hsvPaywallTabs.post {
                        val scrollX = (tabView.left - (hsvPaywallTabs.width - tabView.width) / 2).coerceAtLeast(0)
                        hsvPaywallTabs.smoothScrollTo(scrollX, 0)
                    }
                } else {
                    tabView.setBackgroundResource(0)
                    tabView.setTextColor(slateColor)
                }
            }

            updateCycleToggleUi()

            btnPaywallCta.backgroundTintList = ContextCompat.getColorStateList(
                context,
                if (isVip) R.color.presyo_teal else R.color.presyo_orange
            )

            if (isGooglePlayMode) {
                val liveOffer = livePlayOffers[selectedTier]
                val priceLabel = liveOffer?.formattedPrice
                    ?: if (isYearlyBilling) tierInfo.effectiveYearlyPriceText else tierInfo.effectivePriceText
                val periodSuffix = if (isYearlyBilling) "/YR" else "/MO"

                btnPaywallCta.text = when {
                    !liveOffer?.freeTrialLabel.isNullOrBlank() ->
                        "START ${liveOffer!!.freeTrialLabel!!.uppercase(Locale.US)}"
                    else -> "SUBSCRIBE - $priceLabel$periodSuffix"
                }

                tvPaywallFooterSubtitle.text = if (isVip) {
                    "${SubscriptionManager.formatPosSlotsLabel(tierInfo.maxPosStores)} | Auto-renews in Google Play"
                } else {
                    "Auto-renews until canceled in Google Play."
                }
            } else {
                val adminCta = tierInfo.ctaButtonText?.trim()
                btnPaywallCta.text = when {
                    !adminCta.isNullOrBlank() -> adminCta
                    tierInfo.trialDays > 0 -> "START ${tierInfo.trialDays}-DAY FREE TRIAL"
                    else -> "UPGRADE TO ${tierInfo.name.uppercase(Locale.US)} (${tierInfo.effectivePriceText}/MO)"
                }

                tvPaywallFooterSubtitle.text = if (isVip) {
                    "${SubscriptionManager.formatPosSlotsLabel(tierInfo.maxPosStores)}  |  Cancel Anytime"
                } else {
                    "Cancel Anytime"
                }
            }
        }

        fun refreshLivePlayOffers() {
            if (!isGooglePlayMode) return
            val requestedYearly = isYearlyBilling
            scope.launch {
                try {
                    val fetched = GooglePlayBillingManager.queryLiveOffers(context, requestedYearly)
                    if (isYearlyBilling == requestedYearly) {
                        livePlayOffers = fetched
                        adapter.updateBillingState(isYearlyBilling, livePlayOffers)
                        updateSelectedState(viewPagerCards.currentItem)
                    }
                } catch (_: Exception) {}
            }
        }

        btnCycleMonthly?.setOnClickListener {
            if (!isYearlyBilling) return@setOnClickListener
            isYearlyBilling = false
            livePlayOffers = emptyMap()
            adapter.updateBillingState(false, livePlayOffers)
            updateSelectedState(viewPagerCards.currentItem)
            refreshLivePlayOffers()
        }

        btnCycleYearly?.setOnClickListener {
            if (isYearlyBilling) return@setOnClickListener
            isYearlyBilling = true
            livePlayOffers = emptyMap()
            adapter.updateBillingState(true, livePlayOffers)
            updateSelectedState(viewPagerCards.currentItem)
            refreshLivePlayOffers()
        }

        val initialPos = tierIds.indexOf(selectedTier).coerceAtLeast(0)
        viewPagerCards.setCurrentItem(initialPos, false)
        updateSelectedState(initialPos)

        viewPagerCards.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updateSelectedState(position)
            }
        })

        tabButtons.forEach { (id, tabView) ->
            tabView.setOnClickListener {
                val targetIndex = tierIds.indexOf(id)
                if (targetIndex >= 0) {
                    viewPagerCards.setCurrentItem(targetIndex, true)
                }
            }
        }

        btnClosePaywall.setOnClickListener { onClose() }

        btnPaywallCta.setOnClickListener {
            if (SubscriptionConfig.BILLING_MODE == BillingMode.PROMO_CLAIM_FREE &&
                (selectedTier == "pro" || SubscriptionManager.isVipTier(selectedTier))
            ) {
                val targetTierId = selectedTier
                val targetTierInfo = SubscriptionManager.getTierInfo(targetTierId)

                paywallLoadingOverlay.findViewById<TextView>(R.id.loadingText)?.text =
                    "Activating ${targetTierInfo.name}..."
                paywallLoadingOverlay.visibility = View.VISIBLE
                btnPaywallCta.isEnabled = false
                btnClosePaywall.isEnabled = false

                scope.launch {
                    try {
                        val startTime = System.currentTimeMillis()
                        val claimResult = SubscriptionManager.claimPromotionalTier(context, targetTierId)
                        val elapsed = System.currentTimeMillis() - startTime
                        if (elapsed < 1800L) {
                            kotlinx.coroutines.delay(1800L - elapsed)
                        }

                        paywallLoadingOverlay.visibility = View.GONE
                        btnPaywallCta.isEnabled = true
                        btnClosePaywall.isEnabled = true

                        if (claimResult.isSuccess) {
                            val activeTier = SubscriptionManager.getTierInfo(targetTierId)
                            SubscriptionSuccessDialogHelper.showTierClaimSuccessDialog(context, activeTier) {
                                onSubscribed(targetTierId)
                            }
                        } else {
                            Toast.makeText(
                                context,
                                UiErrorFormatter.toUserMessage(claimResult.exceptionOrNull(), "Could not activate plan."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) return@launch
                        paywallLoadingOverlay.visibility = View.GONE
                        btnPaywallCta.isEnabled = true
                        btnClosePaywall.isEnabled = true
                        Toast.makeText(
                            context,
                            UiErrorFormatter.toUserMessage(e, "Could not update plan."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } else {
                val hostActivity = context.findActivity()
                if (hostActivity == null) {
                    Toast.makeText(
                        context,
                        "Unable to open Google Play checkout right now.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }

                val targetTierId = selectedTier
                val targetTierInfo = SubscriptionManager.getTierInfo(targetTierId)

                paywallLoadingOverlay.findViewById<TextView>(R.id.loadingText)?.text =
                    "Opening Google Play for ${targetTierInfo.name}..."
                paywallLoadingOverlay.visibility = View.VISIBLE
                btnPaywallCta.isEnabled = false
                btnClosePaywall.isEnabled = false
                btnRestorePurchases?.isEnabled = false

                GooglePlayBillingManager.launchSubscriptionPurchase(
                    activity = hostActivity,
                    tierId = targetTierId,
                    isYearly = isYearlyBilling
                ) { result ->
                    if (hostActivity.isFinishing || hostActivity.isDestroyed) return@launchSubscriptionPurchase
                    paywallLoadingOverlay.visibility = View.GONE
                    btnPaywallCta.isEnabled = true
                    btnClosePaywall.isEnabled = true
                    btnRestorePurchases?.isEnabled = true

                    if (result.isSuccess) {
                        val outcome = result.getOrNull()
                        if (outcome?.isPending == true) {
                            ReusableDialogHelper.showCustomDialog(
                                context = context,
                                title = "Payment Pending",
                                message = outcome.message.ifBlank {
                                    "Your payment is still being confirmed by Google Play. Your plan will unlock automatically once cleared."
                                },
                                positiveButtonText = "Got it",
                                positiveAction = { onClose() }
                            )
                        } else {
                            val syncedTierId = outcome?.tierId ?: targetTierId
                            val activeTier = SubscriptionManager.getTierInfo(syncedTierId)
                            SubscriptionSuccessDialogHelper.showTierClaimSuccessDialog(context, activeTier) {
                                onSubscribed(syncedTierId)
                            }
                        }
                    } else {
                        val err = result.exceptionOrNull()
                        if (err !is GooglePlayBillingManager.UserCanceledException) {
                            Toast.makeText(
                                context,
                                UiErrorFormatter.toUserMessage(err, "Could not complete checkout. Please try again."),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }

        btnRestorePurchases?.setOnClickListener {
            paywallLoadingOverlay.findViewById<TextView>(R.id.loadingText)?.text =
                "Checking Google Play purchases..."
            paywallLoadingOverlay.visibility = View.VISIBLE
            btnPaywallCta.isEnabled = false
            btnClosePaywall.isEnabled = false
            btnRestorePurchases.isEnabled = false

            scope.launch {
                try {
                    val restoreRes = GooglePlayBillingManager.restorePurchases(context)
                    paywallLoadingOverlay.visibility = View.GONE
                    btnPaywallCta.isEnabled = true
                    btnClosePaywall.isEnabled = true
                    btnRestorePurchases.isEnabled = true

                    if (restoreRes.isSuccess) {
                        val (count, restoredTier) = restoreRes.getOrNull() ?: (0 to null)
                        if (count > 0 && !restoredTier.isNullOrBlank()) {
                            Toast.makeText(context, "Subscription restored.", Toast.LENGTH_SHORT).show()
                            onSubscribed(restoredTier)
                        } else {
                            Toast.makeText(
                                context,
                                "No active Google Play subscription found.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        Toast.makeText(
                            context,
                            UiErrorFormatter.toUserMessage(
                                restoreRes.exceptionOrNull(),
                                "Could not restore purchases."
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) return@launch
                    paywallLoadingOverlay.visibility = View.GONE
                    btnPaywallCta.isEnabled = true
                    btnClosePaywall.isEnabled = true
                    btnRestorePurchases.isEnabled = true
                    Toast.makeText(
                        context,
                        UiErrorFormatter.toUserMessage(e, "Could not restore purchases."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        // Refresh live tier configs from Supabase and live Google Play offers
        scope.launch {
            try {
                SubscriptionManager.fetchLiveTierConfigs(context)
                adapter.updateTiers(buildLiveTiers())
                updateSelectedState(viewPagerCards.currentItem)
                refreshLivePlayOffers()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

