package com.presyohan.app

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import coil.transform.CircleCropTransformation
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Shared Invite Staff + 24-Hour Join Store Code dialog helper.
 * Reused cleanly by both Standard Store Settings (ManageStoreActivity) and POS Store Settings (PosSettingsFragment).
 */
object InviteStaffDialogHelper {

    @Serializable
    private data class StoreMemberLite(val user_id: String, val role: String)

    @Serializable
    private data class StoreInviteFields(
        val invite_code: String? = null,
        val invite_code_created_at: String? = null
    )

    @Serializable
    private data class InviteCodeReturn(
        val invite_code: String,
        val invite_code_created_at: String
    )

    @Serializable
    private data class SearchedUser(
        val id: String,
        val name: String? = null,
        val email: String? = null,
        val user_code: String? = null,
        val avatar_url: String? = null
    )

    fun openWithQuotaCheck(
        activity: AppCompatActivity,
        storeId: String,
        isPosStore: Boolean = false,
        onCodeUpdated: ((codeLabel: String) -> Unit)? = null,
        onDismissed: (() -> Unit)? = null
    ) {
        if (storeId.isBlank()) return
        activity.lifecycleScope.launch {
            try {
                val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                val members = try {
                    SupabaseProvider.client.postgrest.rpc(
                        "get_store_members",
                        buildJsonObject { put("p_store_id", storeId) }
                    ).decodeList<StoreMemberLite>()
                } catch (_: Exception) { emptyList() }

                if (activity.isFinishing || activity.isDestroyed) return@launch
                if (members.size >= tierInfo.membersPerStoreLimit) {
                    SubscriptionManager.showCapacityReachedDialog(activity, "Staff", tierInfo.membersPerStoreLimit)
                    return@launch
                }

                val inviteRow = try {
                    SupabaseProvider.client.postgrest["stores"].select {
                        filter { eq("id", storeId) }
                        limit(1)
                    }.decodeList<StoreInviteFields>().firstOrNull()
                } catch (_: Exception) { null }

                val code = inviteRow?.invite_code
                val createdMillis = parseInviteCreatedMillis(inviteRow?.invite_code_created_at)
                val expiryMillis = createdMillis?.plus(86_400_000L)

                if (activity.isFinishing || activity.isDestroyed) return@launch
                showDialog(
                    activity = activity,
                    storeId = storeId,
                    initialInviteCode = code,
                    initialExpiryMillis = expiryMillis,
                    isPosStore = isPosStore,
                    onCodeUpdated = onCodeUpdated,
                    onDismissed = onDismissed
                )
            } catch (e: Exception) {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(
                        activity,
                        UiErrorFormatter.toUserMessage(e, "Could not open invite staff."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun showDialog(
        activity: AppCompatActivity,
        storeId: String,
        initialInviteCode: String?,
        initialExpiryMillis: Long?,
        isPosStore: Boolean,
        onCodeUpdated: ((String) -> Unit)?,
        onDismissed: (() -> Unit)?
    ) {
        val dialog = Dialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_invite_staff, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val layoutDirectInvitation = view.findViewById<View>(R.id.layoutDirectInvitation)
        val layoutJoinStoreCode = view.findViewById<View>(R.id.layoutJoinStoreCode)
        val btnSwitchToCode = view.findViewById<View>(R.id.btnSwitchToCode)
        val btnSwitchToDirect = view.findViewById<View>(R.id.btnSwitchToDirect)
        val btnDone = view.findViewById<View>(R.id.btnDone)

        val layoutCodeInactive = view.findViewById<View>(R.id.layoutCodeInactive)
        val layoutCodeActive = view.findViewById<View>(R.id.layoutCodeActive)

        val codeText = view.findViewById<TextView>(R.id.storeCodeText)
        val expiryText = view.findViewById<TextView>(R.id.inviteCodeExpiry)
        val copyBtnActive = view.findViewById<View>(R.id.btnCopyCodeActive)

        val btnGenerateCodeInactive = view.findViewById<View>(R.id.btnGenerateCodeInactive)
        val btnGenerateCodeActive = view.findViewById<View>(R.id.btnGenerateCodeActive)
        val btnRevokeCodeActive = view.findViewById<View>(R.id.btnRevokeCodeActive)

        val searchInput = view.findViewById<EditText>(R.id.searchInput)
        val searchLoader = view.findViewById<View>(R.id.searchLoader)
        val textNotFound = view.findViewById<TextView>(R.id.textNotFound)
        val userResultContainer = view.findViewById<LinearLayout>(R.id.userResultContainer)
        val foundAvatar = view.findViewById<View>(R.id.foundUserAvatar) as? ImageView
        val foundName = view.findViewById<TextView>(R.id.foundUserName)
        val foundDetails = view.findViewById<TextView>(R.id.foundUserDetails)
        val btnInvite = view.findViewById<Button>(R.id.btnInvite)
        val spinnerRole = view.findViewById<AutoCompleteTextView>(R.id.spinnerRole)
        val inviteErrorText = view.findViewById<TextView>(R.id.inviteErrorText)

        val rolesDisplay = if (isPosStore) {
            listOf("Sales Staff", "Manager")
        } else {
            listOf("View only price list", "Manage prices")
        }
        val rolesValue = listOf("employee", "manager")
        val roleAdapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, rolesDisplay)
        spinnerRole.setAdapter(roleAdapter)
        spinnerRole.setText(rolesDisplay[0], false)

        var selectedUser: SearchedUser? = null
        val searchHandler = Handler(Looper.getMainLooper())
        var searchRunnable: Runnable? = null
        var countdownJob: Job? = null

        fun startCountdown(expiryMillis: Long) {
            countdownJob?.cancel()
            countdownJob = activity.lifecycleScope.launch {
                try {
                    while (true) {
                        val remaining = expiryMillis - System.currentTimeMillis()
                        if (remaining <= 0) {
                            expiryText.text = "Code expired"
                            onCodeUpdated?.invoke("Expired")
                            break
                        }
                        val hrs = remaining / 3_600_000
                        val mins = (remaining % 3_600_000) / 60_000
                        val secs = (remaining % 60_000) / 1_000
                        expiryText.text = String.format(Locale.US, "Expires in %02d:%02d:%02d", hrs, mins, secs)
                        delay(1000L)
                    }
                } catch (_: Exception) {
                    expiryText.text = "Expires soon"
                }
            }
        }

        fun updateCodeUI(code: String?, expiresAt: Long?) {
            countdownJob?.cancel()
            val now = System.currentTimeMillis()
            val isValid = !code.isNullOrBlank() && expiresAt != null && expiresAt > now
            if (isValid) {
                layoutCodeInactive.visibility = View.GONE
                layoutCodeActive.visibility = View.VISIBLE
                codeText.text = code
                startCountdown(expiresAt!!)
                onCodeUpdated?.invoke(code!!)
            } else {
                layoutCodeInactive.visibility = View.VISIBLE
                layoutCodeActive.visibility = View.GONE
                expiryText.text = ""
                onCodeUpdated?.invoke(
                    if (code != null && expiresAt != null && expiresAt <= now) "Expired" else "None"
                )
            }
        }

        updateCodeUI(initialInviteCode, initialExpiryMillis)

        btnSwitchToCode.setOnClickListener {
            layoutDirectInvitation.visibility = View.GONE
            layoutJoinStoreCode.visibility = View.VISIBLE
        }
        btnSwitchToDirect.setOnClickListener {
            layoutJoinStoreCode.visibility = View.GONE
            layoutDirectInvitation.visibility = View.VISIBLE
        }
        btnDone.setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener { dialog.dismiss() }

        copyBtnActive.setOnClickListener {
            val code = codeText.text.toString()
            if (code.isNotEmpty()) {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Store Code", code))
                Toast.makeText(activity, "Code copied.", Toast.LENGTH_SHORT).show()
            }
        }

        fun generateCode() {
            btnGenerateCodeInactive.isEnabled = false
            btnGenerateCodeActive.isEnabled = false
            activity.lifecycleScope.launch {
                try {
                    val uid = SupabaseProvider.client.auth.currentUserOrNull()?.id.orEmpty()
                    val roleRows = SupabaseProvider.client.postgrest["store_members"].select {
                        filter { eq("store_id", storeId); eq("user_id", uid) }
                        limit(1)
                    }.decodeList<StoreMemberLite>()
                    val isOwner = roleRows.firstOrNull()?.role.equals("owner", ignoreCase = true)
                    if (!isOwner) {
                        Toast.makeText(activity, "Only the owner can generate a code.", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val rows = SupabaseProvider.client.postgrest.rpc(
                        "regenerate_invite_code",
                        buildJsonObject { put("p_store_id", storeId) }
                    ).decodeList<InviteCodeReturn>()
                    val newCode = rows.firstOrNull()?.invite_code
                    val created = rows.firstOrNull()?.invite_code_created_at
                    val newExpiry = parseInviteCreatedMillis(created)?.plus(86_400_000L)

                    updateCodeUI(newCode, newExpiry)
                    Toast.makeText(activity, "Invite code updated.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        activity,
                        UiErrorFormatter.toUserMessage(e, "Unable to update invite code."),
                        Toast.LENGTH_SHORT
                    ).show()
                } finally {
                    btnGenerateCodeInactive.isEnabled = true
                    btnGenerateCodeActive.isEnabled = true
                }
            }
        }

        btnGenerateCodeInactive.setOnClickListener { generateCode() }
        btnGenerateCodeActive.setOnClickListener { generateCode() }

        btnRevokeCodeActive.setOnClickListener {
            btnRevokeCodeActive.isEnabled = false
            activity.lifecycleScope.launch {
                try {
                    val uid = SupabaseProvider.client.auth.currentUserOrNull()?.id.orEmpty()
                    val roleRows = SupabaseProvider.client.postgrest["store_members"].select {
                        filter { eq("store_id", storeId); eq("user_id", uid) }
                        limit(1)
                    }.decodeList<StoreMemberLite>()
                    val isOwner = roleRows.firstOrNull()?.role.equals("owner", ignoreCase = true)
                    if (!isOwner) {
                        Toast.makeText(activity, "Only the owner can revoke code.", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    SupabaseProvider.client.postgrest["stores"].update(
                        mapOf("invite_code" to null, "invite_code_created_at" to null)
                    ) { filter { eq("id", storeId) } }

                    updateCodeUI(null, null)
                    Toast.makeText(activity, "Invite code revoked.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        activity,
                        UiErrorFormatter.toUserMessage(e, "Could not revoke code."),
                        Toast.LENGTH_SHORT
                    ).show()
                } finally {
                    btnRevokeCodeActive.isEnabled = true
                }
            }
        }

        fun toggleInviteButton() {
            btnInvite.isEnabled = selectedUser != null
            btnInvite.alpha = if (selectedUser != null) 1.0f else 0.5f
        }
        toggleInviteButton()

        fun performSearch(query: String) {
            searchLoader.visibility = View.VISIBLE
            textNotFound.visibility = View.GONE
            userResultContainer.visibility = View.GONE
            selectedUser = null
            toggleInviteButton()

            activity.lifecycleScope.launch {
                try {
                    val results = SupabaseProvider.client.postgrest.rpc(
                        "search_app_user",
                        buildJsonObject { put("search_term", query) }
                    ).decodeList<SearchedUser>()

                    searchLoader.visibility = View.GONE
                    if (results.isNotEmpty()) {
                        val user = results[0]
                        selectedUser = user
                        userResultContainer.visibility = View.VISIBLE
                        foundName.text = user.name ?: "Unnamed User"
                        val code = user.user_code ?: "NO-ID"
                        val email = user.email ?: ""
                        foundDetails.text = "$code  |  $email"

                        if (!user.avatar_url.isNullOrBlank()) {
                            foundAvatar?.load(user.avatar_url) {
                                crossfade(true)
                                transformations(CircleCropTransformation())
                                error(R.drawable.avatar_default)
                            }
                        } else {
                            foundAvatar?.setImageResource(R.drawable.avatar_default)
                        }
                    } else {
                        textNotFound.text = "No matching user found."
                        textNotFound.visibility = View.VISIBLE
                    }
                } catch (_: Exception) {
                    searchLoader.visibility = View.GONE
                    textNotFound.text = "Could not search user."
                    textNotFound.visibility = View.VISIBLE
                }
                toggleInviteButton()
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchRunnable?.let { searchHandler.removeCallbacks(it) }
                inviteErrorText.visibility = View.GONE
                val q = s?.toString()?.trim().orEmpty()
                if (q.isEmpty()) {
                    searchLoader.visibility = View.GONE
                    textNotFound.visibility = View.GONE
                    userResultContainer.visibility = View.GONE
                    selectedUser = null
                    toggleInviteButton()
                    return
                }
                searchRunnable = Runnable { performSearch(q) }
                searchHandler.postDelayed(searchRunnable!!, 450L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnInvite.setOnClickListener {
            val user = selectedUser ?: return@setOnClickListener
            val roleText = spinnerRole.text.toString()
            val roleIdx = rolesDisplay.indexOf(roleText).coerceAtLeast(0)
            val selectedRole = rolesValue.getOrElse(roleIdx) { "employee" }

            ReusableDialogHelper.checkSukiAndInvite(
                context = activity,
                coroutineScope = activity.lifecycleScope,
                userId = user.id,
                userName = user.name ?: "Unnamed User",
                userEmail = user.email ?: "",
                storeId = storeId,
                selectedRoleValue = selectedRole,
                onStartInviting = {
                    btnInvite.text = "Inviting..."
                    btnInvite.isEnabled = false
                },
                onInvitationSent = {
                    Toast.makeText(activity, "Invitation sent to ${user.name}.", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                },
                onInvitationFailed = { error ->
                    if (error.isNotEmpty()) {
                        inviteErrorText.text = if (error.contains("already a member", ignoreCase = true)) {
                            "User is already a member."
                        } else {
                            "Could not send invitation."
                        }
                        inviteErrorText.visibility = View.VISIBLE
                    }
                    btnInvite.text = "Invite"
                    btnInvite.isEnabled = true
                }
            )
        }

        dialog.setOnDismissListener {
            countdownJob?.cancel()
            searchRunnable?.let { searchHandler.removeCallbacks(it) }
            onDismissed?.invoke()
        }
        dialog.show()
    }

    fun parseInviteCreatedMillis(createdIso: String?): Long? {
        if (createdIso.isNullOrBlank()) return null
        val clean = createdIso.trim().replace(" ", "T")
        val hasTz = clean.contains("+") || (clean.lastIndexOf("-") > clean.indexOf("T")) || clean.endsWith("Z")
        val parsedStr = if (hasTz) clean else "${clean}Z"
        return try {
            java.time.Instant.parse(parsedStr).toEpochMilli()
        } catch (_: Exception) {
            try {
                java.time.OffsetDateTime.parse(parsedStr).toInstant().toEpochMilli()
            } catch (_: Exception) {
                try {
                    java.time.LocalDateTime.parse(clean)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                } catch (_: Exception) { null }
            }
        }
    }
}
