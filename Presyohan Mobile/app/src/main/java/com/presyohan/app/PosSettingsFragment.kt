package com.presyohan.app

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Dedicated POS Store Settings screen (Tab 5 inside PosHomeActivity).
 *
 * - Owner: Full store settings, Default Low Stock Alert, VIP Plan / Locked Slot status,
 *   Switch to Standard View, Manage Store shortcuts, Pricelist Tools (Clone/Convert/Import/Paste-Code),
 *   and Delete/Leave Store.
 * - Manager & Sales Staff: Read-only Store Identity + Store Info & Stats (ZERO sales/profit/expenses)
 *   + Leave Store button only.
 */
class PosSettingsFragment : Fragment() {

    private var storeId: String = ""
    private var storeName: String = "Store"
    private var branchName: String? = null
    private var storeType: String? = null
    private var displayId: String? = null
    private var userRole: String = "employee"
    private var ownersCount: Int = 1
    private var defaultLowStockThreshold: Int = 10
    private var inventoryTrackingEnabled: Boolean = false
    private var isUpdatingInventorySwitch: Boolean = false
    private var isStoreCreator: Boolean = true
    private var storeCreatorName: String = "the store creator"
    private var storePlanTierInfo: SubscriptionTierInfo = SubscriptionManager.TIER_VIP
    private var storePlanExpiresAt: String? = null
    private var isStatsExpanded: Boolean = true
    private var pasteCountdownJob: Job? = null

    private val isOwner: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var tvStoreName: TextView
    private lateinit var tvStoreType: TextView
    private lateinit var tvStoreBranch: TextView
    private lateinit var tvRolePill: TextView
    private lateinit var btnQr: ImageView
    private lateinit var sectionOwnerIdentity: View
    private lateinit var cbMakePublic: CheckBox
    private lateinit var btnEditStore: AppCompatButton
    private lateinit var btnAddStaff: AppCompatButton

    private lateinit var btnToggleStats: View
    private lateinit var ivStatsArrow: ImageView
    private lateinit var layoutStatsBody: View
    private lateinit var tvStatStoreId: TextView
    private lateinit var tvStatCreated: TextView
    private lateinit var tvStatVisibility: TextView
    private lateinit var tvStatCategories: TextView
    private lateinit var tvStatItems: TextView
    private lateinit var tvStatMembers: TextView
    private lateinit var tvStatRoleBreakdown: TextView
    private lateinit var tvStatSuki: TextView

    private lateinit var sectionOwnerSettingsOnly: View
    private lateinit var switchInventoryTracking: SwitchCompat
    private lateinit var tvInventoryTrackingDesc: TextView
    private lateinit var rowDefaultLowStock: View
    private lateinit var rowPosQuickFastRestock: View
    private lateinit var tvDefaultLowStockValue: TextView
    private lateinit var tvPosPlanName: TextView
    private lateinit var tvPosPlanSlotDesc: TextView
    private lateinit var tvPosPlanActionLabel: TextView
    private lateinit var tvCountItems: TextView
    private lateinit var tvCountCategories: TextView
    private lateinit var tvCountStaffs: TextView
    private lateinit var tvCountSuki: TextView

    private lateinit var tvPasteCode: TextView
    private lateinit var tvPasteCodeExpiry: TextView
    private lateinit var btnCopyPasteCode: TextView
    private lateinit var btnGeneratePasteCode: AppCompatButton
    private lateinit var btnRevokePasteCode: AppCompatButton
    private lateinit var btnLeaveOrDelete: AppCompatButton

    @Serializable
    private data class PosSettingsStoreRow(
        val id: String,
        val name: String,
        val branch: String? = null,
        val type: String? = null,
        val is_public: Boolean = false,
        val created_at: String? = null,
        val paste_code: String? = null,
        val paste_code_expires_at: String? = null,
        val display_id: String? = null,
        val default_low_stock_threshold: Int = 10,
        val inventory_tracking_enabled: Boolean = false
    )

    @Serializable
    private data class PasteCodeResult(val code: String, val expires_at: String)

    @Serializable
    private data class CategoryRow(val category_id: String)

    @Serializable
    private data class ProductRow(val product_id: String)

    @Serializable
    private data class MemberRow(val user_id: String, val name: String, val role: String)

