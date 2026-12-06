package com.presyohan.app

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.viewpager2.widget.ViewPager2
import com.presyohan.app.adapter.PaywallCardAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Shared paywall controller used by both SubscriptionPaywallActivity and SubscriptionPaywallDialog.
 * Supports all 4 paid tiers (pro, vip, vip_multi, vip_chain) with live Admin pricing and POS slot counts.
 */
object PaywallUiController {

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
        val viewPagerCards = rootView.findViewById<ViewPager2>(R.id.viewPagerCards)
        val btnPaywallCta = rootView.findViewById<AppCompatButton>(R.id.btnPaywallCta)
        val tvPaywallFooterSubtitle = rootView.findViewById<TextView>(R.id.tvPaywallFooterSubtitle)
        val paywallLoadingOverlay = rootView.findViewById<View>(R.id.paywallLoadingOverlay)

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

            btnPaywallCta.backgroundTintList = ContextCompat.getColorStateList(
                context,
                if (isVip) R.color.presyo_teal else R.color.presyo_orange
            )

            val adminCta = tierInfo.ctaButtonText?.trim()
            btnPaywallCta.text = when {
                !adminCta.isNullOrBlank() -> adminCta
                tierInfo.trialDays > 0 -> "START ${tierInfo.trialDays}-DAY FREE TRIAL"
                else -> "UPGRADE TO ${tierInfo.name.uppercase()} (${tierInfo.effectivePriceText}/MO)"
            }

            tvPaywallFooterSubtitle.text = if (isVip) {
                "${SubscriptionManager.formatPosSlotsLabel(tierInfo.maxPosStores)}  |  Cancel Anytime"
            } else {
                "Cancel Anytime"
            }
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
                // Stage 3: Google Play Billing purchase flow will launch here.
                Toast.makeText(
                    context,
                    "Payments coming soon.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // Refresh live tier configs from Supabase so Admin edits appear immediately
        scope.launch {
            try {
                SubscriptionManager.fetchLiveTierConfigs(context)
                adapter.updateTiers(buildLiveTiers())
                updateSelectedState(viewPagerCards.currentItem)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

