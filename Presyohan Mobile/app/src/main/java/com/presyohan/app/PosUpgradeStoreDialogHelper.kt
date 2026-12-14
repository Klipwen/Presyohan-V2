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
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Guided 2-step Store POS Upgrade dialog with anti-abuse permanent slot locking.
 *
 * Scenarios handled:
 * 1. Free / Pro owner -> Choose a VIP POS plan.
 * 2. VIP Single / VIP Multi with all slots used -> Read-only list of locked upgraded stores + Upgrade plan CTA.
 * 3. VIP owner with available slot(s):
 *    - Step 1 ("Choose Store to Upgrade"): Pre-selects current store, asks if they want to pick another store.
 *    - Step 2 ("Confirm POS Store Upgrade"): Selected store summary + "Locked to This Store" notice + checkbox.
 * 4. Already-upgraded store slot viewer -> Read-only locked status (+ Step 1 picker if open slots & Standard stores exist).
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
            // 1. Validate store creator eligibility first (clear friendly dialog for co-owners!)
            val eligibility = PosRepository.fetchStoreUpgradeEligibility(storeId)
            if (activity.isFinishing || activity.isDestroyed) return@launch

            if (eligibility != null && !eligibility.isStoreCreator && !eligibility.isPosUpgraded) {
                showCreatorRequiredDialog(
                    activity = activity,
                    storeName = storeName,
                    creatorName = eligibility.creatorName
                )
                return@launch
            }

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
            val isAlreadyUpgraded = thisStore?.is_pos_upgraded == true || eligibility?.isPosUpgraded == true

            if (isAlreadyUpgraded && !openSlotManagerEvenIfUpgraded) {
                val switchRes = PosRepository.setStoreActiveMode(storeId, "pos")
                if (switchRes.isSuccess) {
                    launchPosHome(activity, storeId, storeName, branchName, userRole)
                } else {
                    Toast.makeText(
                        activity,
                        UiErrorFormatter.toUserMessage(switchRes.exceptionOrNull(), "Could not switch to POS Mode."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return@launch
            }

            val livePlayOffers = if (SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING) {
                runCatching {
                    GooglePlayBillingManager.queryLiveOffers(activity, isYearly = false)
                }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            if (activity.isFinishing || activity.isDestroyed) return@launch

            showGuidedUpgradeDialog(
                activity = activity,
                scope = scope,
                initialSummary = summary,
                currentStoreId = storeId,
                currentStoreName = storeName,
                currentBranchName = branchName,
                userRole = userRole,
                livePlayOffers = livePlayOffers
            )
        }
    }

    private fun showCreatorRequiredDialog(
        activity: Activity,
        storeName: String,
        creatorName: String
    ) {
        ReusableDialogHelper.showCustomDialog(
            context = activity,
            title = "Store Creator Required",
            message = "Only the owner who created \"$storeName\" ($creatorName) can upgrade this store to POS mode.\n\nPlease ask $creatorName to upgrade this store from their account.",
            positiveButtonText = "Got It",
            positiveAction = {},
            negativeButtonText = ""
        )
    }

    private fun showGuidedUpgradeDialog(
        activity: Activity,
        scope: CoroutineScope,
        initialSummary: OwnerPosSlotSummary,
        currentStoreId: String,
        currentStoreName: String,
        currentBranchName: String?,
        userRole: String,
        livePlayOffers: Map<String, GooglePlayBillingManager.LivePlayOffer> = emptyMap()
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
        val layoutBanner = view.findViewById<LinearLayout>(R.id.layoutUpgradeBanner)
        val tvPlanLabel = view.findViewById<TextView>(R.id.tvUpgradePlanLabel)
        val tvSlotsCount = view.findViewById<TextView>(R.id.tvUpgradeSlotsCount)
        val tvSlotsHint = view.findViewById<TextView>(R.id.tvUpgradeSlotsHint)

        val sectionVipPreview = view.findViewById<LinearLayout>(R.id.sectionVipPlansPreview)
        val tvVipHeading = view.findViewById<TextView>(R.id.tvVipPlansSectionHeading)
        val llVipRows = view.findViewById<LinearLayout>(R.id.llVipPlanRows)

        val sectionSlots = view.findViewById<LinearLayout>(R.id.sectionPosStoreSlots)
        val tvSlotsHeading = view.findViewById<TextView>(R.id.tvPosSlotsSectionHeading)
        val tvSlotsSubPrompt = view.findViewById<TextView>(R.id.tvPosSlotsSubPrompt)
        val llStoreRows = view.findViewById<LinearLayout>(R.id.llPosSlotStoreRows)
        val tvInlineUpgradeLink = view.findViewById<TextView>(R.id.tvInlineUpgradePlanLink)

        val sectionConfirm = view.findViewById<LinearLayout>(R.id.sectionPosConfirmStep)
        val ivConfirmIcon = view.findViewById<ImageView>(R.id.ivConfirmStoreIcon)
        val tvConfirmName = view.findViewById<TextView>(R.id.tvConfirmStoreName)
        val tvConfirmBranchType = view.findViewById<TextView>(R.id.tvConfirmStoreBranchType)
        val tvConfirmSlotAssign = view.findViewById<TextView>(R.id.tvConfirmSlotAssignment)
        val tvConfirmBullet1 = view.findViewById<TextView>(R.id.tvConfirmLockBullet1)
        val cbConfirmLock = view.findViewById<CheckBox>(R.id.cbConfirmPosLock)

        val btnClose = view.findViewById<ImageView>(R.id.btnCloseUpgradeSlots)
        val btnSecondary = view.findViewById<AppCompatButton>(R.id.btnUpgradeSecondary)
        val btnPrimary = view.findViewById<AppCompatButton>(R.id.btnUpgradePrimary)

        var currentSummary = initialSummary
        var selectedStoreId: String? = null
        var isConfirmStep = false
        var isActivating = false

        fun openPaywallForTier(tierId: String) {
            dialog.dismiss()
            SubscriptionPaywallActivity.launch(activity, tierId)
        }

        fun setPrimaryEnabled(enabled: Boolean) {
            btnPrimary.isEnabled = enabled
            btnPrimary.alpha = if (enabled) 1.0f else 0.45f
        }

        fun renderState() {
            val summary = currentSummary
            val tierId = summary.tier_id.lowercase().trim()
            val currentTierInfo = SubscriptionManager.getTierInfo(tierId)
            val hasPosEntitlement = summary.is_unlimited || summary.max_pos_stores > 0
            val hasOpenSlot = summary.is_unlimited || summary.remaining_slots > 0
            val standardStores = summary.stores.filter { !it.is_pos_upgraded }
            val currentStoreSlot = summary.stores.firstOrNull { it.id == currentStoreId }
            val currentStoreUpgraded = currentStoreSlot?.is_pos_upgraded == true

            val vipSingle = SubscriptionManager.TIER_VIP
            val vipMulti = SubscriptionManager.TIER_VIP_MULTI
            val vipChain = SubscriptionManager.TIER_VIP_CHAIN

            // Ensure selectedStoreId defaults cleanly to current store if eligible, else first eligible Standard store
            if (selectedStoreId != null && standardStores.none { it.id == selectedStoreId }) {
                selectedStoreId = null
            }
            if (selectedStoreId == null && hasOpenSlot && standardStores.isNotEmpty()) {
                selectedStoreId = standardStores.firstOrNull { it.id == currentStoreId }?.id
                    ?: standardStores.first().id
            }

            // =================================================================
            // STEP 2: FINAL PERMANENT LOCK CONFIRMATION
            // =================================================================
            if (isConfirmStep && hasPosEntitlement && hasOpenSlot) {
                val chosen = standardStores.firstOrNull { it.id == selectedStoreId }
                if (chosen == null) {
                    isConfirmStep = false
                    renderState()
                    return
                }

                tvTitle.text = "Confirm POS Store Upgrade"
                layoutBanner.visibility = View.GONE
                sectionVipPreview.visibility = View.GONE
                sectionSlots.visibility = View.GONE
                sectionConfirm.visibility = View.VISIBLE

                val branchLabel = chosen.branch?.takeIf { it.isNotBlank() } ?: "Main Branch"
                val typeLabel = chosen.type?.takeIf { it.isNotBlank() } ?: "General Store"

                ivConfirmIcon.setImageResource(R.drawable.icon_store)
                tvConfirmName.text = chosen.name
                tvConfirmBranchType.text = "$branchLabel  |  $typeLabel"
                tvConfirmSlotAssign.text = if (summary.is_unlimited) {
                    "Unlimited VIP Chain POS Slot"
                } else {
                    "1 POS Slot Will Be Assigned (${summary.remaining_slots} available)"
                }
                tvConfirmBullet1.text = "- POS mode will stay locked to ${chosen.name} ($branchLabel)."

                cbConfirmLock.setOnCheckedChangeListener(null)
                cbConfirmLock.isChecked = false
                cbConfirmLock.text = "I confirm ${chosen.name} is the store I want to upgrade."
                setPrimaryEnabled(false)

                cbConfirmLock.setOnCheckedChangeListener { _, isChecked ->
                    if (!isActivating) {
                        setPrimaryEnabled(isChecked)
                    }
                }

                btnSecondary.text = "Change Store"
                btnSecondary.isEnabled = true
                btnSecondary.setOnClickListener {
                    if (isActivating) return@setOnClickListener
                    isConfirmStep = false
                    renderState()
                }

                btnPrimary.text = "Confirm & Activate POS"
                btnPrimary.setOnClickListener {
                    if (isActivating || !cbConfirmLock.isChecked) return@setOnClickListener
                    isActivating = true
                    setPrimaryEnabled(false)
                    btnSecondary.isEnabled = false
                    btnPrimary.text = "Activating..."

                    scope.launch {
                        val res = SubscriptionManager.toggleStorePosUpgrade(chosen.id, true)
                        isActivating = false
                        if (activity.isFinishing || activity.isDestroyed) return@launch
                        if (res.isSuccess) {
                            dialog.dismiss()
                            Toast.makeText(activity, "POS activated for ${chosen.name}.", Toast.LENGTH_SHORT).show()
                            launchPosHome(activity, chosen.id, chosen.name, chosen.branch, userRole)
                        } else {
                            btnSecondary.isEnabled = true
                            setPrimaryEnabled(cbConfirmLock.isChecked)
                            btnPrimary.text = "Confirm & Activate POS"
                            Toast.makeText(
                                activity,
                                UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not activate POS."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                return
            }

            // Default Step 1 / Plan / Full visibility
            layoutBanner.visibility = View.VISIBLE
            sectionConfirm.visibility = View.GONE
            setPrimaryEnabled(true)
            btnSecondary.isEnabled = true
            tvPlanLabel.text = "Current Plan: ${currentTierInfo.name.uppercase()}"

            // =================================================================
            // CASE 1: Free or Pro Owner -> Choose a VIP POS Plan
            // =================================================================
            if (!hasPosEntitlement) {
                tvTitle.text = "Upgrade Store to POS"
                tvSlotsCount.text = "Unlock POS for $currentStoreName"
                tvSlotsHint.text =
                    "Turn $currentStoreName into a full POS store with Counter Checkout, Live Inventory, Lista Utang, Store Expenses, and Sales Reports."

                sectionVipPreview.visibility = View.VISIBLE
                tvVipHeading.text = "Choose a VIP POS Plan"
                renderVipPlanCards(
                    activity = activity,
                    container = llVipRows,
                    tiers = listOf(vipSingle, vipMulti, vipChain),
                    highlightedTierId = "vip",
                    livePlayOffers = livePlayOffers,
                    onSelectTier = { openPaywallForTier(it) }
                )

                sectionSlots.visibility = View.GONE
                tvInlineUpgradeLink.visibility = View.GONE

                btnSecondary.text = "Not Now"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                val vipSingleDisplay = SubscriptionManager.resolvePlanDisplay(
                    tier = vipSingle,
                    liveOffer = livePlayOffers[vipSingle.id],
                    isYearly = false
                )
                btnPrimary.text = "Upgrade to ${vipSingle.name} (${vipSingleDisplay.priceText}/mo)"
                btnPrimary.setOnClickListener { openPaywallForTier("vip") }
                return
            }

            // =================================================================
            // CASE 2: All POS Slots Used (Locked - Read-Only + Upgrade CTA)
            // =================================================================
            if (!hasOpenSlot) {
                val nextTier = if (tierId == "vip") vipMulti else vipChain
                val nextTiers = if (tierId == "vip") listOf(vipMulti, vipChain) else listOf(vipChain)

                tvTitle.text = if (currentStoreUpgraded) "POS Plan & Store Slots" else "All POS Slots Used"
                tvSlotsCount.text = "${summary.upgraded_count} of ${summary.max_pos_stores} POS ${if (summary.max_pos_stores == 1) "Store" else "Stores"} Active"
                tvSlotsHint.text = if (currentStoreUpgraded) {
                    "$currentStoreName has an active POS slot locked to this store. Upgrade your VIP plan to add POS to more branches."
                } else {
                    "Your POS ${if (summary.max_pos_stores == 1) "slot is" else "slots are"} already locked to your active POS store(s). Upgrade to ${nextTier.name} to activate POS on $currentStoreName."
                }

                sectionVipPreview.visibility = View.VISIBLE
                tvVipHeading.text = "Upgrade for More POS Stores"
                renderVipPlanCards(
                    activity = activity,
                    container = llVipRows,
                    tiers = nextTiers,
                    highlightedTierId = nextTier.id,
                    livePlayOffers = livePlayOffers,
                    onSelectTier = { openPaywallForTier(it) }
                )

                sectionSlots.visibility = View.VISIBLE
                tvSlotsHeading.text = "Active POS Stores (Locked)"
                tvSlotsSubPrompt.visibility = View.VISIBLE
                tvSlotsSubPrompt.text = "Upgraded POS stores stay locked to prevent switching slots between branches."
                tvInlineUpgradeLink.visibility = View.GONE

                renderStoreSelectionRows(
                    activity = activity,
                    container = llStoreRows,
                    stores = summary.stores.filter { it.is_pos_upgraded },
                    currentStoreId = currentStoreId,
                    selectedStoreId = null,
                    selectable = false,
                    onSelect = {}
                )

                btnSecondary.text = "Close"
                btnSecondary.setOnClickListener { dialog.dismiss() }

                if (currentStoreUpgraded) {
                    btnPrimary.text = "Upgrade to ${nextTier.name}"
                    btnPrimary.setOnClickListener { openPaywallForTier(nextTier.id) }
                } else {
                    val nextDisplay = SubscriptionManager.resolvePlanDisplay(
                        tier = nextTier,
                        liveOffer = livePlayOffers[nextTier.id],
                        isYearly = false
                    )
                    btnPrimary.text = "Upgrade to ${nextTier.name} (${nextDisplay.priceText}/mo)"
                    btnPrimary.setOnClickListener { openPaywallForTier(nextTier.id) }
                }
                return
            }

            // =================================================================
            // CASE 3: Has Open POS Slot(s) -> Step 1 Store Picker (or All Upgraded Status)
            // =================================================================
            sectionVipPreview.visibility = View.GONE
            sectionSlots.visibility = View.VISIBLE

            if (standardStores.isEmpty()) {
                // Every store owned by this user is already upgraded!
                tvTitle.text = "POS Store Status"
                tvSlotsCount.text = if (summary.is_unlimited) {
                    "${summary.upgraded_count} Upgraded Stores (Unlimited)"
                } else {
                    "${summary.upgraded_count} of ${summary.max_pos_stores} POS Slots Active"
                }
                tvSlotsHint.text = "All of your stores are already running in Upgraded POS mode."
                tvSlotsHeading.text = "Upgraded POS Stores"
                tvSlotsSubPrompt.visibility = View.GONE

                renderStoreSelectionRows(
                    activity = activity,
                    container = llStoreRows,
                    stores = summary.stores,
                    currentStoreId = currentStoreId,
                    selectedStoreId = null,
                    selectable = false,
                    onSelect = {}
                )

                tvInlineUpgradeLink.visibility = View.GONE
                btnSecondary.text = "Close"
                btnSecondary.setOnClickListener { dialog.dismiss() }
                btnPrimary.text = "Open POS"
                btnPrimary.setOnClickListener {
                    dialog.dismiss()
                    launchPosHome(activity, currentStoreId, currentStoreName, currentBranchName, userRole)
                }
                return
            }

            // Step 1: Guided Store Selection
            tvTitle.text = "Upgrade Store to POS"
            tvSlotsCount.text = if (summary.is_unlimited) {
                "Unlimited POS Slots Available"
            } else {
                "${summary.remaining_slots} POS ${if (summary.remaining_slots == 1) "Slot" else "Slots"} Available"
            }
            tvSlotsHint.text =
                "Verify the store you want to upgrade below. Once activated, POS stays locked to that store."

            tvSlotsHeading.text = "Choose Store to Upgrade"
            tvSlotsSubPrompt.visibility = View.VISIBLE
            tvSlotsSubPrompt.text = if (standardStores.size > 1) {
                "Want to upgrade a different store instead? Tap any Standard store below."
            } else {
                "Review the selected store below, then tap Continue."
            }

            renderStoreSelectionRows(
                activity = activity,
                container = llStoreRows,
                stores = summary.stores,
                currentStoreId = currentStoreId,
                selectedStoreId = selectedStoreId,
                selectable = true,
                onSelect = { pickedId ->
                    selectedStoreId = pickedId
                    renderState()
                }
            )

            if (!summary.is_unlimited && (tierId == "vip" || tierId == "vip_multi")) {
                val nextTier = if (tierId == "vip") vipMulti else vipChain
                tvInlineUpgradeLink.visibility = View.VISIBLE
                tvInlineUpgradeLink.text =
                    "Need POS on more branches? Upgrade to ${nextTier.name} (${SubscriptionManager.formatPosSlotsLabel(nextTier.maxPosStores)})"
                tvInlineUpgradeLink.setOnClickListener { openPaywallForTier(nextTier.id) }
            } else {
                tvInlineUpgradeLink.visibility = View.GONE
            }

            btnSecondary.text = "Cancel"
            btnSecondary.setOnClickListener { dialog.dismiss() }

            btnPrimary.text = "Continue"
            setPrimaryEnabled(selectedStoreId != null)
            btnPrimary.setOnClickListener {
                if (selectedStoreId == null) {
                    Toast.makeText(activity, "Choose a store first.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                isConfirmStep = true
                renderState()
            }
        }

        btnClose.setOnClickListener { if (!isActivating) dialog.dismiss() }
        renderState()
        dialog.show()
    }

    private fun renderStoreSelectionRows(
        activity: Activity,
        container: LinearLayout,
        stores: List<PosStoreSlotItem>,
        currentStoreId: String,
        selectedStoreId: String?,
        selectable: Boolean,
        onSelect: (String) -> Unit
    ) {
        container.removeAllViews()
        val dp = activity.resources.displayMetrics.density
        val ordered = stores.sortedWith(
            compareByDescending<PosStoreSlotItem> { it.id == currentStoreId && !it.is_pos_upgraded }
                .thenBy { it.is_pos_upgraded }
                .thenBy { it.name.lowercase() }
        )

        ordered.forEach { store ->
            val isSelected = selectable && !store.is_pos_upgraded && store.id == selectedStoreId

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(
                    when {
                        isSelected -> R.drawable.bg_pos_hero_card
                        store.is_pos_upgraded -> R.drawable.bg_store_card_upgraded
                        else -> R.drawable.bg_pos_product_card
                    }
                )
                setPadding((12 * dp).toInt(), (11 * dp).toInt(), (12 * dp).toInt(), (11 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * dp).toInt() }
            }

            if (selectable && !store.is_pos_upgraded) {
                val radioRing = View(activity).apply {
                    setBackgroundResource(
                        if (isSelected) R.drawable.bg_pos_pill_active
                        else R.drawable.bg_pos_pill_inactive
                    )
                    layoutParams = LinearLayout.LayoutParams((16 * dp).toInt(), (16 * dp).toInt()).apply {
                        marginEnd = (10 * dp).toInt()
                    }
                }
                row.addView(radioRing)
            }

            val leftCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvName = TextView(activity).apply {
                val tag = if (store.id == currentStoreId) " (Current Store)" else ""
                text = "${store.name}$tag"
                setTextColor(Color.parseColor("#023047"))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
            }

            val branchText = store.branch?.takeIf { it.isNotBlank() } ?: "Main Branch"
            val typeText = store.type?.takeIf { it.isNotBlank() }
            val subLine = if (typeText != null) "$branchText  |  $typeText" else branchText

            val tvSub = TextView(activity).apply {
                text = subLine
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11.5f
            }
            leftCol.addView(tvName)
            leftCol.addView(tvSub)
            row.addView(leftCol)

            if (store.is_pos_upgraded) {
                val badge = TextView(activity).apply {
                    text = "POS ACTIVE"
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#B45309"))
                    setBackgroundResource(R.drawable.bg_store_upgraded_pill)
                    setPadding((9 * dp).toInt(), (4 * dp).toInt(), (9 * dp).toInt(), (4 * dp).toInt())
                }
                row.addView(badge)
            } else if (selectable) {
                val badge = TextView(activity).apply {
                    text = if (isSelected) "Selected" else "Standard"
                    textSize = 10.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(
                        if (isSelected) Color.WHITE
                        else Color.parseColor("#64748B")
                    )
                    setBackgroundResource(
                        if (isSelected) R.drawable.bg_pos_pill_active
                        else R.drawable.bg_pos_pill_inactive
                    )
                    setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
                }
                row.addView(badge)

                row.isClickable = true
                row.isFocusable = true
                row.setOnClickListener { onSelect(store.id) }
            }

            container.addView(row)
        }
    }

    private fun renderVipPlanCards(
        activity: Activity,
        container: LinearLayout,
        tiers: List<SubscriptionTierInfo>,
        highlightedTierId: String,
        livePlayOffers: Map<String, GooglePlayBillingManager.LivePlayOffer> = emptyMap(),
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

            val tierDisplay = SubscriptionManager.resolvePlanDisplay(
                tier = tier,
                liveOffer = livePlayOffers[tier.id],
                isYearly = false
            )
            val tvPrice = TextView(activity).apply {
                text = "${tierDisplay.priceText}/mo"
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