    companion object {
        fun newInstance(
            storeId: String,
            storeName: String,
            branchName: String?,
            userRole: String
        ): PosSettingsFragment {
            return PosSettingsFragment().apply {
                arguments = Bundle().apply {
                    putString("STORE_ID", storeId)
                    putString("STORE_NAME", storeName)
                    putString("BRANCH_NAME", branchName)
                    putString("USER_ROLE", userRole.lowercase(Locale.US).trim())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            storeId = it.getString("STORE_ID") ?: ""
            storeName = it.getString("STORE_NAME") ?: "Store"
            branchName = it.getString("BRANCH_NAME")
            userRole = it.getString("USER_ROLE")?.lowercase(Locale.US)?.trim() ?: "employee"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val root = inflater.inflate(R.layout.fragment_pos_settings, container, false)
        initViews(root)
        loadSettingsData()
        return root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pasteCountdownJob?.cancel()
    }

    fun updateResolvedRole(resolvedRole: String) {
        userRole = resolvedRole.lowercase(Locale.US).trim()
        if (::tvRolePill.isInitialized) {
            applyRoleVisibility()
        }
    }

    fun updateInventoryTrackingEnabled(enabled: Boolean) {
        inventoryTrackingEnabled = enabled
        if (::switchInventoryTracking.isInitialized) {
            applyInventoryTrackingUi()
        }
    }

    private fun initViews(root: View) {
        val host = activity as? PosHomeActivity
        if (host != null && host.userRole.isNotBlank()) {
            userRole = host.userRole.lowercase(Locale.US).trim()
        }

        swipeRefresh = root.findViewById(R.id.swipeRefreshPosSettings)
        tvStoreName = root.findViewById(R.id.tvPosSettingsStoreName)
        tvStoreType = root.findViewById(R.id.tvPosSettingsStoreType)
        tvStoreBranch = root.findViewById(R.id.tvPosSettingsStoreBranch)
        tvRolePill = root.findViewById(R.id.tvPosSettingsRolePill)
        btnQr = root.findViewById(R.id.btnPosSettingsQr)
        sectionOwnerIdentity = root.findViewById(R.id.sectionOwnerIdentityControls)
        cbMakePublic = root.findViewById(R.id.cbPosSettingsPublic)
        btnEditStore = root.findViewById(R.id.btnPosSettingsEditStore)
        btnAddStaff = root.findViewById(R.id.btnPosSettingsAddStaff)

        btnToggleStats = root.findViewById(R.id.btnTogglePosStats)
        ivStatsArrow = root.findViewById(R.id.ivPosStatsArrow)
        layoutStatsBody = root.findViewById(R.id.layoutPosStatsBody)
        tvStatStoreId = root.findViewById(R.id.tvPosStatStoreId)
        tvStatCreated = root.findViewById(R.id.tvPosStatCreated)
        tvStatVisibility = root.findViewById(R.id.tvPosStatVisibility)
        tvStatCategories = root.findViewById(R.id.tvPosStatCategories)
        tvStatItems = root.findViewById(R.id.tvPosStatItems)
        tvStatMembers = root.findViewById(R.id.tvPosStatMembers)
        tvStatRoleBreakdown = root.findViewById(R.id.tvPosStatRoleBreakdown)
        tvStatSuki = root.findViewById(R.id.tvPosStatSuki)

        sectionOwnerSettingsOnly = root.findViewById(R.id.sectionOwnerSettingsOnly)
        switchInventoryTracking = root.findViewById(R.id.switchInventoryTracking)
        tvInventoryTrackingDesc = root.findViewById(R.id.tvInventoryTrackingDesc)
        rowDefaultLowStock = root.findViewById(R.id.rowDefaultLowStock)
        rowPosQuickFastRestock = root.findViewById(R.id.rowPosQuickFastRestock)
        tvDefaultLowStockValue = root.findViewById(R.id.tvDefaultLowStockValue)

        inventoryTrackingEnabled = host?.isInventoryTrackingEnabled ?: false
        styleInventorySwitch()
        applyInventoryTrackingUi()
        setupInventorySwitchListener()
        tvPosPlanName = root.findViewById(R.id.tvPosPlanName)
        tvPosPlanSlotDesc = root.findViewById(R.id.tvPosPlanSlotDesc)
        tvPosPlanActionLabel = root.findViewById(R.id.tvPosPlanActionLabel)
        tvCountItems = root.findViewById(R.id.tvPosManageItemsCount)
        tvCountCategories = root.findViewById(R.id.tvPosManageCategoriesCount)
        tvCountStaffs = root.findViewById(R.id.tvPosManageStaffsCount)
        tvCountSuki = root.findViewById(R.id.tvPosManageSukiCount)

        tvPasteCode = root.findViewById(R.id.tvPosPasteCode)
        tvPasteCodeExpiry = root.findViewById(R.id.tvPosPasteCodeExpiry)
        btnCopyPasteCode = root.findViewById(R.id.btnPosCopyPasteCode)
        btnGeneratePasteCode = root.findViewById(R.id.btnPosGeneratePasteCode)
        btnRevokePasteCode = root.findViewById(R.id.btnPosRevokePasteCode)
        btnLeaveOrDelete = root.findViewById(R.id.btnPosLeaveOrDeleteStore)

        tvStoreName.text = storeName
        tvStoreBranch.text = branchName?.ifBlank { "Main Branch" } ?: "Main Branch"

        swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.presyo_orange),
            ContextCompat.getColor(requireContext(), R.color.presyo_teal)
        )
        swipeRefresh.setOnRefreshListener { loadSettingsData() }

        // Manager & Sales Staff start with Store Info expanded; Owner can toggle it cleanly
        isStatsExpanded = !isOwner
        applyStatsExpandedState()
        btnToggleStats.setOnClickListener {
            isStatsExpanded = !isStatsExpanded
            applyStatsExpandedState()
        }

        // Owner actions
        btnQr.setOnClickListener { openStoreQr() }
        btnEditStore.setOnClickListener { openEditStoreDialog() }
        btnAddStaff.setOnClickListener { openAddStaffDialog() }

        rowDefaultLowStock.setOnClickListener {
            if (isOwner && inventoryTrackingEnabled) showDefaultLowStockDialog()
        }

        root.findViewById<View>(R.id.rowPosPlanStatus).setOnClickListener {
            if (!isOwner) return@setOnClickListener
            if (!isStoreCreator) {
                showCoOwnerPlanDetailsDialog()
                return@setOnClickListener
            }
            val act = activity ?: return@setOnClickListener
            PosUpgradeStoreDialogHelper.openUpgradeStoreFlow(
                activity = act,
                scope = viewLifecycleOwner.lifecycleScope,
                storeId = storeId,
                storeName = storeName,
                branchName = branchName,
                userRole = userRole,
                openSlotManagerEvenIfUpgraded = true
            )
        }

        root.findViewById<View>(R.id.btnSwitchToStandardView).setOnClickListener {
            if (isOwner) {
                confirmSwitchToStandardMode()
            }
        }

        root.findViewById<View>(R.id.cardPosManageItems).setOnClickListener {
            if (!isOwner) return@setOnClickListener
            openPosManageItems(startInFastRestock = false)
        }

        rowPosQuickFastRestock.setOnClickListener {
            if (!isOwner || !inventoryTrackingEnabled) return@setOnClickListener
            openPosManageItems(startInFastRestock = true)
        }

        root.findViewById<View>(R.id.cardPosManageCategories).setOnClickListener {
            if (!isOwner) return@setOnClickListener
            startActivity(Intent(requireContext(), ManageCategoryActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
                putExtra("branchName", branchName)
            })
        }

        root.findViewById<View>(R.id.cardPosManageStaffs).setOnClickListener {
            if (isOwner) openManageMembers()
        }

        root.findViewById<View>(R.id.cardPosManageSuki).setOnClickListener {
            if (!isOwner) return@setOnClickListener
            startActivity(Intent(requireContext(), ManageSukiActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
                putExtra("isPublic", cbMakePublic.isChecked)
            })
        }

        root.findViewById<View>(R.id.btnPosToolClone).setOnClickListener { openClonePrices() }
        root.findViewById<View>(R.id.btnPosToolConvert).setOnClickListener { openConvertPrices() }
        root.findViewById<View>(R.id.btnPosToolImport).setOnClickListener { openImportPrices() }

        btnGeneratePasteCode.setOnClickListener { generatePasteCode() }
        btnRevokePasteCode.setOnClickListener { revokePasteCode() }
        btnCopyPasteCode.setOnClickListener {
            val code = tvPasteCode.text.toString()
            if (code.isNotBlank() && code != "------") {
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Paste Code", code))
                Toast.makeText(requireContext(), "Code copied.", Toast.LENGTH_SHORT).show()
            }
        }

        applyRoleVisibility()
    }

    private fun applyStatsExpandedState() {
        layoutStatsBody.visibility = if (isStatsExpanded) View.VISIBLE else View.GONE
        ivStatsArrow.rotation = if (isStatsExpanded) 270f else 90f
    }

    private fun applyRoleVisibility() {
        tvRolePill.text = PosRepository.formatRoleDisplay(userRole)
        btnQr.visibility = if (isOwner) View.VISIBLE else View.GONE
        sectionOwnerIdentity.visibility = if (isOwner) View.VISIBLE else View.GONE
        sectionOwnerSettingsOnly.visibility = if (isOwner) View.VISIBLE else View.GONE

        if (isOwner && ownersCount <= 1) {
            btnLeaveOrDelete.text = "Delete Store"
            btnLeaveOrDelete.setOnClickListener { confirmDeleteStore() }
        } else {
            btnLeaveOrDelete.text = "Leave Store"
            btnLeaveOrDelete.setOnClickListener { confirmLeaveStore() }
        }
    }

    fun loadSettingsData() {
        if (storeId.isBlank() || !isAdded) return
        swipeRefresh.isRefreshing = true

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val storeRows = SupabaseProvider.client.postgrest["stores"].select {
                    filter { eq("id", storeId) }
                    limit(1)
                }.decodeList<PosSettingsStoreRow>()
                val store = storeRows.firstOrNull()
                if (!isAdded) return@launch

                if (store != null) {
                    storeName = store.name
                    branchName = store.branch
                    storeType = store.type
                    displayId = store.display_id ?: formatStoreId(store.id)
                    defaultLowStockThreshold = store.default_low_stock_threshold.coerceAtLeast(0)
                    inventoryTrackingEnabled = store.inventory_tracking_enabled
                    (activity as? PosHomeActivity)?.updateInventoryTrackingEnabled(inventoryTrackingEnabled)
                    applyInventoryTrackingUi()

                    tvStoreName.text = store.name
                    tvStoreBranch.text = store.branch?.ifBlank { "Main Branch" } ?: "Main Branch"
                    tvStoreType.text = store.type?.ifBlank { "General Store" } ?: "General Store"
                    tvStatStoreId.text = displayId
                    tvStatCreated.text = formatCreatedAt(store.created_at)
                    tvStatVisibility.text = if (store.is_public) "Public" else "Private"
                    tvDefaultLowStockValue.text = "Alert at $defaultLowStockThreshold stocks for new items"

                    cbMakePublic.setOnCheckedChangeListener(null)
                    cbMakePublic.isChecked = store.is_public
                    setupPublicCheckbox()

                    if (!store.paste_code.isNullOrBlank() && !store.paste_code_expires_at.isNullOrBlank()) {
                        applyPasteCode(store.paste_code, store.paste_code_expires_at)
                    } else {
                        clearPasteCodeUi()
                    }
                }

                val categories = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_user_categories",
                        buildJsonObject { put("p_store_id", storeId) }
                    ).decodeList<CategoryRow>()
                } catch (_: Exception) { emptyList() }

