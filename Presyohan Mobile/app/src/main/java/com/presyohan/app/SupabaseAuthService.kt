package com.presyohan.app

import android.content.Context
import io.ktor.client.request.*
import io.ktor.http.*
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull

object SupabaseAuthService {
    private val client get() = SupabaseProvider.client

    fun getCurrentUserId(): String? {
        return client.auth.currentUserOrNull()?.id
    }

    suspend fun signInEmail(email: String, password: String): Boolean = withContext(Dispatchers.IO) {
        try {
            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            // Only succeed if a session exists (email may require verification)
            client.auth.currentSessionOrNull() != null
        } catch (e: Exception) {
            throw RuntimeException(e.localizedMessage ?: "Supabase email sign-in failed")
        }
    }

    // Native Google Sign-In: exchange ID token with Supabase (no browser)
    suspend fun signInWithGoogleIdToken(idToken: String): Boolean = withContext(Dispatchers.IO) {
        try {
            client.auth.signInWith(IDToken) {
                provider = Google
                this.idToken = idToken
            }
            client.auth.currentSessionOrNull() != null
        } catch (e: Exception) {
            // Surface a clearer message upstream
            throw RuntimeException(e.localizedMessage ?: "Supabase ID token exchange failed")
        }
    }

    // OAuth (browser) can be added later if needed; mobile uses native GoogleSignIn

