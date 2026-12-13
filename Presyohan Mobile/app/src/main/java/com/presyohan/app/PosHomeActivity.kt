package com.presyohan.app

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.GravityCompat
import androidx.core.widget.ImageViewCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.Locale

class PosHomeActivity : AppCompatActivity() {

    var storeId: String = ""
        private set
    var storeName: String = "Store"
        private set
    var branchName: String? = null
        private set
    var userRole: String = "employee"
        private set
    var isInventoryTrackingEnabled: Boolean = false
        private set

    val isOwnerRole: Boolean
        get() = userRole.equals("owner", ignoreCase = true)

    val canManageInventory: Boolean
        get() = userRole.equals("owner", ignoreCase = true) ||
            userRole.equals("manager", ignoreCase = true)

    val canViewFinancials: Boolean
        get() = isOwnerRole

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var ivNavHome: ImageView
    private lateinit var ivNavItems: ImageView
    private lateinit var ivNavLista: ImageView
    private lateinit var ivNavTransactions: ImageView
    private lateinit var ivNavSettings: ImageView
    private lateinit var tabSettings: View

    private var currentTabTag: String = "home"
    private var isSwitchingMode = false
    @Suppress("unused")
    private val playInAppUpdateHelper = PlayInAppUpdateHelper(this)

    @Serializable
    private data class UnreadNotifRow(val id: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_home)

        storeId = intent.getStringExtra("storeId") ?: ""
        storeName = intent.getStringExtra("storeName") ?: "Store"
        branchName = intent.getStringExtra("branchName")
        userRole = intent.getStringExtra("userRole")?.lowercase(Locale.US)?.trim() ?: "owner"

        SessionManager.markStoreHome(this, storeId, storeName)