                val products = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_store_products",
                        buildJsonObject {
                            put("p_store_id", storeId)
                            put("p_category_filter", "PRICELIST")
                            put("p_search_query", null as String?)
                        }
                    ).decodeList<ProductRow>()
                } catch (_: Exception) { emptyList() }

                val members = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_store_members",
                        buildJsonObject { put("p_store_id", storeId) }
                    ).decodeList<MemberRow>()
                } catch (_: Exception) { emptyList() }

                val sukiCount = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_store_suki_count",
                        buildJsonObject { put("p_store_id", storeId) }
                    ).decodeAs<Int>()
                } catch (_: Exception) { 0 }

                if (!isAdded) return@launch

                val uid = SupabaseProvider.client.auth.currentUserOrNull()?.id.orEmpty()
                val myMember = members.firstOrNull { it.user_id == uid }
                if (myMember != null) {
                    userRole = myMember.role.lowercase(Locale.US).trim()
                    (activity as? PosHomeActivity)?.updateResolvedRole(userRole)
                }

                ownersCount = members.count { it.role.equals("owner", ignoreCase = true) }
                val managersCount = members.count { it.role.equals("manager", ignoreCase = true) }
                val staffCount = members.count { it.role.equals("employee", ignoreCase = true) }

                tvStatCategories.text = categories.size.toString()
                tvStatItems.text = products.size.toString()
                tvStatMembers.text = members.size.toString()
                tvStatRoleBreakdown.text = "$ownersCount Owner, $managersCount Manager, $staffCount Staff"
                tvStatSuki.text = sukiCount.toString()

                tvCountItems.text = products.size.toString()
                tvCountCategories.text = categories.size.toString()
                tvCountStaffs.text = members.size.toString()
                tvCountSuki.text = sukiCount.toString()

                if (isOwner) {
                    val eligibility = PosRepository.fetchStoreUpgradeEligibility(storeId)
                    if (!isAdded) return@launch
                    isStoreCreator = eligibility?.isStoreCreator ?: true
                    storeCreatorName = eligibility?.creatorName?.ifBlank { "the store creator" } ?: "the store creator"
                    storePlanExpiresAt = eligibility?.subscriptionExpiresAt

                    val tierInfo = try {
                        if (!eligibility?.subscriptionTier.isNullOrBlank()) {
                            SubscriptionManager.getTierInfo(eligibility!!.subscriptionTier)
                        } else {
                            SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                        }
                    } catch (_: Exception) {
                        SubscriptionManager.TIER_VIP
                    }
                    storePlanTierInfo = tierInfo

                    tvPosPlanName.text = "${tierInfo.name} - POS Active"
                    if (isStoreCreator) {
                        tvPosPlanSlotDesc.text = if (tierInfo.maxPosStores >= 999999) {
                            "Unlimited POS branches included on your plan"
                        } else {
                            "POS slot locked to this store (${SubscriptionManager.formatPosSlotsLabel(tierInfo.maxPosStores)})"
                        }
                        tvPosPlanActionLabel.text = "View Plan"
                        tvPosPlanActionLabel.setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_orange))
                    } else {
                        tvPosPlanSlotDesc.text = "Plan paid by $storeCreatorName"
                        tvPosPlanActionLabel.text = "Details"
                        tvPosPlanActionLabel.setTextColor(ContextCompat.getColor(requireContext(), R.color.presyo_teal))
                    }
                }

                applyRoleVisibility()
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(e, "Could not load store settings."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                if (isAdded) swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun setupPublicCheckbox() {
        cbMakePublic.setOnCheckedChangeListener { _, isChecked ->
            if (!isOwner) return@setOnCheckedChangeListener
            cbMakePublic.setOnCheckedChangeListener(null)
            cbMakePublic.isChecked = !isChecked

            viewLifecycleOwner.lifecycleScope.launch {
                if (isChecked) {
                    val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                    if (!tierInfo.allowCustomerPairing) {
                        cbMakePublic.isChecked = false
                        setupPublicCheckbox()
                        activity?.let {
                            SubscriptionManager.showFeatureGatedDialog(
                                activity = it,
                                featureName = "Publishing Store & Customer Pairing",
                                requiredTier = "pro"
                            )
                        }
                        return@launch
                    }
                }

                val title = if (isChecked) "Publish Store" else "Unpublish Store"
                val message = if (isChecked) {
                    "Make this store's public items visible across Presyohan so customers can find your store and connect as Suki?"
                } else {
                    "Make this store private? Only current store members will be able to access it."
                }

                ReusableDialogHelper.showCustomDialog(
                    context = requireContext(),
                    title = title,
                    message = message,
                    positiveButtonText = if (isChecked) "Publish" else "Unpublish",
                    positiveAction = {
                        cbMakePublic.isChecked = isChecked
                        setupPublicCheckbox()
                        viewLifecycleOwner.lifecycleScope.launch {
                            try {
                                SupabaseProvider.client.postgrest["stores"].update(
                                    mapOf("is_public" to isChecked, "is_public_preference" to isChecked)
                                ) { filter { eq("id", storeId) } }
                                tvStatVisibility.text = if (isChecked) "Public" else "Private"
                                Toast.makeText(
                                    requireContext(),
                                    if (isChecked) "Store is now Public." else "Store is now Private.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } catch (e: Exception) {
                                cbMakePublic.setOnCheckedChangeListener(null)
                                cbMakePublic.isChecked = !isChecked
                                setupPublicCheckbox()
                                Toast.makeText(
                                    requireContext(),
                                    UiErrorFormatter.toUserMessage(e, "Could not update visibility."),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    negativeButtonText = "Cancel",
                    negativeAction = { setupPublicCheckbox() }
                )
            }
        }
    }

    private fun openStoreQr() {
        if (!isOwner) return
        val act = activity ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
            if (!tierInfo.allowCustomerPairing) {
                SubscriptionManager.showFeatureGatedDialog(act, "Store QR Code & Customer Pairing", "pro")
                return@launch
            }
            val intent = Intent(act, StoreQrActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
                putExtra("displayId", displayId ?: formatStoreId(storeId))
                putExtra("storeLocation", branchName ?: "Main Branch")
            }
            val options = ActivityOptionsCompat.makeCustomAnimation(act, R.anim.slide_in_up, R.anim.stay)
            startActivity(intent, options.toBundle())
        }
    }

    private fun openEditStoreDialog() {
        if (!isOwner) return
        val hostActivity = activity as? AppCompatActivity ?: return
        EditStoreDialogHelper.showEditStoreDialog(
            activity = hostActivity,
            storeId = storeId,
            currentName = storeName,
            currentBranch = branchName ?: "",
            currentType = storeType ?: "",
            onComplete = { newName, newBranch, newType ->
                storeName = newName
                branchName = newBranch
                storeType = newType
                tvStoreName.text = newName
                tvStoreBranch.text = newBranch.ifBlank { "Main Branch" }
                tvStoreType.text = newType.ifBlank { "General Store" }
                (activity as? PosHomeActivity)?.updateStoreIdentity(newName, newBranch)
            }
        )
    }

    private fun openAddStaffDialog() {
        if (!isOwner) return
        val hostActivity = activity as? AppCompatActivity ?: return
        InviteStaffDialogHelper.openWithQuotaCheck(
            activity = hostActivity,
            storeId = storeId,
            isPosStore = true,
            onDismissed = { loadSettingsData() }
        )
    }

    private fun styleInventorySwitch() {
        val states = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_checked)
        )
        val thumbColors = intArrayOf(
            Color.parseColor("#FB8500"),
            Color.parseColor("#94A3B8")
        )
        val trackColors = intArrayOf(
            Color.parseColor("#FDE68A"),
            Color.parseColor("#E2E8F0")
        )
        switchInventoryTracking.thumbTintList = ColorStateList(states, thumbColors)
        switchInventoryTracking.trackTintList = ColorStateList(states, trackColors)
    }

    private fun applyInventoryTrackingUi() {
        isUpdatingInventorySwitch = true
        switchInventoryTracking.isChecked = inventoryTrackingEnabled
        isUpdatingInventorySwitch = false

        tvInventoryTrackingDesc.text = if (inventoryTrackingEnabled) {
            "On - Tracking product stock counts & low alerts"
        } else {
            "Off - Sell freely without tracking stocks"
        }
        rowDefaultLowStock.visibility = if (inventoryTrackingEnabled) View.VISIBLE else View.GONE
        rowPosQuickFastRestock.visibility = if (inventoryTrackingEnabled) View.VISIBLE else View.GONE
    }

    private fun setupInventorySwitchListener() {
        switchInventoryTracking.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingInventorySwitch || !isOwner) return@setOnCheckedChangeListener
            switchInventoryTracking.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.setStoreInventoryTracking(storeId, isChecked)
                if (!isAdded) return@launch
                switchInventoryTracking.isEnabled = true

                if (res.isSuccess) {
                    inventoryTrackingEnabled = res.getOrDefault(isChecked)
                    applyInventoryTrackingUi()
                    (activity as? PosHomeActivity)?.updateInventoryTrackingEnabled(inventoryTrackingEnabled)

                    if (inventoryTrackingEnabled) {
                        ReusableDialogHelper.showCustomDialog(
                            context = requireContext(),
                            title = "Inventory Tracking Enabled",
                            message = "Inventory tracking is now ON. Want to set starting stocks for your items now?",
                            positiveButtonText = "Fast Restock",
                            positiveAction = { openPosManageItems(startInFastRestock = true) },
                            negativeButtonText = "Later"
                        )
                    } else {
                        Toast.makeText(
                            requireContext(),
                            "Inventory tracking turned off.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    // Revert cleanly on failure
                    applyInventoryTrackingUi()
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not update inventory setting."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun openPosManageItems(startInFastRestock: Boolean) {
        startActivity(Intent(requireContext(), PosManageItemsActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("branchName", branchName)
            putExtra("userRole", userRole)
            putExtra("startInFastRestock", startInFastRestock && inventoryTrackingEnabled)
            putExtra("inventoryEnabled", inventoryTrackingEnabled)
        })
    }

    private fun confirmSwitchToStandardMode() {
        if (!isOwner) return
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Switch to Standard Mode?",
            message = "Switching to Standard Mode updates the store view for all members (Owner, Managers, and Sales Staff). Your POS upgrade stays locked to this store, and you can switch back to POS Mode anytime.",
            positiveButtonText = "Switch",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = PosRepository.setStoreActiveMode(storeId, "standard")
                    if (!isAdded) return@launch
                    if (res.isSuccess) {
                        Toast.makeText(
                            requireContext(),
                            "Store switched to Standard Mode.",
                            Toast.LENGTH_SHORT
                        ).show()
                        (activity as? PosHomeActivity)?.openStandardHomeView()
                    } else {
                        Toast.makeText(
                            requireContext(),
                            UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not switch store mode."),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun openManageMembers() {
        startActivity(Intent(requireContext(), ManageMembersActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
        })
    }

    private fun openClonePrices() {
        if (!isOwner) return
        val hostActivity = activity as? AppCompatActivity ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
            if (!tierInfo.allowPriceCloning) {
                SubscriptionManager.showFeatureGatedDialog(hostActivity, "Store Items Cloning")
            } else {
                ClonePricesDialogHelper.show(
                    activity = hostActivity,
                    storeId = storeId,
                    storeName = storeName,
                    descriptionText = "Enter the 6-digit paste-code generated by the destination store to securely clone your pricelist."
                )
            }
        }
    }

    private fun openConvertPrices() {
        if (!isOwner) return
        startActivity(Intent(requireContext(), ManageStoreActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("autoOpenConvert", true)
        })
    }

    private fun openImportPrices() {
        if (!isOwner) return
        startActivity(Intent(requireContext(), AddMultipleItemsActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("showImportDialog", true)
        })
    }

    private fun showCoOwnerPlanDetailsDialog() {
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_plan_details, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val tier = storePlanTierInfo
        val creator = storeCreatorName.ifBlank { "the store creator" }

        view.findViewById<TextView>(R.id.tvPlanDetailsStoreName).text = storeName
        view.findViewById<TextView>(R.id.tvPlanDetailsTierName).text = tier.name
        view.findViewById<TextView>(R.id.tvPlanDetailsPaidByBanner).text = "Plan paid by $creator"
        view.findViewById<TextView>(R.id.tvPlanDetailsCreatorName).text = creator
        view.findViewById<TextView>(R.id.tvPlanDetailsSlots).text =
            SubscriptionManager.formatPosSlotsLabel(tier.maxPosStores)
        view.findViewById<TextView>(R.id.tvPlanDetailsValidUntil).text =
            if (!storePlanExpiresAt.isNullOrBlank()) formatCreatedAt(storePlanExpiresAt) else "Active"
        view.findViewById<TextView>(R.id.tvPlanDetailsBillingNotice).text =
            "Only $creator (the store creator) can upgrade, renew, or manage billing for this store's plan."

        view.findViewById<View>(R.id.btnClosePlanDetails).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btnClosePlanDetailsFooter).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun showDefaultLowStockDialog() {
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_pos_default_low_stock, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val etThreshold = view.findViewById<EditText>(R.id.etDefaultLowStockNumber)
        val cbApplyAll = view.findViewById<CheckBox>(R.id.cbApplyLowStockToAll)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseDefaultLowStock)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelDefaultLowStock)
        val btnSave = view.findViewById<AppCompatButton>(R.id.btnSaveDefaultLowStock)

        etThreshold.setText(defaultLowStockThreshold.toString())
        etThreshold.setSelection(etThreshold.text.length)

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val newVal = (etThreshold.text.toString().trim().toIntOrNull() ?: 10).coerceAtLeast(0)
            val applyAll = cbApplyAll.isChecked
            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            viewLifecycleOwner.lifecycleScope.launch {
                val res = PosRepository.updateStoreDefaultLowStock(storeId, newVal, applyAll)
                if (!isAdded) return@launch
                if (res.isSuccess) {
                    defaultLowStockThreshold = newVal
                    tvDefaultLowStockValue.text = "Alert at $defaultLowStockThreshold stocks for new items"
                    dialog.dismiss()
                    val updated = res.getOrDefault(0)
                    val msg = if (applyAll) {
                        "Default set to $newVal ($updated items updated)."
                    } else {
                        "Default low stock alert set to $newVal."
                    }
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                } else {
                    btnSave.isEnabled = true
                    btnSave.text = "Save Setting"
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not save setting."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun generatePasteCode() {
        if (!isOwner) return
        btnGeneratePasteCode.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = SupabaseProvider.client.postgrest.rpc(
                    "generate_paste_code",
                    buildJsonObject { put("p_store_id", storeId) }
                ).decodeList<PasteCodeResult>().firstOrNull()
                if (res != null && isAdded) {
                    applyPasteCode(res.code, res.expires_at)
                    Toast.makeText(requireContext(), "Paste-Code generated.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(e, "Could not generate code."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                if (isAdded) btnGeneratePasteCode.isEnabled = true
            }
        }
    }

    private fun revokePasteCode() {
        if (!isOwner) return
        btnRevokePasteCode.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                SupabaseProvider.client.postgrest.rpc(
                    "revoke_paste_code",
                    buildJsonObject { put("p_store_id", storeId) }
                )
                if (isAdded) {
                    clearPasteCodeUi()
                    Toast.makeText(requireContext(), "Paste-Code revoked.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(
                        requireContext(),
                        UiErrorFormatter.toUserMessage(e, "Could not revoke code."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                if (isAdded) btnRevokePasteCode.isEnabled = true
            }
        }
    }

    private fun clearPasteCodeUi() {
        pasteCountdownJob?.cancel()
        tvPasteCode.text = "------"
        tvPasteCodeExpiry.text = "No active code"
        btnCopyPasteCode.visibility = View.GONE
    }

    private fun applyPasteCode(code: String, expiresAtIso: String) {
        tvPasteCode.text = code
        btnCopyPasteCode.visibility = View.VISIBLE
        pasteCountdownJob?.cancel()
        pasteCountdownJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val expiry = java.time.OffsetDateTime.parse(expiresAtIso).toInstant()
                while (true) {
                    val remaining = java.time.Duration.between(java.time.Instant.now(), expiry).seconds
                    if (remaining <= 0) {
                        clearPasteCodeUi()
                        break
                    }
                    val hrs = remaining / 3600
                    val mins = (remaining % 3600) / 60
                    val secs = remaining % 60
                    tvPasteCodeExpiry.text = String.format(Locale.US, "Expires in %02d:%02d:%02d", hrs, mins, secs)
                    delay(1000L)
                }
            } catch (_: Exception) {
                tvPasteCodeExpiry.text = "Active"
            }
        }
    }

    private fun confirmLeaveStore() {
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Leave Store",
            message = "Are you sure you want to leave \"$storeName\"? You will lose access until invited again.",
            positiveButtonText = "Leave",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        SupabaseProvider.client.postgrest.rpc(
                            "leave_store",
                            buildJsonObject { put("p_store_id", storeId) }
                        )
                        if (!isAdded) return@launch
                        Toast.makeText(requireContext(), "You left the store.", Toast.LENGTH_SHORT).show()
                        navigateBackToStoreList()
                    } catch (e: Exception) {
                        if (isAdded) {
                            Toast.makeText(
                                requireContext(),
                                UiErrorFormatter.toUserMessage(e, "Could not leave store."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun confirmDeleteStore() {
        if (!isOwner) return
        ReusableDialogHelper.showCustomDialog(
            context = requireContext(),
            title = "Delete Store",
            message = "Delete \"$storeName\" permanently? All products, members, categories, and POS records will be removed. This cannot be undone.",
            positiveButtonText = "Delete",
            positiveAction = {
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        SupabaseProvider.client.postgrest["stores"].delete {
                            filter { eq("id", storeId) }
                        }
                        if (!isAdded) return@launch
                        Toast.makeText(requireContext(), "Store deleted.", Toast.LENGTH_SHORT).show()
                        navigateBackToStoreList()
                    } catch (e: Exception) {
                        if (isAdded) {
                            Toast.makeText(
                                requireContext(),
                                UiErrorFormatter.toUserMessage(e, "Could not delete store."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            negativeButtonText = "Cancel"
        )
    }

    private fun navigateBackToStoreList() {
        val intent = Intent(requireContext(), StoreActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("from_home", true)
        }
        startActivity(intent)
        activity?.finish()
    }

    private fun formatStoreId(uuid: String): String {
        return try {
            val parts = uuid.split("-")
            "SID${parts[0].take(3)}-${parts[1].take(3)}".uppercase(Locale.US)
        } catch (_: Exception) {
            "SID-${uuid.take(6).uppercase(Locale.US)}"
        }
    }

    private fun formatCreatedAt(iso: String?): String {
        if (iso.isNullOrBlank()) return "--/--/--"
        return try {
            val date = java.time.ZonedDateTime.parse(iso, java.time.format.DateTimeFormatter.ISO_DATE_TIME)
            date.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
        } catch (_: Exception) {
            try {
                val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.take(10))
                if (parsed != null) SimpleDateFormat("MMM d, yyyy", Locale.US).format(parsed) else "--/--/--"
            } catch (_: Exception) { "--/--/--" }
        }
    }
}

