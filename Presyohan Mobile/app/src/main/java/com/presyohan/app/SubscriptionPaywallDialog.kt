package com.presyohan.app

import android.app.Dialog
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

object SubscriptionPaywallDialog {

    fun show(
        context: Context,
        initialTierId: String = "pro",
        onSubscribed: ((String) -> Unit)? = null
    ): Dialog {
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        val view = LayoutInflater.from(context).inflate(R.layout.activity_subscription_paywall, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.let { window ->
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            window.setBackgroundDrawableResource(android.R.color.transparent)
            @Suppress("DEPRECATION")
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN
            )
        }

        val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        dialog.setOnDismissListener {
            dialogScope.cancel()
        }

        PaywallUiController.bind(
            context = context,
            rootView = view,
            scope = dialogScope,
            initialTierId = initialTierId,
            onClose = { dialog.dismiss() },
            onSubscribed = { targetTierId ->
                dialog.dismiss()
                onSubscribed?.invoke(targetTierId)
            }
        )

        dialog.show()
        return dialog
    }
}
