package com.presyohan.app

import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max

/**
 * Shared system-bar inset helper so POS sub-screens never underlap phone status bars
 * or gesture navigation bars on Android 15/16 (targetSdk = 36).
 */
object PosWindowInsetsHelper {

    fun applySystemBarInsets(
        rootView: View,
        topViews: List<View> = emptyList(),
        bottomPaddingViews: List<View> = emptyList(),
        bottomMarginViews: List<View> = emptyList(),
        includeImeOnBottom: Boolean = false,
        onBottomInsetChanged: ((Int) -> Unit)? = null
    ) {
        val initialTopPaddings = topViews.associateWith { it.paddingTop }
        val initialBottomPaddings = bottomPaddingViews.associateWith { it.paddingBottom }
        val initialBottomMargins = bottomMarginViews.associateWith {
            (it.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        }

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = if (includeImeOnBottom) {
                insets.getInsets(WindowInsetsCompat.Type.ime())
            } else {
                androidx.core.graphics.Insets.NONE
            }
            val bottomInset = max(systemBars.bottom, ime.bottom)
            onBottomInsetChanged?.invoke(bottomInset)

            topViews.forEach { view ->
                val baseTop = initialTopPaddings[view] ?: 0
                view.setPadding(
                    view.paddingLeft,
                    baseTop + systemBars.top,
                    view.paddingRight,
                    view.paddingBottom
                )
            }

            bottomPaddingViews.forEach { view ->
                val baseBottom = initialBottomPaddings[view] ?: 0
                view.setPadding(
                    view.paddingLeft,
                    view.paddingTop,
                    view.paddingRight,
                    baseBottom + bottomInset
                )
            }

            bottomMarginViews.forEach { view ->
                val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return@forEach
                val baseBottom = initialBottomMargins[view] ?: 0
                val target = baseBottom + bottomInset
                if (lp.bottomMargin != target) {
                    lp.bottomMargin = target
                    view.layoutParams = lp
                }
            }

            insets
        }

        ViewCompat.requestApplyInsets(rootView)
    }
}
