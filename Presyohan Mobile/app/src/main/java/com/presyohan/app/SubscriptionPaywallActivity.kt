package com.presyohan.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope

class SubscriptionPaywallActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_subscription_paywall)

        val btnClosePaywall = findViewById<FrameLayout>(R.id.btnClosePaywall)
        ViewCompat.setOnApplyWindowInsetsListener(btnClosePaywall) { view, insets ->
            val statusBarHeight = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams
            if (params != null && statusBarHeight > 0) {
                params.topMargin = statusBarHeight + (8 * resources.displayMetrics.density).toInt()
                view.layoutParams = params
            }
            insets
        }

        val initialTier = intent.getStringExtra("INITIAL_TIER")
        PaywallUiController.bind(
            context = this,
            rootView = findViewById(android.R.id.content),
            scope = lifecycleScope,
            initialTierId = initialTier,
            onClose = { finish() },
            onSubscribed = { targetTierId ->
                setResult(Activity.RESULT_OK, Intent().putExtra("SUBSCRIBED_TIER", targetTierId))
                finish()
            }
        )
    }

    companion object {
        fun launch(context: Context, initialTierId: String = "pro") {
            val intent = Intent(context, SubscriptionPaywallActivity::class.java).apply {
                putExtra("INITIAL_TIER", initialTierId)
            }
            context.startActivity(intent)
        }
    }
}