        initHeaderAndNavigation()
        initBottomNavigation()
        applyRoleVisibility()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::drawerLayout.isInitialized && drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START)
                    return
                }
                val current = supportFragmentManager.findFragmentById(R.id.posFragmentContainer)
                if (current is PosItemsFragment && current.isInSearchMode()) {
                    current.exitSearchMode()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (savedInstanceState == null) {
            switchToTab("home")
        }
    }

    override fun onResume() {
        super.onResume()
        SessionManager.markStoreHome(this, storeId, storeName)
        loadUnreadNotificationBadge()
        checkStoreWideActiveMode()
        ReusableDialogHelper.checkAndShowBroadcast(this, lifecycleScope)

        if (storeId.isNotBlank() && PosOfflineQueue.getCountForStore(this, storeId) > 0) {
            lifecycleScope.launch {
                val res = PosRepository.syncOfflineQueue(this@PosHomeActivity, storeId)
                if (res.syncedCount > 0) {
                    Toast.makeText(
                        this@PosHomeActivity,
                        "Synced ${res.syncedCount} ${if (res.syncedCount == 1) "order" else "orders"}.",
                        Toast.LENGTH_SHORT
                    ).show()
                    val current = supportFragmentManager.findFragmentById(R.id.posFragmentContainer)
                    when (current) {
                        is PosHomeFragment -> current.refreshDashboard()
                        is PosTransactionsFragment -> current.loadTransactions()
                    }
                }
            }
        }
    }

    private fun checkStoreWideActiveMode() {
        if (storeId.isBlank() || isSwitchingMode) return
        lifecycleScope.launch {
            val state = PosRepository.fetchStoreModeState(storeId) ?: return@launch
            if (isFinishing || isDestroyed || isSwitchingMode) return@launch
            val (isUpgraded, activeMode) = state
            if (!isUpgraded || activeMode.equals("standard", ignoreCase = true)) {
                isSwitchingMode = true
                val notice = if (!isUpgraded) {
                    "POS plan expired. Switched to Standard Mode."
                } else {
                    "Store switched to Standard Mode."
                }
                Toast.makeText(
                    this@PosHomeActivity,
                    notice,
                    Toast.LENGTH_SHORT
                ).show()
                openStandardHomeView()
                return@launch
            }
            val invEnabled = PosRepository.fetchStoreInventoryEnabled(storeId)
            if (!isFinishing && !isDestroyed) {
                updateInventoryTrackingEnabled(invEnabled)
            }
        }
    }

    fun updateInventoryTrackingEnabled(enabled: Boolean) {
        if (isInventoryTrackingEnabled == enabled) return
        isInventoryTrackingEnabled = enabled
        val current = supportFragmentManager.findFragmentById(R.id.posFragmentContainer)
        when (current) {
            is PosItemsFragment -> current.updateInventoryTrackingEnabled(enabled)
            is PosSettingsFragment -> current.updateInventoryTrackingEnabled(enabled)
        }
    }

    private fun loadUnreadNotificationBadge() {
        val notifDot = findViewById<View>(R.id.notifDot) ?: return
        val uid = SupabaseProvider.client.auth.currentUserOrNull()?.id
        if (uid.isNullOrBlank()) {
            notifDot.visibility = View.GONE
            return
        }
        lifecycleScope.launch {
            try {
                val rows = SupabaseProvider.client.postgrest["notifications"].select {
                    filter {
                        eq("receiver_user_id", uid)
                        eq("read", false)
                    }
                    limit(1)
                }.decodeList<UnreadNotifRow>()
                if (!isFinishing && !isDestroyed) {
                    notifDot.visibility = if (rows.isNotEmpty()) View.VISIBLE else View.GONE
                }
            } catch (_: Exception) {
                if (!isFinishing && !isDestroyed) {
                    notifDot.visibility = View.GONE
                }
            }
        }
    }

    fun updateStoreIdentity(newName: String, newBranch: String?) {
        if (newName.isNotBlank()) storeName = newName
        branchName = newBranch
    }

    fun updateResolvedRole(resolvedRole: String) {
        val cleaned = resolvedRole.lowercase(Locale.US).trim()
        if (cleaned.isNotBlank() && cleaned != userRole) {
            userRole = cleaned
            applyRoleVisibility()
            val current = supportFragmentManager.findFragmentById(R.id.posFragmentContainer)
            when (current) {
                is PosItemsFragment -> current.updateResolvedRole(userRole)
                is PosListaFragment -> current.updateResolvedRole(userRole)
                is PosTransactionsFragment -> current.updateResolvedRole(userRole)
                is PosSettingsFragment -> current.updateResolvedRole(userRole)
            }
        }
    }

    private fun applyRoleVisibility() {
        if (::tabSettings.isInitialized) {
            tabSettings.alpha = 1.0f
        }
    }

    private fun initHeaderAndNavigation() {
        drawerLayout = findViewById(R.id.drawerLayout)
        DrawerHelper.setupDrawer(this, drawerLayout)

        findViewById<View>(R.id.menuIcon).setOnClickListener {
            drawerLayout.open()
        }

        findViewById<View>(R.id.notifIcon).setOnClickListener {
            startActivity(Intent(this, NotificationActivity::class.java))
        }

        findViewById<View>(R.id.profileIconContainer).setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                putExtra("from_side", "tindiro")
            }
            startActivity(intent)
        }
    }

    fun navigateBackToStores() {
        val intent = Intent(this, StoreActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    fun openStandardHomeView() {
        isSwitchingMode = true
        val intent = Intent(this, HomeActivity::class.java).apply {
            putExtra("storeId", storeId)
            putExtra("storeName", storeName)
            putExtra("branchName", branchName ?: "")
            putExtra("userRole", userRole)
        }
        val options = ActivityOptionsCompat.makeCustomAnimation(
            this,
            R.anim.slide_in_up,
            R.anim.stay
        )
        startActivity(intent, options.toBundle())
        finish()
    }

    private fun initBottomNavigation() {
        ivNavHome = findViewById(R.id.ivNavHome)
        ivNavItems = findViewById(R.id.ivNavItems)
        ivNavLista = findViewById(R.id.ivNavLista)
        ivNavTransactions = findViewById(R.id.ivNavTransactions)
        ivNavSettings = findViewById(R.id.ivNavSettings)
        tabSettings = findViewById(R.id.tabSettings)

        findViewById<View>(R.id.tabHome).setOnClickListener { switchToTab("home") }
        findViewById<View>(R.id.tabItems).setOnClickListener { switchToTab("items") }
        findViewById<View>(R.id.tabLista).setOnClickListener { switchToTab("lista") }
        findViewById<View>(R.id.tabTransactions).setOnClickListener { switchToTab("transactions") }
        tabSettings.setOnClickListener { switchToTab("settings") }
    }

    fun switchToTab(tabTag: String) {
        if (currentTabTag == tabTag && supportFragmentManager.findFragmentById(R.id.posFragmentContainer) != null) {
            return
        }

        val orangeColor = Color.parseColor("#FB8500")
        val slateColor = Color.parseColor("#94A3B8")

        ImageViewCompat.setImageTintList(ivNavHome, ColorStateList.valueOf(slateColor))
        ImageViewCompat.setImageTintList(ivNavItems, ColorStateList.valueOf(slateColor))
        ImageViewCompat.setImageTintList(ivNavLista, ColorStateList.valueOf(slateColor))
        ImageViewCompat.setImageTintList(ivNavTransactions, ColorStateList.valueOf(slateColor))
        ImageViewCompat.setImageTintList(ivNavSettings, ColorStateList.valueOf(slateColor))

        val fragment: Fragment
        when (tabTag) {
            "home" -> {
                ImageViewCompat.setImageTintList(ivNavHome, ColorStateList.valueOf(orangeColor))
                fragment = PosHomeFragment.newInstance(storeId, storeName, branchName)
            }
            "items" -> {
                ImageViewCompat.setImageTintList(ivNavItems, ColorStateList.valueOf(orangeColor))
                fragment = PosItemsFragment.newInstance(storeId, storeName, branchName, userRole)
            }
            "lista" -> {
                ImageViewCompat.setImageTintList(ivNavLista, ColorStateList.valueOf(orangeColor))
                fragment = PosListaFragment.newInstance(storeId, userRole)
            }
            "transactions" -> {
                ImageViewCompat.setImageTintList(ivNavTransactions, ColorStateList.valueOf(orangeColor))
                fragment = PosTransactionsFragment.newInstance(
                    storeId = storeId,
                    storeName = storeName,
                    branchName = branchName,
                    userRole = userRole
                )
            }
            "settings" -> {
                ImageViewCompat.setImageTintList(ivNavSettings, ColorStateList.valueOf(orangeColor))
                fragment = PosSettingsFragment.newInstance(
                    storeId = storeId,
                    storeName = storeName,
                    branchName = branchName,
                    userRole = userRole
                )
            }
            else -> return
        }

        currentTabTag = tabTag
        supportFragmentManager.beginTransaction()
            .replace(R.id.posFragmentContainer, fragment)
            .commit()
    }
}
