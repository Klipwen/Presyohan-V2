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
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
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

    val canViewFinancials: Boolean
        get() = userRole.equals("owner", ignoreCase = true) ||
            userRole.equals("manager", ignoreCase = true)

    private lateinit var ivNavHome: ImageView
    private lateinit var ivNavItems: ImageView
    private lateinit var ivNavLista: ImageView
    private lateinit var ivNavTransactions: ImageView
    private lateinit var ivNavSettings: ImageView
    private lateinit var tabSettings: View

    private var currentTabTag: String = "home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_home)

        storeId = intent.getStringExtra("storeId") ?: ""
        storeName = intent.getStringExtra("storeName") ?: "Store"
        branchName = intent.getStringExtra("branchName")
        userRole = intent.getStringExtra("userRole")?.lowercase(Locale.US)?.trim() ?: "owner"

        initHeaderAndNavigation()
        initBottomNavigation()
        applyRoleVisibility()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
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

    fun updateResolvedRole(resolvedRole: String) {
        val cleaned = resolvedRole.lowercase(Locale.US).trim()
        if (cleaned.isNotBlank() && cleaned != userRole) {
            userRole = cleaned
            applyRoleVisibility()
            val current = supportFragmentManager.findFragmentById(R.id.posFragmentContainer)
            if (current is PosItemsFragment) {
                current.updateManagePermission(canViewFinancials)
            }
        }
    }

    private fun applyRoleVisibility() {
        if (::tabSettings.isInitialized) {
            tabSettings.alpha = if (canViewFinancials) 1.0f else 0.45f
        }
    }

    private fun initHeaderAndNavigation() {
        val btnMenu = findViewById<View>(R.id.btnMenu)
        val btnNotification = findViewById<View>(R.id.btnNotification)

        btnMenu.setOnClickListener {
            val intent = Intent(this, StoreActivity::class.java)
            startActivity(intent)
        }

        btnNotification.setOnClickListener {
            val intent = Intent(this, NotificationActivity::class.java)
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
        if (tabTag == "settings") {
            if (!canViewFinancials) {
                Toast.makeText(
                    this,
                    "Owners and managers only.",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            if (storeId.isBlank()) return
            val intent = Intent(this, ManageStoreActivity::class.java).apply {
                putExtra("storeId", storeId)
                putExtra("storeName", storeName)
            }
            startActivity(intent)
            return
        }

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
                fragment = PosItemsFragment.newInstance(storeId, storeName, branchName, canViewFinancials)
            }
            "lista" -> {
                ImageViewCompat.setImageTintList(ivNavLista, ColorStateList.valueOf(orangeColor))
                fragment = PosListaFragment.newInstance(storeId, canViewFinancials)
            }
            "transactions" -> {
                ImageViewCompat.setImageTintList(ivNavTransactions, ColorStateList.valueOf(orangeColor))
                fragment = PosTransactionsFragment.newInstance(
                    storeId = storeId,
                    storeName = storeName,
                    branchName = branchName,
                    canManageOrders = canViewFinancials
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
