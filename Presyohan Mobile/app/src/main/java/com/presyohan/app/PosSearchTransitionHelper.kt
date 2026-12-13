package com.presyohan.app

import android.content.Context
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

/**
 * Shared smooth open/exit transition helper for POS Search Mode
 * (curved-bottom white search header + fade/scale controls & FABs).
 */
object PosSearchTransitionHelper {

    private const val OPEN_DURATION_MS = 220L
    private const val EXIT_DURATION_MS = 180L

    fun openSearch(
        searchBar: View,
        searchInput: EditText,
        viewsToHide: List<View>,
        fabContainer: View? = null,
        onOpened: (() -> Unit)? = null
    ) {
        val dp = searchBar.resources.displayMetrics.density
        val slideOffset = -24f * dp

        viewsToHide.forEach { target ->
            target.animate().cancel()
            if (target.visibility == View.VISIBLE) {
                target.animate()
                    .alpha(0f)
                    .setDuration(140L)
                    .withEndAction {
                        target.visibility = View.GONE
                        target.alpha = 1f
                    }
                    .start()
            }
        }

        fabContainer?.let { fab ->
            fab.animate().cancel()
            if (fab.visibility == View.VISIBLE) {
                fab.animate()
                    .alpha(0f)
                    .scaleX(0.78f)
                    .scaleY(0.78f)
                    .setDuration(150L)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction {
                        fab.visibility = View.GONE
                        fab.alpha = 1f
                        fab.scaleX = 1f
                        fab.scaleY = 1f
                    }
                    .start()
            }
        }

        searchBar.animate().cancel()
        searchBar.visibility = View.VISIBLE
        searchBar.alpha = 0f
        searchBar.translationY = slideOffset
        searchBar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                searchBar.alpha = 1f
                searchBar.translationY = 0f
                onOpened?.invoke()
            }
            .start()

        searchInput.requestFocus()
        searchInput.post {
            val imm = searchInput.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun exitSearch(
        searchBar: View,
        searchInput: EditText,
        viewsToShow: List<View>,
        fabContainer: View? = null,
        onExited: (() -> Unit)? = null
    ) {
        val dp = searchBar.resources.displayMetrics.density
        val slideOffset = -24f * dp

        searchInput.clearFocus()
        val imm = searchInput.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)

        searchBar.animate().cancel()
        if (searchBar.visibility == View.VISIBLE) {
            searchBar.animate()
                .alpha(0f)
                .translationY(slideOffset)
                .setDuration(EXIT_DURATION_MS)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction {
                    searchBar.visibility = View.GONE
                    searchBar.alpha = 1f
                    searchBar.translationY = 0f
                    onExited?.invoke()
                }
                .start()
        } else {
            onExited?.invoke()
        }

        viewsToShow.forEach { target ->
            target.animate().cancel()
            target.visibility = View.VISIBLE
            target.alpha = 0f
            target.animate()
                .alpha(1f)
                .setDuration(EXIT_DURATION_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }

        fabContainer?.let { fab ->
            fab.animate().cancel()
            fab.visibility = View.VISIBLE
            fab.alpha = 0f
            fab.scaleX = 0.82f
            fab.scaleY = 0.82f
            fab.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(OPEN_DURATION_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }
}
