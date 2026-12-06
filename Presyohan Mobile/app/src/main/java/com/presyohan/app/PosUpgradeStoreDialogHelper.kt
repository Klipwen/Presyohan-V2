package com.presyohan.app

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Single gateway for [ Upgrade Store ] actions in HomeActivity and ManageStoreActivity.
 *
 * Handles all 4 distinct owner scenarios cleanly using live Admin tier configs & max_pos_stores:
 * 1. Free / Pro owner upgrading their first store -> Upgrade to VIP POS dialog (VIP / Multi / Chain options)
 * 2. VIP Single owner (1/1 full) upgrading a 2nd store -> Dedicated "Upgrade to VIP Multi" dialog (+ swap option)
 * 3. VIP Multi owner (N/N full) upgrading another store -> Dedicated "Upgrade to VIP Chain" dialog (+ swap option)
 * 4. VIP / Multi / Chain owner with open slot or managing active store -> Activate & Open POS / Manage Slots dialog
 */
object PosUpgradeStoreDialogHelper {

    fun openUpgradeStoreFlow(
        activity: Activity,
        scope: CoroutineScope,
        storeId: String,
        storeName: String,
        branchName: String?,
        userRole: String,
        openSlotManagerEvenIfUpgraded: Boolean = false
    ) {
        if (storeId.isBlank()) return

        scope.launch {
            try {
                SubscriptionManager.fetchLiveTierConfigs(activity)
            } catch (_: Exception) {}

            val summary = SubscriptionManager.fetchOwnerPosSlotSummary()
            if (activity.isFinishing || activity.isDestroyed) return@launch

            if (summary == null) {
                Toast.makeText(
                    activity,
                    "Could not check plan. Try again.",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }

            val thisStore = summary.stores.firstOrNull { it.id == storeId }
            val isAlreadyUpgraded = thisStore?.is_pos_upgraded == true

            // Fast-path from Store Details menu when this store is already upgraded
            if (isAlreadyUpgraded && !openSlotManagerEvenIfUpgraded) {
                launchPosHome(activity, storeId, storeName, branchName, userRole)
                return@launch
            }

            showContextualUpgradeDialog(
                activity = activity,
                scope = scope,
                initialSummary = summary,
                currentStoreId = storeId,
                currentStoreName = storeName,
                currentBranchName = branchName,
                userRole = userRole
            )
        }
    }

    private fun showContextualUpgradeDialog(
        activity: Activity,
        scope: CoroutineScope,
        initialSummary: OwnerPosSlotSummary,
        currentStoreId: String,
        currentStoreName: String,
        currentBranchName: String?,
        userRole: String
    ) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_pos_upgrade_slots, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.94).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val tvTitle = view.findViewById<TextView>(R.id.tvUpgradeSlotsTitle)
        val tvPlanLabel = view.findViewById<TextView>(R.id.tvUpgradePlanLabel)
        val tvSlotsCount = view.findViewById<TextView>(R.id.tvUpgradeSlotsCount)
        val tvSlotsHint = view.findViewById<TextView>(R.id.tvUpgradeSlotsHint)

        val sectionVipPreview = view.findViewById<LinearLayout>(R.id.sectionVipPlansPreview)
        val tvVipHeading = view.findViewById<TextView>(R.id.tvVipPlansSectionHeading)
        val llVipRows = view.findViewById<LinearLayout>(R.id.llVipPlanRows)

        val sectionSlots = view.findViewById<LinearLayout>(R.id.sectionPosStoreSlots)
        val tvSlotsHeading = view.findViewById<TextView>(R.id.tvPosSlotsSectionHeading)
        val llStoreRows = view.findViewById<LinearLayout>(R.id.llPosSlotStoreRows)
        val tvInlineUpgradeLink = view.findViewById<TextView>(R.id.tvInlineUpgradePlanLink)

        val btnClose = view.findViewById<ImageView>(R.id.btnCloseUpgradeSlots)
        val btnSecondary = view.findViewById<AppCompatButton>(R.id.btnUpgradeSecondary)
        val btnPrimary = view.findViewById<AppCompatButton>(R.id.btnUpgradePrimary)

        var currentSummary = initialSummary
        var isToggling = false

        fun openPaywallForTier(tierId: String) {
            dialog.dismiss()
            SubscriptionPaywallActivity.launch(activity, tierId)
        }

