package com.presyohan.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import io.github.jan.supabase.auth.auth
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Centralized Google Play Billing Library 9.2.1 manager for Presyohan Mobile.
 * Handles product queries, Monthly/Yearly offer selection, 1-tap proration upgrades,
 * server verification via Supabase Edge Function `verify-google-play-subscription`,
 * Restore Purchases, and Google Play subscription management deep links.
 */
object GooglePlayBillingManager {

    private const val TAG = "GooglePlayBilling"
    private const val PACKAGE_NAME = "com.presyohan.app"

    data class LivePlayOffer(
        val tierId: String,
        val productId: String,
        val basePlanId: String,
        val offerToken: String,
        val formattedPrice: String,
        val priceAmount: Double,
        val currencyCode: String,
        val isYearly: Boolean,
        val freeTrialLabel: String? = null,
        val recurringFormattedPrice: String? = null,
        val hasIntroDiscount: Boolean = false,
        val productDetails: ProductDetails
    )

    data class PurchaseOutcome(
        val tierId: String,
        val isPending: Boolean = false,
        val message: String = ""
    )

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jsonParser = Json { ignoreUnknownKeys = true }

    @Volatile
    private var billingClient: BillingClient? = null
    private var appContext: Context? = null

    private val cachedProductsById = mutableMapOf<String, ProductDetails>()
    private var pendingPurchaseCallback: ((Result<PurchaseOutcome>) -> Unit)? = null
    private var pendingTargetTierId: String? = null
    private var pendingExpectedAmount: Double? = null
    private var pendingCurrencyCode: String = "PHP"

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val callback = pendingPurchaseCallback
        val targetTier = pendingTargetTierId ?: "pro"
        val expectedAmount = pendingExpectedAmount
        val currency = pendingCurrencyCode

        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val purchase = purchases?.firstOrNull()
                if (purchase == null) {
                    clearPendingCallback()
                    callback?.invoke(Result.failure(Exception("No purchase returned from Google Play.")))
                    return@PurchasesUpdatedListener
                }
                handlePurchaseUpdate(purchase, targetTier, expectedAmount, currency, callback)
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                clearPendingCallback()
                callback?.invoke(Result.failure(UserCanceledException()))
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                clearPendingCallback()
                // Attempt automatic restore if the user already owns this plan
                val ctx = appContext
                if (ctx != null && callback != null) {
                    managerScope.launch {
                        val restore = restorePurchases(ctx)
                        if (restore.isSuccess && (restore.getOrNull()?.first ?: 0) > 0) {
                            callback.invoke(
                                Result.success(
                                    PurchaseOutcome(
                                        tierId = restore.getOrNull()?.second ?: targetTier,
                                        isPending = false,
                                        message = "Existing subscription restored."
                                    )
                                )
                            )
                        } else {
                            callback.invoke(
                                Result.failure(Exception("You already have an active Google Play subscription. Tap Restore Purchases to sync."))
                            )
                        }
                    }
                } else {
                    callback?.invoke(Result.failure(Exception("You already have this plan on Google Play.")))
                }
            }
            else -> {
                clearPendingCallback()
                Log.w(TAG, "Billing error ${billingResult.responseCode}: ${billingResult.debugMessage}")
                callback?.invoke(
                    Result.failure(Exception("Could not complete Google Play checkout. Please try again."))
                )
            }
        }
    }

    class UserCanceledException : Exception("Checkout cancelled.")

    private fun clearPendingCallback() {
        pendingPurchaseCallback = null
        pendingTargetTierId = null
        pendingExpectedAmount = null
    }

    private fun ensureClient(context: Context): BillingClient {
        appContext = context.applicationContext
        val existing = billingClient
        if (existing != null) return existing

        val pendingParams = PendingPurchasesParams.newBuilder()
            .enableOneTimeProducts()
            .build()

        val client = BillingClient.newBuilder(context.applicationContext)
            .enablePendingPurchases(pendingParams)
            .enableAutoServiceReconnection()
            .setListener(purchasesUpdatedListener)
            .build()

        billingClient = client
        return client
    }

    private suspend fun ensureConnected(context: Context): BillingClient? =
        suspendCancellableCoroutine { cont ->
            val client = ensureClient(context)
            if (client.isReady) {
                if (cont.isActive) cont.resume(client)
                return@suspendCancellableCoroutine
            }

            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (!cont.isActive) return
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        cont.resume(client)
                    } else {
                        Log.w(TAG, "Billing setup failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                        cont.resume(null)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    // enableAutoServiceReconnection() handles reconnecting automatically on next call
                    Log.d(TAG, "Billing service disconnected.")
                }
            })
        }

    /**
     * Queries live Google Play ProductDetails for all 4 paid Presyohan tiers
     * and returns resolved offers for the requested billing cycle (Monthly or Yearly).
     */
    suspend fun queryLiveOffers(
        context: Context,
        isYearly: Boolean
    ): Map<String, LivePlayOffer> = withContext(Dispatchers.IO) {
        val client = ensureConnected(context) ?: return@withContext emptyMap()
        val paidTiers = listOf("pro", "vip", "vip_multi", "vip_chain")
            .map { SubscriptionManager.getTierInfo(it) }

        val productList = paidTiers.map { tier ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(tier.resolvePlayProductId())
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }

        val queryParams = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        val fetchedDetails = suspendCancellableCoroutine<List<ProductDetails>> { cont ->
            client.queryProductDetailsAsync(queryParams) { billingResult, queryProductDetailsResult ->
                if (!cont.isActive) return@queryProductDetailsAsync
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    cont.resume(queryProductDetailsResult.productDetailsList)
                } else {
                    Log.w(TAG, "queryProductDetailsAsync failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                    cont.resume(emptyList())
                }
            }
        }

        synchronized(cachedProductsById) {
            fetchedDetails.forEach { pd -> cachedProductsById[pd.productId] = pd }
        }

        val offersByTier = mutableMapOf<String, LivePlayOffer>()
        paidTiers.forEach { tier ->
            val pid = tier.resolvePlayProductId()
            val pd = synchronized(cachedProductsById) { cachedProductsById[pid] } ?: return@forEach
            val resolved = resolveOfferForTier(pd, tier, isYearly)
            if (resolved != null) {
                offersByTier[tier.id] = resolved
            }
        }
        offersByTier
    }

    private fun resolveOfferForTier(
        pd: ProductDetails,
        tier: SubscriptionTierInfo,
        isYearly: Boolean
    ): LivePlayOffer? {
        val allOffers = pd.subscriptionOfferDetails.orEmpty()
        if (allOffers.isEmpty()) return null

        val targetBasePlan = tier.resolvePlayBasePlanId(isYearly)
        val matchingBasePlan = allOffers.filter { it.basePlanId.equals(targetBasePlan, ignoreCase = true) }
        val pool = if (matchingBasePlan.isNotEmpty()) matchingBasePlan else allOffers

        val preferredOfferId = tier.activePlayOfferId?.trim()?.takeIf { it.isNotBlank() }
        val chosenOffer = when {
            preferredOfferId != null -> {
                pool.firstOrNull { it.offerId.equals(preferredOfferId, ignoreCase = true) }
                    ?: pool.firstOrNull { it.offerId != null }
                    ?: pool.first()
            }
            else -> {
                // Prefer any eligible promotional/free-trial offer first, else standard base plan
                pool.firstOrNull { !it.offerId.isNullOrBlank() } ?: pool.first()
            }
        }

        val phases = chosenOffer.pricingPhases.pricingPhaseList
        if (phases.isEmpty()) return null

        val freePhase = phases.firstOrNull { it.priceAmountMicros == 0L }
        val firstPaidPhase = phases.firstOrNull { it.priceAmountMicros > 0L } ?: phases.last()
        val recurringPhase = phases.lastOrNull { it.priceAmountMicros > 0L } ?: firstPaidPhase
        val hasIntroDiscount = firstPaidPhase.priceAmountMicros < recurringPhase.priceAmountMicros
        val trialLabel = freePhase?.billingPeriod?.let { formatIsoBillingPeriod(it) }

        return LivePlayOffer(
            tierId = tier.id,
            productId = pd.productId,
            basePlanId = chosenOffer.basePlanId,
            offerToken = chosenOffer.offerToken,
            formattedPrice = firstPaidPhase.formattedPrice,
            priceAmount = firstPaidPhase.priceAmountMicros / 1_000_000.0,
            currencyCode = firstPaidPhase.priceCurrencyCode.ifBlank { "PHP" },
            isYearly = isYearly,
            freeTrialLabel = trialLabel,
            recurringFormattedPrice = if (hasIntroDiscount) recurringPhase.formattedPrice else null,
            hasIntroDiscount = hasIntroDiscount,
            productDetails = pd
        )
    }

    private fun formatIsoBillingPeriod(iso: String): String? {
        return when (iso.uppercase(Locale.US)) {
            "P7D", "P1W" -> "7-day free trial"
            "P14D", "P2W" -> "14-day free trial"
            "P3D" -> "3-day free trial"
            "P1M" -> "1-month free trial"
            else -> null
        }
    }

    /**
     * Launches Google Play Billing checkout for the chosen tier & cycle.
     * Automatically attaches replacement params when switching between existing Play subscriptions.
     */
    fun launchSubscriptionPurchase(
        activity: Activity,
        tierId: String,
        isYearly: Boolean,
        onResult: (Result<PurchaseOutcome>) -> Unit
    ) {
        managerScope.launch {
            val client = ensureConnected(activity)
            if (client == null) {
                onResult(Result.failure(Exception("Google Play Billing is unavailable on this device.")))
                return@launch
            }

            val userId = SupabaseAuthService.getCurrentUserId()
            if (userId.isNullOrBlank()) {
                onResult(Result.failure(Exception("Please sign in first before subscribing.")))
                return@launch
            }

            val offers = queryLiveOffers(activity, isYearly)
            val offer = offers[tierId.lowercase(Locale.US)]
            if (offer == null) {
                onResult(
                    Result.failure(
                        Exception("This plan is not yet active on Google Play. Please try again later.")
                    )
                )
                return@launch
            }

            // Check if the user already holds an active Google Play subscription for seamless proration upgrade/downgrade
            // (including switching between Monthly and Yearly base plans on the same product).
            // Guard: if the user already owns this EXACT product AND same billing cycle, restore/sync cleanly
            // instead of sending a duplicate replacement request that Google Play rejects.
            val existingPurchases = queryActiveSubPurchases(client)
            val activeSub = existingPurchases.firstOrNull {
                it.purchaseState == Purchase.PurchaseState.PURCHASED &&
                    it.products.firstOrNull() != null
            }

            if (activeSub != null && activeSub.products.first().equals(offer.productId, ignoreCase = true)) {
                val activeBasePlan = runCatching { SupabaseAuthService.getUserProfile()?.google_play_base_plan_id }.getOrNull()
                val sameBasePlan = activeBasePlan.isNullOrBlank() ||
                    activeBasePlan.equals(offer.basePlanId, ignoreCase = true)
                if (sameBasePlan) {
                    val verifyRes = verifyPurchaseWithServer(activity, activeSub, offer.priceAmount, offer.currencyCode)
                    if (verifyRes.isSuccess) {
                        val syncedTier = verifyRes.getOrDefault(tierId.lowercase(Locale.US))
                        runCatching { SubscriptionManager.fetchUserSubscriptionDetails(activity) }
                        onResult(
                            Result.success(
                                PurchaseOutcome(
                                    tierId = syncedTier,
                                    isPending = false,
                                    message = "Your active Google Play plan has been synced."
                                )
                            )
                        )
                        return@launch
                    }
                }
            }

            val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(offer.productDetails)
                .setOfferToken(offer.offerToken)

            val flowBuilder = BillingFlowParams.newBuilder()
                .setObfuscatedAccountId(userId)

            if (activeSub != null) {
                val oldProductId = activeSub.products.first()
                val replacementParams =
                    BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                        .setOldProductId(oldProductId)
                        .setReplacementMode(
                            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.WITH_TIME_PRORATION
                        )
                        .build()
                productParamsBuilder.setSubscriptionProductReplacementParams(replacementParams)

                val updateParams = BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                    .setOldPurchaseToken(activeSub.purchaseToken)
                    .build()
                flowBuilder.setSubscriptionUpdateParams(updateParams)
            }

            flowBuilder.setProductDetailsParamsList(listOf(productParamsBuilder.build()))

            pendingPurchaseCallback = onResult
            pendingTargetTierId = tierId.lowercase(Locale.US)
            pendingExpectedAmount = offer.priceAmount
            pendingCurrencyCode = offer.currencyCode

            val launchResult = client.launchBillingFlow(activity, flowBuilder.build())
            if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                clearPendingCallback()
                Log.w(TAG, "launchBillingFlow failed (${launchResult.responseCode}): ${launchResult.debugMessage}")
                onResult(Result.failure(Exception("Could not open Google Play checkout.")))
            }
        }
    }

    private fun handlePurchaseUpdate(
        purchase: Purchase,
        targetTier: String,
        expectedAmount: Double?,
        currency: String,
        callback: ((Result<PurchaseOutcome>) -> Unit)?
    ) {
        clearPendingCallback()

        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
            callback?.invoke(
                Result.success(
                    PurchaseOutcome(
                        tierId = targetTier,
                        isPending = true,
                        message = "Payment is pending confirmation. Your plan unlocks automatically once Google Play clears it."
                    )
                )
            )
            return
        }

        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
            callback?.invoke(Result.failure(Exception("Purchase was not completed.")))
            return
        }

        val ctx = appContext
        if (ctx == null) {
            callback?.invoke(Result.failure(Exception("Unable to verify purchase right now.")))
            return
        }

        managerScope.launch {
            val verifyRes = verifyPurchaseWithServer(ctx, purchase, expectedAmount, currency)
            if (verifyRes.isSuccess) {
                val syncedTier = verifyRes.getOrDefault(targetTier)
                try {
                    SubscriptionManager.fetchUserSubscriptionDetails(ctx)
                } catch (_: Exception) {}
                callback?.invoke(
                    Result.success(
                        PurchaseOutcome(
                            tierId = syncedTier,
                            isPending = false,
                            message = "Subscription verified."
                        )
                    )
                )
            } else {
                callback?.invoke(
                    Result.failure(
                        verifyRes.exceptionOrNull()
                            ?: Exception("Payment received, but verification failed. Tap Restore Purchases to retry.")
                    )
                )
            }
        }
    }

    private suspend fun queryActiveSubPurchases(client: BillingClient): List<Purchase> =
        suspendCancellableCoroutine { cont ->
            val params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
            client.queryPurchasesAsync(params) { result, purchasesList ->
                if (!cont.isActive) return@queryPurchasesAsync
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    cont.resume(purchasesList)
                } else {
                    cont.resume(emptyList())
                }
            }
        }

    /**
     * Queries Google Play for any active subscription owned by this device's Play account
     * and verifies each with our Supabase Edge Function `verify-google-play-subscription`.
     * Returns Pair(verifiedCount, latestTierId).
     */
    suspend fun restorePurchases(context: Context): Result<Pair<Int, String?>> = withContext(Dispatchers.IO) {
        try {
            val client = ensureConnected(context)
                ?: return@withContext Result.failure(Exception("Google Play Billing is unavailable."))

            val purchases = queryActiveSubPurchases(client)
                .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }

            if (purchases.isEmpty()) {
                return@withContext Result.success(0 to null)
            }

            var syncedCount = 0
            var lastTier: String? = null
            var lastError: Throwable? = null

            for (purchase in purchases) {
                val res = verifyPurchaseWithServer(context, purchase, null, "PHP")
                if (res.isSuccess) {
                    syncedCount++
                    lastTier = res.getOrNull() ?: lastTier
                } else {
                    lastError = res.exceptionOrNull()
                }
            }

            if (syncedCount > 0) {
                try {
                    SubscriptionManager.fetchUserSubscriptionDetails(context)
                } catch (_: Exception) {}
                Result.success(syncedCount to lastTier)
            } else {
                Result.failure(lastError ?: Exception("Could not restore your Google Play subscription."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun verifyPurchaseWithServer(
        context: Context,
        purchase: Purchase,
        expectedAmount: Double?,
        currency: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        if (baseUrl.isBlank() || anonKey.isBlank()) {
            return@withContext Result.failure(Exception("Server configuration missing."))
        }

        try {
            SupabaseAuthService.refreshSessionIfExpired()
        } catch (_: Exception) {}

        val accessToken = SupabaseProvider.client.auth.currentSessionOrNull()?.accessToken
        if (accessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Session expired. Please sign in again."))
        }

        val http = HttpClient(OkHttp)
        try {
            val payload = buildJsonObject {
                put("purchaseToken", purchase.purchaseToken)
                purchase.products.firstOrNull()?.let { put("productId", it) }
                if (expectedAmount != null && expectedAmount > 0.0) {
                    put("amount", expectedAmount)
                }
                put("currency", currency)
            }

            val response = http.post("$baseUrl/functions/v1/verify-google-play-subscription") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header("apikey", anonKey)
                contentType(ContentType.Application.Json)
                setBody(payload.toString())
            }

            val rawBody = response.bodyAsText()
            val parsed = runCatching { jsonParser.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            if (response.status.value in 200..299 && parsed?.get("success")?.jsonPrimitive?.booleanOrNull == true) {
                val tier = parsed["subscription_tier"]?.jsonPrimitive?.contentOrNull ?: "pro"
                Result.success(tier)
            } else {
                val errMsg = parsed?.get("error")?.jsonPrimitive?.contentOrNull
                    ?: "Could not verify purchase with server."
                Log.w(TAG, "Server verify failed (${response.status.value}): $rawBody")
                Result.failure(Exception(errMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "verifyPurchaseWithServer exception", e)
            Result.failure(Exception("Could not reach server to verify payment. Check connection and tap Restore Purchases."))
        } finally {
            http.close()
        }
    }

    /**
     * Opens Google Play's native Subscription Manager for cancelling or changing payment methods.
     */
    fun openGooglePlayManageSubscriptions(context: Context, productId: String? = null) {
        val url = if (!productId.isNullOrBlank()) {
            "https://play.google.com/store/account/subscriptions?sku=${Uri.encode(productId)}&package=$PACKAGE_NAME"
        } else {
            "https://play.google.com/store/account/subscriptions?package=$PACKAGE_NAME"
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Fallback to general Play Store subscriptions page
            runCatching {
                val fallback = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/account/subscriptions")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(fallback)
            }
        }
    }
}