    suspend fun signUpEmail(name: String, email: String, password: String) = withContext(Dispatchers.IO) {
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
            // Pass name metadata directly to raw_user_meta_data
            // This ensures the database trigger 'handle_new_user' gets the name on creation!
            data = kotlinx.serialization.json.buildJsonObject {
                put("name", name)
            }
        }
        true
    }

    suspend fun emailExists(email: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = client.postgrest.rpc("email_exists", buildJsonObject {
                put("p_email", email)
            })
            response.decodeAs<Boolean>()
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error checking email existence: ${e.message}", e)
            false
        }
    }

    // Resend signup verification email (Supabase REST: POST /auth/v1/resend)
    suspend fun resendSignupEmail(email: String): Boolean = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL
        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        if (baseUrl.isBlank() || anonKey.isBlank()) throw RuntimeException("Supabase is not configured")

        val url = "$baseUrl/auth/v1/resend"
        val http = io.ktor.client.HttpClient(io.ktor.client.engine.okhttp.OkHttp)
        try {
            val response = http.post(url) {
                header("apikey", anonKey)
                header(io.ktor.http.HttpHeaders.Authorization, "Bearer $anonKey")
                contentType(io.ktor.http.ContentType.Application.Json)
                setBody("{" +
                    "\"type\":\"signup\"," +
                    "\"email\":\"$email\"" +
                    "}")
            }
            response.status.value in 200..299
        } catch (e: Exception) {
            throw RuntimeException(e.localizedMessage ?: "Failed to resend verification email")
        } finally {
            http.close()
        }
    }

    fun isLoggedIn(): Boolean {
        return client.auth.currentSessionOrNull() != null
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        client.auth.signOut()
    }

    suspend fun refreshSessionIfExpired() = withContext(Dispatchers.IO) {
        try {
            val session = client.auth.currentSessionOrNull()
            if (session != null) {
                client.auth.refreshCurrentSession()
                android.util.Log.d("SupabaseAuth", "Successfully verified/refreshed session")
            }
        } catch (e: Exception) {
            android.util.Log.w("SupabaseAuth", "Failed to refresh session: ${e.localizedMessage}")
        }
    }

    // Non-suspend helper for immediate display name (auth metadata/email only)
    fun getDisplayNameImmediate(): String {
        val metaAny: Any? = client.auth.currentUserOrNull()?.userMetadata
        val metaName = when (metaAny) {
            is Map<*, *> -> metaAny["name"] as? String
            is JsonObject -> metaAny["name"]?.jsonPrimitive?.contentOrNull
            else -> null
        }
        if (!metaName.isNullOrBlank()) return metaName
        return client.auth.currentUserOrNull()?.email ?: ""
    }

    suspend fun getUserProfile(): AppUserRow? = withContext(Dispatchers.IO) {
        val currentUser = client.auth.currentUserOrNull() ?: return@withContext null
        val uid = currentUser.id

        // 1. Get metadata (always available locally in cached session)
        val metaAny: Any? = currentUser.userMetadata
        val metaName = when (metaAny) {
            is Map<*, *> -> metaAny["name"] as? String ?: (metaAny["full_name"] as? String)
            is JsonObject -> metaAny["name"]?.jsonPrimitive?.contentOrNull ?: metaAny["full_name"]?.jsonPrimitive?.contentOrNull
            else -> null
        }
        val metaAvatar = when (metaAny) {
            is Map<*, *> -> {
                val m = metaAny as Map<*, *>
                (m["avatar_url"] as? String)
                    ?: (m["picture"] as? String)
                    ?: (m["photo_url"] as? String)
                    ?: (m["photoURL"] as? String)
                    ?: (m["image"] as? String)
                    ?: (m["avatar"] as? String)
            }
            is JsonObject -> {
                metaAny["avatar_url"]?.jsonPrimitive?.contentOrNull
                    ?: metaAny["picture"]?.jsonPrimitive?.contentOrNull
                    ?: metaAny["photo_url"]?.jsonPrimitive?.contentOrNull
                    ?: metaAny["photoURL"]?.jsonPrimitive?.contentOrNull
                    ?: metaAny["image"]?.jsonPrimitive?.contentOrNull
                    ?: metaAny["avatar"]?.jsonPrimitive?.contentOrNull
            }
            else -> null
        }

        // 2. Try fetching from database
        try {
            val rows = client.postgrest["app_users"].select {
                filter { eq("id", uid) }
                limit(1)
            }.decodeList<AppUserRow>()
            val dbRow = rows.firstOrNull()
            if (dbRow != null) {
                val mergedName = if (dbRow.name.isNullOrBlank()) metaName else dbRow.name
                val mergedAvatar = if (dbRow.avatar_url.isNullOrBlank()) metaAvatar else dbRow.avatar_url
                return@withContext dbRow.copy(name = mergedName, avatar_url = mergedAvatar)
            }
        } catch (e: Exception) {
            android.util.Log.w("SupabaseAuth", "Failed to fetch profile from DB, falling back to metadata: ${e.localizedMessage}")
        }

        // 3. Fallback to metadata-only row
        return@withContext AppUserRow(
            id = uid,
            name = metaName,
            email = currentUser.email,
            avatar_url = metaAvatar
        )
    }

    // Deprecated wrapper for backward compatibility if used elsewhere
    suspend fun getDisplayName(): String? {
        val profile = getUserProfile()
        return profile?.name
    }

    suspend fun updateUserHeartbeat(): Boolean = withContext(Dispatchers.IO) {
        val uid = client.auth.currentUserOrNull()?.id ?: return@withContext false
        try {
            val isoString = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US).format(java.util.Date())
            client.postgrest["app_users"].update(
                buildJsonObject { put("last_activity_at", isoString) }
            ) {
                filter { eq("id", uid) }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun isOnboardingCompleted(): Boolean {
        val user = client.auth.currentUserOrNull() ?: return false
        val meta = user.userMetadata ?: return false
        val elem = meta["onboarding_completed"]?.jsonPrimitive
        return elem?.booleanOrNull ?: (elem?.contentOrNull?.toBoolean() ?: false)
    }

    suspend fun setOnboardingCompleted() = withContext(Dispatchers.IO) {
        try {
            val currentMeta = client.auth.currentUserOrNull()?.userMetadata ?: buildJsonObject {}
            val mergedMeta = buildJsonObject {
                currentMeta.forEach { (key, value) ->
                    put(key, value)
                }
                put("onboarding_completed", true)
            }
            client.auth.updateUser {
                data = mergedMeta
            }
        } catch (_: Exception) {}
    }

    suspend fun updateProfile(name: String?, avatarUrl: String?): Boolean = withContext(Dispatchers.IO) {
        val currentUser = client.auth.currentUserOrNull() ?: return@withContext false
        val uid = currentUser.id
        try {
            // Update auth metadata (merging to preserve onboarding / password flags)
            val currentMeta = currentUser.userMetadata ?: buildJsonObject {}
            val mergedMeta = buildJsonObject {
                currentMeta.forEach { (key, value) ->
                    put(key, value)
                }
                if (name != null) put("name", name)
                if (avatarUrl != null) put("avatar_url", avatarUrl)
            }
            client.auth.updateUser {
                data = mergedMeta
            }

            val dbPayload = buildJsonObject {
                put("id", uid)
                if (name != null) put("name", name)
                if (avatarUrl != null) put("avatar_url", avatarUrl)
            }

            // Try upserting by primary key id (matches web profile upsert logic)
            var upserted = false
            try {
                client.postgrest["app_users"].upsert(dbPayload)
                upserted = true
            } catch (e: Exception) {
                android.util.Log.d("SupabaseAuth", "Upsert by id failed, falling back to auth_uid: ${e.localizedMessage}")
            }

            // Fallback for older schemas where auth_uid is a separate column and id is not auth.uid()
            if (!upserted) {
                val dbPayloadFallback = buildJsonObject {
                    put("id", uid)
                    put("auth_uid", uid)
                    if (name != null) put("name", name)
                    if (avatarUrl != null) put("avatar_url", avatarUrl)
                }
                client.postgrest["app_users"].upsert(dbPayloadFallback)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun uploadAvatar(bytes: ByteArray, fileExtension: String): String? = withContext(Dispatchers.IO) {
        val currentUser = client.auth.currentUserOrNull() ?: return@withContext null
        val uid = currentUser.id
        val fileName = "$uid-${System.currentTimeMillis()}.$fileExtension"
        try {
            val bucket = client.storage.from("avatars")
            
            // 1. Fetch current profile to check if there is an old avatar
            val oldProfile = getUserProfile()
            val oldAvatarUrl = oldProfile?.avatar_url

            // 2. Upload new avatar
            bucket.upload(fileName, bytes) {
                upsert = true
            }
            val newPublicUrl = bucket.publicUrl(fileName)

            // 3. Clean up/delete the old avatar from storage if it is hosted on Supabase avatars bucket
            if (!oldAvatarUrl.isNullOrBlank() && oldAvatarUrl.contains("/avatars/")) {
                val rawFileName = oldAvatarUrl.substringAfterLast("/avatars/")
                val oldFileName = rawFileName.substringBefore("?")
                if (oldFileName.isNotBlank() && oldFileName != fileName) {
                    try {
                        bucket.delete(oldFileName)
                        android.util.Log.d("SupabaseAuth", "Successfully deleted old avatar: $oldFileName")
                    } catch (e: Exception) {
                        android.util.Log.w("SupabaseAuth", "Failed to delete old avatar $oldFileName: ${e.localizedMessage}")
                    }
                }
            }

            newPublicUrl
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getContactInfo(): AppContactInfoRow? = withContext(Dispatchers.IO) {
        try {
            val rows = client.postgrest["app_contact_info"].select {
                filter { eq("id", "default") }
                limit(1)
            }.decodeList<AppContactInfoRow>()
            rows.firstOrNull()
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error fetching contact info: ${e.message}", e)
            null
        }
    }

    suspend fun getUserRating(): AppRatingRow? = withContext(Dispatchers.IO) {
        val uid = client.auth.currentUserOrNull()?.id ?: return@withContext null
        try {
            val rows = client.postgrest["app_ratings"].select {
                filter { eq("user_id", uid) }
                limit(1)
            }.decodeList<AppRatingRow>()
            rows.firstOrNull()
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error fetching user rating: ${e.message}", e)
            null
        }
    }

    suspend fun upsertUserRating(rating: Int, reason: String?): Boolean = withContext(Dispatchers.IO) {
        val uid = client.auth.currentUserOrNull()?.id ?: return@withContext false
        try {
            val payload = buildJsonObject {
                put("user_id", uid)
                put("rating", rating)
                if (reason != null) {
                    put("reason", reason)
                } else {
                    put("reason", kotlinx.serialization.json.JsonNull)
                }
            }
            client.postgrest["app_ratings"].upsert(payload) {
                onConflict = "user_id"
            }
            true
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error upserting user rating: ${e.message}", e)
            false
        }
    }

    suspend fun getContactMessages(): List<ContactMessageRow> = withContext(Dispatchers.IO) {
        try {
            client.postgrest["contact_messages"].select {
                order("created_at", order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
            }.decodeList<ContactMessageRow>()
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error fetching contact messages: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun postContactMessage(message: String, parentId: String? = null): Boolean = withContext(Dispatchers.IO) {
        val uid = client.auth.currentUserOrNull()?.id ?: return@withContext false
        try {
            val payload = buildJsonObject {
                put("user_id", uid)
                put("message", message)
                if (parentId != null) put("parent_id", parentId)
            }
            client.postgrest["contact_messages"].insert(payload)
            true
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error posting contact message: ${e.message}", e)
            false
        }
    }

    suspend fun deleteContactMessage(id: String): Boolean = withContext(Dispatchers.IO) {
        try {
            client.postgrest["contact_messages"].delete {
                filter { eq("id", id) }
            }
            true
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error deleting contact message: ${e.message}", e)
            false
        }
    }

    suspend fun getUserProfiles(userIds: List<String>): List<AppUserRow> = withContext(Dispatchers.IO) {
        if (userIds.isEmpty()) return@withContext emptyList()
        try {
            client.postgrest["app_users"].select {
                filter {
                    isIn("id", userIds)
                }
            }.decodeList<AppUserRow>()
        } catch (e: Exception) {
            android.util.Log.e("SupabaseAuth", "Error fetching profiles for messages: ${e.message}", e)
            emptyList()
        }
    }
}

// Made public for header usage
@kotlinx.serialization.Serializable
data class AppUserRow(
    val id: String,
    val name: String? = null,
    val email: String? = null,
    val user_code: String? = null,
    val avatar_url: String? = null,
    val role: String? = "user",
    val subscription_tier: String? = "free",
    val subscription_expires_at: String? = null,
    val subscription_auto_renew: Boolean? = false,
    val subscription_source: String? = "free",
    val subscription_status: String? = "inactive",
    val google_play_product_id: String? = null,
    val google_play_base_plan_id: String? = null
)

@kotlinx.serialization.Serializable
data class AppContactInfoRow(
    val id: String,
    val location: String,
    val email: String,
    val number: String,
    val updated_at: String
)

@kotlinx.serialization.Serializable
data class AppRatingRow(
    val id: String? = null,
    val user_id: String,
    val rating: Int,
    val reason: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)

@kotlinx.serialization.Serializable
data class ContactMessageRow(
    val id: String? = null,
    val user_id: String,
    val message: String,
    val parent_id: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)