        fun bindSummary(summary: OwnerPosSlotSummary) {
            currentSummary = summary
            val tierId = summary.tier_id.lowercase().trim()
            val currentTierInfo = SubscriptionManager.getTierInfo(tierId)
            val hasPosEntitlement = summary.is_unlimited || summary.max_pos_stores > 0
            val currentStoreSlot = summary.stores.firstOrNull { it.id == currentStoreId }
            val currentStoreUpgraded = currentStoreSlot?.is_pos_upgraded == true
            val isFullAndNotUpgraded = hasPosEntitlement && !currentStoreUpgraded && !summary.is_unlimited && summary.remaining_slots <= 0

            val vipSingle = SubscriptionManager.TIER_VIP
            val vipMulti = SubscriptionManager.TIER_VIP_MULTI
            val vipChain = SubscriptionManager.TIER_VIP_CHAIN

            tvPlanLabel.text = "Current Plan: ${currentTierInfo.name.uppercase()}"

            // =================================================================
            // CASE 1: Free or Pro Owner -> Upgrade 1st Store to VIP POS
            // =================================================================
            if (!hasPosEntitlement) {
                tvTitle.text = "Upgrade Store to POS"
                tvSlotsCount.text = "Unlock POS for $currentStoreName"
                tvSlotsHint.text =
                    "Turn $currentStoreName into a full POS store with Counter Checkout, Live Inventory, Lista Utang, Store Expenses, Digital Receipts, and Sales Reports."

                sectionVipPreview.visibility = View.VISIBLE
                tvVipHeading.text = "Choose a VIP POS Plan (Tap any plan)"
                renderVipPlanCards(
                    activity = activity,
                    container = llVipRows,
                    tiers = listOf(vipSingle, vipMulti, vipChain),
                    highlightedTierId = "vip",
                    onSelectTier = { openPaywallForTier(it) }
                )

                sectionSlots.visibility = View.GONE
                tvInlineUpgradeLink.visibility = View.GONE

                btnSecondary.text = "Not Now"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                btnPrimary.text = "Upgrade to ${vipSingle.name} (${vipSingle.effectivePriceText}/mo)"
                btnPrimary.setOnClickListener { openPaywallForTier("vip") }
                return
            }

            // =================================================================
            // CASE 2: VIP Single Owner (1/1 Full) -> Upgrading a 2nd Store -> VIP Multi
            // =================================================================
            if (isFullAndNotUpgraded && tierId == "vip") {
                val activeStoreName = summary.stores.firstOrNull { it.is_pos_upgraded }?.name ?: "another store"
                val multiCapLabel = SubscriptionManager.formatPosSlotsLabel(vipMulti.maxPosStores)

                tvTitle.text = "Upgrade to ${vipMulti.name}"
                tvSlotsCount.text = "${summary.upgraded_count} of ${summary.max_pos_stores} POS Store Active"
                tvSlotsHint.text =
                    "Your ${currentTierInfo.name} plan is already active on $activeStoreName. Upgrade to ${vipMulti.name} ($multiCapLabel) to run POS on $currentStoreName too, or swap your active store below."

                sectionVipPreview.visibility = View.VISIBLE
                tvVipHeading.text = "Upgrade for More POS Stores"
                renderVipPlanCards(
                    activity = activity,
                    container = llVipRows,
                    tiers = listOf(vipMulti, vipChain),
                    highlightedTierId = "vip_multi",
                    onSelectTier = { openPaywallForTier(it) }
                )

                sectionSlots.visibility = View.VISIBLE
                tvSlotsHeading.text = "Or Swap Your Active Store Slot"
                tvInlineUpgradeLink.visibility = View.GONE
                renderStoreSlotToggles(
                    activity = activity,
                    scope = scope,
                    dialog = dialog,
                    container = llStoreRows,
                    summary = summary,
                    currentStoreId = currentStoreId,
                    isTogglingRef = { isToggling },
                    setToggling = { isToggling = it },
                    onUpdated = { bindSummary(it) }
                )

                btnSecondary.text = "Close"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                btnPrimary.text = "Upgrade to ${vipMulti.name} (${vipMulti.effectivePriceText}/mo)"
                btnPrimary.setOnClickListener { openPaywallForTier("vip_multi") }
                return
            }

            // =================================================================
            // CASE 3: VIP Multi Owner (N/N Full) -> Upgrading Another Store -> VIP Chain
            // =================================================================
            if (isFullAndNotUpgraded && tierId == "vip_multi") {
                tvTitle.text = "Upgrade to ${vipChain.name}"
                tvSlotsCount.text = "${summary.upgraded_count} of ${summary.max_pos_stores} POS Slots Used"
                tvSlotsHint.text =
                    "All ${summary.max_pos_stores} POS slots on your ${currentTierInfo.name} plan are currently active. Upgrade to ${vipChain.name} for Unlimited POS Stores and automatic POS unlock on every new branch, or turn off another store below."

                sectionVipPreview.visibility = View.VISIBLE
                tvVipHeading.text = "Unlock Unlimited POS Branches"
                renderVipPlanCards(
                    activity = activity,
                    container = llVipRows,
                    tiers = listOf(vipChain),
                    highlightedTierId = "vip_chain",
                    onSelectTier = { openPaywallForTier(it) }
                )

                sectionSlots.visibility = View.VISIBLE
                tvSlotsHeading.text = "Or Turn Off a Store to Free a Slot"
                tvInlineUpgradeLink.visibility = View.GONE
                renderStoreSlotToggles(
                    activity = activity,
                    scope = scope,
                    dialog = dialog,
                    container = llStoreRows,
                    summary = summary,
                    currentStoreId = currentStoreId,
                    isTogglingRef = { isToggling },
                    setToggling = { isToggling = it },
                    onUpdated = { bindSummary(it) }
                )

                btnSecondary.text = "Close"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                btnPrimary.text = "Upgrade to ${vipChain.name} (${vipChain.effectivePriceText}/mo)"
                btnPrimary.setOnClickListener { openPaywallForTier("vip_chain") }
                return
            }

            // =================================================================
            // CASE 4: Has Open POS Slot OR Managing Already-Upgraded Store Slots
            // =================================================================
            tvTitle.text = if (currentStoreUpgraded) {
                "Manage POS Store Slots"
            } else {
                "Activate POS for $currentStoreName"
            }

            tvSlotsCount.text = if (summary.is_unlimited) {
                "${summary.upgraded_count} Upgraded Stores (Unlimited)"
            } else {
                "${summary.upgraded_count} of ${summary.max_pos_stores} POS Slots Active"
            }

            tvSlotsHint.text = if (currentStoreUpgraded) {
                "$currentStoreName is running in POS mode. Open POS or adjust which stores use your slots below."
            } else {
                "You have an available POS slot. Activate POS on $currentStoreName to enable Counter Checkout, Live Inventory, and Lista Ledger."
            }

            sectionVipPreview.visibility = View.GONE
            sectionSlots.visibility = View.VISIBLE
            tvSlotsHeading.text = "Your Stores"

            renderStoreSlotToggles(
                activity = activity,
                scope = scope,
                dialog = dialog,
                container = llStoreRows,
                summary = summary,
                currentStoreId = currentStoreId,
                isTogglingRef = { isToggling },
                setToggling = { isToggling = it },
                onUpdated = { bindSummary(it) }
            )

            // Subtle upgrade link for VIP Single / VIP Multi owners managing slots
            if (!summary.is_unlimited && (tierId == "vip" || tierId == "vip_multi")) {
                val nextTier = if (tierId == "vip") vipMulti else vipChain
                tvInlineUpgradeLink.visibility = View.VISIBLE
                tvInlineUpgradeLink.text =
                    "Need POS on more stores? Upgrade to ${nextTier.name} (${SubscriptionManager.formatPosSlotsLabel(nextTier.maxPosStores)})"
                tvInlineUpgradeLink.setOnClickListener { openPaywallForTier(nextTier.id) }
            } else {
                tvInlineUpgradeLink.visibility = View.GONE
            }

            if (currentStoreUpgraded) {
                btnSecondary.text = "Close"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                btnPrimary.text = "Open POS"
                btnPrimary.setOnClickListener {
                    dialog.dismiss()
                    launchPosHome(activity, currentStoreId, currentStoreName, currentBranchName, userRole)
                }
            } else {
                btnSecondary.text = "Cancel"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                btnPrimary.text = "Activate & Open POS"
                btnPrimary.setOnClickListener {
                    if (isToggling) return@setOnClickListener
                    isToggling = true
                    btnPrimary.isEnabled = false
                    btnPrimary.text = "Activating..."
                    scope.launch {
                        val res = SubscriptionManager.toggleStorePosUpgrade(currentStoreId, true)
                        isToggling = false
                        if (activity.isFinishing || activity.isDestroyed) return@launch
                        if (res.isSuccess) {
                            dialog.dismiss()
                            launchPosHome(activity, currentStoreId, currentStoreName, currentBranchName, userRole)
                        } else {
                            btnPrimary.isEnabled = true
                            btnPrimary.text = "Activate & Open POS"
                            Toast.makeText(
                                activity,
                                UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not activate POS."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        bindSummary(initialSummary)
        dialog.show()
    }

    private fun renderStoreSlotToggles(
        activity: Activity,
        scope: CoroutineScope,
        dialog: Dialog,
        container: LinearLayout,
        summary: OwnerPosSlotSummary,
        currentStoreId: String,
        isTogglingRef: () -> Boolean,
        setToggling: (Boolean) -> Unit,
        onUpdated: (OwnerPosSlotSummary) -> Unit
    ) {
        container.removeAllViews()
        val dp = activity.resources.displayMetrics.density
        val orderedStores = summary.stores.sortedWith(
            compareByDescending<PosStoreSlotItem> { it.id == currentStoreId }
                .thenByDescending { it.is_pos_upgraded }
                .thenBy { it.name.lowercase() }
        )

        orderedStores.forEach { storeSlot ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_pos_product_card)
                setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * dp).toInt() }
            }

            val leftCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvName = TextView(activity).apply {
                val tag = if (storeSlot.id == currentStoreId) " (This Store)" else ""
                text = "${storeSlot.name}$tag"
                setTextColor(Color.parseColor("#023047"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            }
            val tvSub = TextView(activity).apply {
                val branchText = storeSlot.branch?.takeIf { it.isNotBlank() } ?: "Main Branch"
                val stateText = if (storeSlot.is_pos_upgraded) "POS Active" else "Standard Price List"
                text = "$branchText  |  $stateText"
                setTextColor(
                    if (storeSlot.is_pos_upgraded) ContextCompat.getColor(activity, R.color.presyo_teal)
                    else Color.parseColor("#64748B")
                )
                textSize = 11f
            }
            leftCol.addView(tvName)
            leftCol.addView(tvSub)

            val btnToggle = AppCompatButton(activity).apply {
                val enableTarget = !storeSlot.is_pos_upgraded
                text = if (storeSlot.is_pos_upgraded) "POS ON" else "Enable"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (storeSlot.is_pos_upgraded) Color.WHITE else Color.parseColor("#023047"))
                setBackgroundResource(
                    if (storeSlot.is_pos_upgraded) R.drawable.bg_pos_pill_active
                    else R.drawable.bg_pos_pill_inactive
                )
                setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (32 * dp).toInt()
                )
                setOnClickListener {
                    if (isTogglingRef()) return@setOnClickListener
                    if (enableTarget && !summary.is_unlimited && summary.remaining_slots <= 0) {
                        Toast.makeText(
                            activity,
                            "POS slots full. Turn off a store first.",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    setToggling(true)
                    text = "..."
                    scope.launch {
                        val res = SubscriptionManager.toggleStorePosUpgrade(storeSlot.id, enableTarget)
                        setToggling(false)
                        if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@launch
                        if (res.isSuccess) {
                            onUpdated(res.getOrThrow())
                            Toast.makeText(
                                activity,
                                if (enableTarget) "POS turned on." else "Switched to Standard.",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            onUpdated(summary)
                            Toast.makeText(
                                activity,
                                UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not update store."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }

            row.addView(leftCol)
            row.addView(btnToggle)
            container.addView(row)
        }
    }

    private fun renderVipPlanCards(
        activity: Activity,
        container: LinearLayout,
        tiers: List<SubscriptionTierInfo>,
        highlightedTierId: String,
        onSelectTier: (String) -> Unit
    ) {
        container.removeAllViews()
        val dp = activity.resources.displayMetrics.density
        tiers.forEach { tier ->
            val isHighlighted = tier.id.equals(highlightedTierId, ignoreCase = true)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(if (isHighlighted) R.drawable.bg_pos_hero_card else R.drawable.bg_pos_product_card)
                setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * dp).toInt() }
                setOnClickListener { onSelectTier(tier.id) }
            }

            val leftCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvName = TextView(activity).apply {
                val badge = if (isHighlighted && tiers.size > 1) "  (Recommended)" else ""
                text = "${tier.name}$badge"
                setTextColor(Color.parseColor("#023047"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            }
            val tvCap = TextView(activity).apply {
                text = SubscriptionManager.formatPosSlotsLabel(tier.maxPosStores)
                setTextColor(ContextCompat.getColor(activity, R.color.presyo_teal))
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
            }
            val tvDesc = TextView(activity).apply {
                text = tier.description
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11f
                maxLines = 2
            }
            leftCol.addView(tvName)
            leftCol.addView(tvCap)
            leftCol.addView(tvDesc)

            val tvPrice = TextView(activity).apply {
                text = "${tier.effectivePriceText}/mo"
                setTextColor(ContextCompat.getColor(activity, R.color.presyo_orange))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setPadding((8 * dp).toInt(), 0, 0, 0)
            }

            row.addView(leftCol)
            row.addView(tvPrice)
            container.addView(row)
        }
    }

    fun launchPosHome(
        activity: Activity,
        storeId: String,
        storeName: String,
        branchName: String?,
        userRole: String
    ) {
        val intent = Intent(activity, PosHomeActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("branchName", branchName ?: "")
            putExtra("userRole", userRole)
        }
        activity.startActivity(intent)
    }
}
