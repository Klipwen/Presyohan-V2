package com.presyohan.app

import android.app.Activity
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Shared Google Play In-App Updates controller attached to main entry activities
 * (StoreActivity, HomeActivity, PosHomeActivity, CustomerHomeActivity).
 *
 * - Reads Supabase `app_releases` (`is_forced` where `version_code > BuildConfig.VERSION_CODE`)
 *   with fallback to Google Play's `updatePriority() >= 4`.
 * - Launches IMMEDIATE full-screen update for forced releases, or background FLEXIBLE update
 *   with a Presyohan confirmation dialog once downloaded.
 * - Fails silently on debug, sideloaded, or offline sessions.
 */
class PlayInAppUpdateHelper(
    private val activity: AppCompatActivity
) : DefaultLifecycleObserver {

    @Serializable
    private data class AppReleaseRow(
        val version_code: Int = 0,
        val is_forced: Boolean = false
    )

    companion object {
        private const val TAG = "PlayInAppUpdate"
        private const val RELEASE_CACHE_TTL_MS = 5 * 60 * 1000L

        @Volatile
        private var hasPromptedFlexibleThisSession = false

        @Volatile
        private var cachedForcedResult: Boolean? = null

        @Volatile
        private var cachedForcedAtMs: Long = 0L
    }

    private val appUpdateManager: AppUpdateManager by lazy {
        AppUpdateManagerFactory.create(activity.applicationContext)
    }

    private var activeUpdateType: Int? = null
    private var isFlowInFlight = false
    private var isListenerRegistered = false
    private var isRestartDialogShowing = false
    private var isRequiredNoticeShowing = false

    private val installStateListener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            showFlexibleRestartPrompt()
        }
    }

    private val updateLauncher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            val finishedType = activeUpdateType
            isFlowInFlight = false
            activeUpdateType = null

            if (result.resultCode != Activity.RESULT_OK) {
                if (finishedType == AppUpdateType.IMMEDIATE) {
                    showForcedUpdateRequiredDialog()
                } else if (finishedType == AppUpdateType.FLEXIBLE) {
                    hasPromptedFlexibleThisSession = true
                }
            }
        }

    init {
        activity.lifecycle.addObserver(this)
    }

    override fun onResume(owner: LifecycleOwner) {
        if (activity.isFinishing || activity.isDestroyed) return
        checkAndHandlePlayUpdate()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        unregisterFlexibleListener()
    }

    private fun registerFlexibleListener() {
        if (isListenerRegistered) return
        runCatching {
            appUpdateManager.registerListener(installStateListener)
            isListenerRegistered = true
        }.onFailure {
            Log.d(TAG, "Unable to register install state listener: ${it.message}")
        }
    }

    private fun unregisterFlexibleListener() {
        if (!isListenerRegistered) return
        runCatching {
            appUpdateManager.unregisterListener(installStateListener)
        }
        isListenerRegistered = false
    }

    private fun checkAndHandlePlayUpdate() {
        if (isFlowInFlight) return

        runCatching {
            appUpdateManager.appUpdateInfo
                .addOnSuccessListener { updateInfo ->
                    if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
                    handleUpdateInfo(updateInfo)
                }
                .addOnFailureListener { err ->
                    // Expected on local debug builds or devices without Play Store install source
                    Log.d(TAG, "Play In-App Update check skipped: ${err.message}")
                }
        }.onFailure { err ->
            Log.d(TAG, "Play In-App Update unavailable: ${err.message}")
        }
    }

    private fun handleUpdateInfo(updateInfo: AppUpdateInfo) {
        // 1. If a Flexible update already finished downloading while paused, prompt to restart
        if (updateInfo.installStatus() == InstallStatus.DOWNLOADED) {
            showFlexibleRestartPrompt()
            return
        }

        // 2. If an Immediate update was started earlier and backgrounded, resume it immediately
        if (updateInfo.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
            startUpdateFlow(updateInfo, AppUpdateType.IMMEDIATE)
            return
        }

        if (updateInfo.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) {
            return
        }

        activity.lifecycleScope.launch {
            val forcedFromServer = isForcedReleasePending()
            if (activity.isFinishing || activity.isDestroyed) return@launch

            val shouldForce = forcedFromServer || updateInfo.updatePriority() >= 4
            if (shouldForce && updateInfo.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) {
                startUpdateFlow(updateInfo, AppUpdateType.IMMEDIATE)
            } else if (!hasPromptedFlexibleThisSession && updateInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
                hasPromptedFlexibleThisSession = true
                registerFlexibleListener()
                startUpdateFlow(updateInfo, AppUpdateType.FLEXIBLE)
            }
        }
    }

    private fun startUpdateFlow(updateInfo: AppUpdateInfo, updateType: Int) {
        if (isFlowInFlight || activity.isFinishing || activity.isDestroyed) return
        isFlowInFlight = true
        activeUpdateType = updateType

        runCatching {
            appUpdateManager.startUpdateFlowForResult(
                updateInfo,
                updateLauncher,
                AppUpdateOptions.newBuilder(updateType).build()
            )
        }.onFailure { err ->
            isFlowInFlight = false
            activeUpdateType = null
            Log.d(TAG, "Could not start Play update flow: ${err.message}")
        }
    }

    private suspend fun isForcedReleasePending(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = cachedForcedResult
        if (cached != null && (now - cachedForcedAtMs) < RELEASE_CACHE_TTL_MS) {
            return@withContext cached
        }

        val forced = runCatching {
            val rows = SupabaseProvider.client.postgrest["app_releases"]
                .select {
                    filter {
                        gt("version_code", BuildConfig.VERSION_CODE)
                    }
                }
                .decodeList<AppReleaseRow>()
            rows.any { it.is_forced }
        }.getOrDefault(false)

        cachedForcedResult = forced
        cachedForcedAtMs = now
        forced
    }

    private fun showFlexibleRestartPrompt() {
        if (isRestartDialogShowing || activity.isFinishing || activity.isDestroyed) return
        isRestartDialogShowing = true

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                isRestartDialogShowing = false
                return@runOnUiThread
            }
            val dialog = ReusableDialogHelper.showCustomDialog(
                context = activity,
                title = "Update Ready",
                message = "A new version of Presyohan has finished downloading. Restart now to apply the update?",
                positiveButtonText = "Restart",
                positiveAction = {
                    isRestartDialogShowing = false
                    runCatching { appUpdateManager.completeUpdate() }
                },
                negativeButtonText = "Later",
                negativeAction = {
                    isRestartDialogShowing = false
                },
                isCancelable = true
            )
            dialog.setOnDismissListener {
                isRestartDialogShowing = false
            }
        }
    }

    private fun showForcedUpdateRequiredDialog() {
        if (isRequiredNoticeShowing || activity.isFinishing || activity.isDestroyed) return
        isRequiredNoticeShowing = true

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) {
                isRequiredNoticeShowing = false
                return@runOnUiThread
            }
            val dialog = ReusableDialogHelper.showCustomDialog(
                context = activity,
                title = "Update Required",
                message = "An important Presyohan update is required to continue. Please install the update from Google Play.",
                positiveButtonText = "Update Now",
                positiveAction = {
                    isRequiredNoticeShowing = false
                    checkAndHandlePlayUpdate()
                },
                negativeButtonText = "Close App",
                negativeAction = {
                    isRequiredNoticeShowing = false
                    activity.finishAffinity()
                },
                isCancelable = false
            )
            dialog.setOnDismissListener {
                isRequiredNoticeShowing = false
            }
        }
    }
}
