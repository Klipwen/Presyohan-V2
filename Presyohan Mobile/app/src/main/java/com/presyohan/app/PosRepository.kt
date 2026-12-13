package com.presyohan.app

import android.content.Context
import android.util.Log
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Unified data & RPC layer for the Upgraded Store POS System.
 * All Supabase POS RPCs, offline fallback queuing, and formatting helpers live here.
 */
object PosRepository {

    private const val TAG = "PosRepository"
    private val client get() = SupabaseProvider.client

    // =========================================================================
    // 1. Inventory & Products
    // =========================================================================

    suspend fun fetchStoreProducts(
        storeId: String,
        categoryFilter: String? = null,
        searchQuery: String? = null
    ): Result<List<PosProductItem>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = client.postgrest.rpc(
                "get_pos_store_products",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_category_filter", categoryFilter?.takeIf { it.isNotBlank() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
                    put("p_search_query", searchQuery?.takeIf { it.isNotBlank() }?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
                }
            ).decodeAs<JsonArray>()

            val products = rawArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.str("product_id") ?: return@mapNotNull null
                PosProductItem(
                    id = id,
                    name = obj.str("name") ?: "Item",
                    description = obj.str("description") ?: "",
                    category = obj.str("category")?.ifBlank { "Uncategorized" } ?: "Uncategorized",
                    price = obj.dbl("price") ?: 0.0,
                    unit = obj.str("unit") ?: "",
                    stockCurrent = obj.int("stock_quantity") ?: 0,
                    lowStockThreshold = (obj.int("low_stock_threshold") ?: 10).coerceAtLeast(0),
                    categoryId = obj.str("category_id"),
                    isPublic = obj.bool("is_public") ?: false
                )
            }
            Result.success(products)
        } catch (e: Exception) {
            Log.e(TAG, "fetchStoreProducts failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun updateProductStock(
        productId: String,
        newStock: Int,
        lowThreshold: Int? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "update_product_stock",
                buildJsonObject {
                    put("p_product_id", productId)
                    put("p_new_stock", newStock.coerceAtLeast(0))
                    if (lowThreshold != null) put("p_low_threshold", lowThreshold.coerceAtLeast(0)) else put("p_low_threshold", JsonNull)
                }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "updateProductStock failed for $productId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun bulkRestockProducts(
        storeId: String,
        updates: List<PosBulkStockUpdate>
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (updates.isEmpty()) return@withContext Result.success(0)
            val updatesJson = buildJsonArray {
                updates.forEach { u ->
                    add(
                        buildJsonObject {
                            put("product_id", u.productId)
                            put("new_stock", u.newStock.coerceAtLeast(0))
                            if (u.lowStockThreshold != null) {
                                put("low_stock_threshold", u.lowStockThreshold.coerceAtLeast(0))
                            }
                        }
                    )
                }
            }
            val raw = client.postgrest.rpc(
                "bulk_restock_products",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_updates", updatesJson)
                }
            ).decodeAs<JsonObject>()
            Result.success(raw.int("updated_count") ?: updates.size)
        } catch (e: Exception) {
            Log.e(TAG, "bulkRestockProducts failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun setStoreActiveMode(
        storeId: String,
        mode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleaned = if (mode.equals("standard", ignoreCase = true)) "standard" else "pos"
            val raw = client.postgrest.rpc(
                "set_store_active_mode",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_mode", cleaned)
                }
            ).decodeAs<JsonObject>()
            Result.success(raw.str("active_store_mode") ?: cleaned)
        } catch (e: Exception) {
            Log.e(TAG, "setStoreActiveMode failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchStoreModeState(storeId: String): Pair<Boolean, String>? = withContext(Dispatchers.IO) {
        // 1. Prefer server-side auto-expiry RPC so expired VIP plans stop POS even if creator is offline
        try {
            val raw = client.postgrest.rpc(
                "get_store_effective_mode",
                buildJsonObject { put("p_store_id", storeId) }
            ).decodeAs<JsonObject>()
            val upgraded = raw.bool("is_pos_upgraded") ?: false
            val mode = raw.str("active_store_mode")?.lowercase(Locale.US)?.trim() ?: "pos"
            return@withContext upgraded to if (upgraded) mode else "standard"
        } catch (_: Exception) {
            // Fallback to direct stores query with client-side expiry check
        }

        try {
            val rows = client.postgrest["stores"].select {
                filter { eq("id", storeId) }
                limit(1)
            }.decodeAs<JsonArray>()
            val obj = rows.firstOrNull() as? JsonObject ?: return@withContext null
            val rawUpgraded = obj.bool("is_pos_upgraded") ?: false
            val rawTier = obj.str("subscription_tier") ?: "free"
            val rawExp = obj.str("subscription_expires_at")
            val isExpired = rawTier.lowercase(Locale.US) != "free" &&
                !rawExp.isNullOrBlank() &&
                SubscriptionManager.calculateSubscriptionDetails(rawTier, rawExp, false).isExpired
            val upgraded = rawUpgraded && !isExpired
            val mode = obj.str("active_store_mode")?.lowercase(Locale.US)?.trim() ?: "pos"
            upgraded to if (upgraded) mode else "standard"
        } catch (e: Exception) {
            Log.w(TAG, "fetchStoreModeState failed for $storeId: ${e.message}")
            null
        }
    }

    suspend fun fetchStoreUpgradeEligibility(storeId: String): PosStoreUpgradeEligibility? = withContext(Dispatchers.IO) {
        try {
            val raw = client.postgrest.rpc(
                "get_store_upgrade_eligibility",
                buildJsonObject { put("p_store_id", storeId) }
            ).decodeAs<JsonObject>()
            PosStoreUpgradeEligibility(
                storeId = raw.str("store_id") ?: storeId,
                isStoreCreator = raw.bool("is_store_creator") ?: true,
                creatorUserId = raw.str("creator_user_id"),
                creatorName = raw.str("creator_name")?.ifBlank { "the store creator" } ?: "the store creator",
                isPosUpgraded = raw.bool("is_pos_upgraded") ?: false,
                activeStoreMode = raw.str("active_store_mode") ?: "pos",
                subscriptionTier = raw.str("subscription_tier")?.lowercase(Locale.US)?.trim() ?: "vip",
                subscriptionExpiresAt = raw.str("subscription_expires_at")
            )
        } catch (e: Exception) {
            Log.w(TAG, "fetchStoreUpgradeEligibility fallback: ${e.message}")
            null
        }
    }

    suspend fun deleteProduct(productId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "delete_pos_product",
                buildJsonObject { put("p_product_id", productId) }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteProduct failed for $productId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchStoreInventoryEnabled(storeId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val rows = client.postgrest["stores"].select {
                filter { eq("id", storeId) }
                limit(1)
            }.decodeAs<JsonArray>()
            val obj = rows.firstOrNull() as? JsonObject
            obj?.bool("inventory_tracking_enabled") ?: false
        } catch (e: Exception) {
            Log.w(TAG, "fetchStoreInventoryEnabled fallback to false: ${e.message}")
            false
        }
    }

    suspend fun setStoreInventoryTracking(
        storeId: String,
        enabled: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val raw = client.postgrest.rpc(
                "set_store_inventory_tracking",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_enabled", enabled)
                }
            ).decodeAs<JsonObject>()
            Result.success(raw.bool("inventory_tracking_enabled") ?: enabled)
        } catch (e: Exception) {
            Log.e(TAG, "setStoreInventoryTracking failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchStoreDefaultLowStock(storeId: String): Int = withContext(Dispatchers.IO) {
        try {
            val rows = client.postgrest["stores"].select {
                filter { eq("id", storeId) }
                limit(1)
            }.decodeAs<JsonArray>()
            val obj = rows.firstOrNull() as? JsonObject
            (obj?.int("default_low_stock_threshold") ?: 10).coerceAtLeast(0)
        } catch (e: Exception) {
            Log.w(TAG, "fetchStoreDefaultLowStock fallback to 10: ${e.message}")
            10
        }
    }

    suspend fun updateStoreDefaultLowStock(
        storeId: String,
        threshold: Int,
        applyToExisting: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val raw = client.postgrest.rpc(
                "update_store_default_low_stock",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_threshold", threshold.coerceAtLeast(0))
                    put("p_apply_to_existing", applyToExisting)
                }
            ).decodeAs<JsonObject>()
            Result.success(raw.int("updated_products") ?: 0)
        } catch (e: Exception) {
            Log.e(TAG, "updateStoreDefaultLowStock failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 2. Pending Orders Queue (Hold / Park & Delete)
    // =========================================================================

    suspend fun fetchPendingOrders(storeId: String): Result<List<PosOrderRecord>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = client.postgrest.rpc(
                "get_pos_orders_with_items",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_status", "pending")
                    put("p_limit", 50)
                }
            ).decodeAs<JsonArray>()

            val orders = rawArray.mapNotNull { parseOrderRecord(it) }
            Result.success(orders)
        } catch (e: Exception) {
            Log.e(TAG, "fetchPendingOrders failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun holdPendingOrder(
        storeId: String,
        customerName: String? = null,
        notes: String? = null,
        items: List<PosCartLine>
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            if (items.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Basket is empty"))
            }
            val raw = client.postgrest.rpc(
                "create_pending_pos_order",
                buildJsonObject {
                    put("p_store_id", storeId)
                    putNullableString("p_customer_name", customerName)
                    putNullableString("p_notes", notes)
                    put("p_items", encodeCartItems(items))
                }
            ).decodeAs<JsonObject>()

            val orderId = raw.str("order_id") ?: ""
            val orderNumber = raw.str("order_number") ?: ""
            Result.success(orderId to orderNumber)
        } catch (e: Exception) {
            Log.e(TAG, "holdPendingOrder failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deletePendingOrder(orderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "delete_pending_pos_order",
                buildJsonObject { put("p_order_id", orderId) }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deletePendingOrder failed for $orderId: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 3. Checkout (Online Atomic RPC + Weak-Signal Offline Fallback)
    // =========================================================================

    suspend fun completeOrder(
        context: Context,
        storeId: String,
        pendingOrderId: String? = null,
        paymentMethod: String,
        amountTendered: Double,
        paymentReference: String? = null,
        customerName: String? = null,
        customerPhone: String? = null,
        customerUserId: String? = null,
        isSuki: Boolean = false,
        items: List<PosCartLine>
    ): Result<PosCompletedReceipt> = withContext(Dispatchers.IO) {
        val normalizedMethod = paymentMethod.lowercase(Locale.US).trim()
        if (normalizedMethod !in setOf("cash", "utang", "gcash")) {
            return@withContext Result.failure(IllegalArgumentException("Unsupported payment method"))
        }
        if (items.isEmpty() && pendingOrderId.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Cannot complete an empty order"))
        }
        if (normalizedMethod == "utang" && customerName.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Customer name is required for Utang"))
        }

        val clientOrderUuid = UUID.randomUUID().toString()
        val nowIso = currentUtcIso()
        val totalAmount = items.sumOf { it.subtotal }
        val resolvedTendered = when (normalizedMethod) {
            "cash" -> amountTendered.coerceAtLeast(totalAmount)
            "gcash" -> totalAmount
            else -> 0.0
        }
        val resolvedChange = if (normalizedMethod == "cash") {
            (resolvedTendered - totalAmount).coerceAtLeast(0.0)
        } else {
            0.0
        }

        try {
            val raw = executeCompleteOrderRpc(
                storeId = storeId,
                clientOrderUuid = clientOrderUuid,
                pendingOrderId = pendingOrderId,
                paymentMethod = normalizedMethod,
                amountTendered = resolvedTendered,
                paymentReference = paymentReference,
                customerName = customerName,
                customerPhone = customerPhone,
                customerUserId = customerUserId,
                isSuki = isSuki,
                items = items,
                completedAtIso = nowIso
            )

            val receipt = PosCompletedReceipt(
                orderId = raw.str("order_id") ?: "",
                orderNumber = raw.str("order_number") ?: "",
                clientOrderUuid = raw.str("client_order_uuid") ?: clientOrderUuid,
                totalAmount = raw.dbl("total_amount") ?: totalAmount,
                amountTendered = raw.dbl("amount_tendered") ?: resolvedTendered,
                changeAmount = raw.dbl("change_amount") ?: resolvedChange,
                paymentMethod = raw.str("payment_method") ?: normalizedMethod,
                paymentReference = raw.str("payment_reference") ?: paymentReference,
                customerName = raw.str("customer_name") ?: customerName,
                cashierName = raw.str("cashier_name") ?: SupabaseAuthService.getDisplayNameImmediate(),
                completedAtIso = raw.str("completed_at") ?: nowIso,
                items = items.mapIndexed { idx, line ->
                    PosOrderItemRecord(
                        id = "line_$idx",
                        productId = line.productId,
                        productName = line.productName,
                        unit = line.unit,
                        unitPrice = line.unitPrice,
                        quantity = line.quantity,
                        subtotal = line.subtotal
                    )
                },
                isPendingSync = false
            )
            Result.success(receipt)
        } catch (e: Exception) {
            if (isLikelyNetworkError(e)) {
                val localNumber = PosOfflineQueue.generateLocalOrderNumber(context)
                val cashierName = SupabaseAuthService.getDisplayNameImmediate()
                val offlineEntry = PendingOfflineOrder(
                    clientOrderUuid = clientOrderUuid,
                    storeId = storeId,
                    localOrderNumber = localNumber,
                    pendingOrderId = pendingOrderId,
                    paymentMethod = normalizedMethod,
                    amountTendered = resolvedTendered,
                    changeAmount = resolvedChange,
                    paymentReference = paymentReference?.takeIf { it.isNotBlank() },
                    customerName = customerName?.takeIf { it.isNotBlank() },
                    customerPhone = customerPhone?.takeIf { it.isNotBlank() },
                    customerUserId = customerUserId?.takeIf { it.isNotBlank() },
                    isSuki = isSuki,
                    cashierName = cashierName,
                    items = items,
                    totalAmount = totalAmount,
                    createdAtIso = nowIso,
                    lastError = e.localizedMessage ?: "Weak or unavailable signal"
                )
                PosOfflineQueue.enqueue(context, offlineEntry)

                val offlineReceipt = PosCompletedReceipt(
                    orderId = "offline_$clientOrderUuid",
                    orderNumber = localNumber,
                    clientOrderUuid = clientOrderUuid,
                    totalAmount = totalAmount,
                    amountTendered = resolvedTendered,
                    changeAmount = resolvedChange,
                    paymentMethod = normalizedMethod,
                    paymentReference = paymentReference,
                    customerName = customerName,
                    cashierName = cashierName,
                    completedAtIso = nowIso,
                    items = items.mapIndexed { idx, line ->
                        PosOrderItemRecord(
                            id = "offline_line_$idx",
                            productId = line.productId,
                            productName = line.productName,
                            unit = line.unit,
                            unitPrice = line.unitPrice,
                            quantity = line.quantity,
                            subtotal = line.subtotal
                        )
                    },
                    isPendingSync = true
                )
                Result.success(offlineReceipt)
            } else {
                Log.e(TAG, "completeOrder server error: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    suspend fun syncOfflineQueue(context: Context, storeId: String): PosSyncResult = withContext(Dispatchers.IO) {
        val pending = PosOfflineQueue.getForStore(context, storeId)
        if (pending.isEmpty()) {
            return@withContext PosSyncResult(syncedCount = 0, failedCount = 0)
        }

        var synced = 0
        var failed = 0
        var lastErr: String? = null

        // Replay oldest first so order numbering follows checkout chronology
        for (entry in pending.reversed()) {
            try {
                executeCompleteOrderRpc(
                    storeId = entry.storeId,
                    clientOrderUuid = entry.clientOrderUuid,
                    pendingOrderId = entry.pendingOrderId,
                    paymentMethod = entry.paymentMethod,
                    amountTendered = entry.amountTendered,
                    paymentReference = entry.paymentReference,
                    customerName = entry.customerName,
                    customerPhone = entry.customerPhone,
                    customerUserId = entry.customerUserId,
                    isSuki = entry.isSuki,
                    items = entry.items,
                    completedAtIso = entry.createdAtIso
                )
                PosOfflineQueue.remove(context, entry.clientOrderUuid)
                synced++
            } catch (e: Exception) {
                failed++
                lastErr = e.localizedMessage ?: "Sync failed"
                PosOfflineQueue.updateLastError(context, entry.clientOrderUuid, lastErr)
                Log.w(TAG, "Offline order ${entry.localOrderNumber} retry failed: $lastErr")
            }
        }

        PosSyncResult(syncedCount = synced, failedCount = failed, lastError = lastErr)
    }

    private suspend fun executeCompleteOrderRpc(
        storeId: String,
        clientOrderUuid: String,
        pendingOrderId: String?,
        paymentMethod: String,
        amountTendered: Double,
        paymentReference: String?,
        customerName: String?,
        customerPhone: String?,
        customerUserId: String?,
        isSuki: Boolean,
        items: List<PosCartLine>,
        completedAtIso: String
    ): JsonObject {
        return client.postgrest.rpc(
            "complete_pos_order",
            buildJsonObject {
                put("p_store_id", storeId)
                put("p_client_order_uuid", clientOrderUuid)
                putNullableString("p_pending_order_id", pendingOrderId)
                put("p_payment_method", paymentMethod)
                put("p_amount_tendered", amountTendered)
                putNullableString("p_payment_reference", paymentReference)
                putNullableString("p_customer_name", customerName)
                putNullableString("p_customer_phone", customerPhone)
                putNullableString("p_customer_user_id", customerUserId)
                put("p_is_suki", isSuki)
                put("p_items", encodeCartItems(items))
                put("p_completed_at", completedAtIso)
            }
        ).decodeAs<JsonObject>()
    }

    // =========================================================================
    // 4. Transactions Archive & Void
    // =========================================================================

    suspend fun fetchTransactions(
        context: Context,
        storeId: String,
        limit: Int = 100
    ): Result<List<PosOrderRecord>> = withContext(Dispatchers.IO) {
        val offlineRecords = PosOfflineQueue.getForStore(context, storeId)
            .map { PosOfflineQueue.toOrderRecord(it) }

        try {
            val rawArray = client.postgrest.rpc(
                "get_pos_orders_with_items",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_status", JsonNull)
                    put("p_limit", limit)
                }
            ).decodeAs<JsonArray>()

            val remoteOrders = rawArray
                .mapNotNull { parseOrderRecord(it) }
                .filter { it.status == "completed" || it.status == "cancelled" }

            // Deduplicate if an offline order already synced
            val remoteUuids = remoteOrders.mapNotNull { it.clientOrderUuid }.toSet()
            val unsyncedOnly = offlineRecords.filter { it.clientOrderUuid !in remoteUuids }

            Result.success(unsyncedOnly + remoteOrders)
        } catch (e: Exception) {
            Log.e(TAG, "fetchTransactions failed for $storeId: ${e.message}", e)
            if (offlineRecords.isNotEmpty()) {
                Result.success(offlineRecords)
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun voidOrder(orderId: String, reason: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "void_pos_order",
                buildJsonObject {
                    put("p_order_id", orderId)
                    putNullableString("p_reason", reason)
                }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "voidOrder failed for $orderId: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 5. Dashboard Summary (Role-Aware Net Profit, Hourly Trend, Top Products)
    // =========================================================================

    suspend fun fetchDashboardSummary(storeId: String): Result<PosDashboardSummary> = withContext(Dispatchers.IO) {
        try {
            val tzOffsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
            val raw = client.postgrest.rpc(
                "get_pos_dashboard_summary",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_tz_offset_minutes", tzOffsetMinutes)
                }
            ).decodeAs<JsonObject>()

            val hourly = raw["hourly_sales"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosHourlySaleBucket(
                    hour = obj.int("hour") ?: 0,
                    amount = obj.dbl("amount") ?: 0.0,
                    orders = obj.int("orders") ?: 0
                )
            } ?: emptyList()

            val parsedThreeHour = raw["three_hour_sales"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosThreeHourBucket(
                    blockIndex = obj.int("block_index") ?: 0,
                    startHour = obj.int("start_hour") ?: 0,
                    endHour = obj.int("end_hour") ?: 3,
                    amount = obj.dbl("amount") ?: 0.0,
                    orders = obj.int("orders") ?: 0
                )
            } ?: emptyList()
            val threeHour = if (parsedThreeHour.size == 8) {
                parsedThreeHour
            } else {
                buildThreeHourBucketsFromHourly(hourly)
            }

            val topProducts = raw["top_products"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosTopProductStat(
                    productName = obj.str("product_name") ?: "",
                    unit = obj.str("unit") ?: "",
                    quantitySold = obj.int("quantity_sold") ?: 0,
                    revenue = obj.dbl("revenue") ?: 0.0
                )
            } ?: emptyList()

            val memberSales = raw["member_sales"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosMemberSaleStat(
                    userId = obj.str("user_id") ?: "",
                    name = obj.str("name")?.ifBlank { "Staff" } ?: "Staff",
                    role = obj.str("role") ?: "employee",
                    avatarUrl = obj.str("avatar_url"),
                    orderCount = obj.int("order_count") ?: 0,
                    totalSales = obj.dbl("total_sales") ?: 0.0
                )
            } ?: emptyList()

            Result.success(
                PosDashboardSummary(
                    userRole = raw.str("user_role") ?: "employee",
                    canViewFinancials = raw.bool("can_view_financials") ?: false,
                    activeStoreMode = raw.str("active_store_mode")?.lowercase(Locale.US)?.trim() ?: "pos",
                    inventoryTrackingEnabled = raw.bool("inventory_tracking_enabled") ?: false,
                    todayGrossSales = raw.dbl("today_gross_sales") ?: 0.0,
                    todayCashSales = raw.dbl("today_cash_sales") ?: 0.0,
                    todayGcashSales = raw.dbl("today_gcash_sales") ?: 0.0,
                    todayUtangSales = raw.dbl("today_utang_sales") ?: 0.0,
                    todayOrderCount = raw.int("today_order_count") ?: 0,
                    pendingOrderCount = raw.int("pending_order_count") ?: 0,
                    todayExpenses = raw.dbl("today_expenses"),
                    monthExpenses = raw.dbl("month_expenses"),
                    todayNetProfit = raw.dbl("today_net_profit"),
                    activeUtangTotal = raw.dbl("active_utang_total") ?: 0.0,
                    activeUtangAccounts = raw.int("active_utang_accounts") ?: 0,
                    totalProductCount = raw.int("total_product_count") ?: 0,
                    totalStockUnits = raw.lng("total_stock_units") ?: 0L,
                    lowStockCount = raw.int("low_stock_count") ?: 0,
                    defaultLowStockThreshold = (raw.int("default_low_stock_threshold") ?: 10).coerceAtLeast(0),
                    hourlySales = hourly,
                    threeHourSales = threeHour,
                    topProducts = topProducts,
                    memberSales = memberSales
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "fetchDashboardSummary failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchDailySalesChart(
        storeId: String,
        targetDateIso: String? = null,
        memberUserId: String? = null
    ): Result<PosDailyChartData> = withContext(Dispatchers.IO) {
        try {
            val tzOffsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
            val raw = client.postgrest.rpc(
                "get_pos_daily_sales_chart",
                buildJsonObject {
                    put("p_store_id", storeId)
                    putNullableString("p_target_date", targetDateIso)
                    put("p_tz_offset_minutes", tzOffsetMinutes)
                    putNullableString("p_member_user_id", memberUserId)
                }
            ).decodeAs<JsonObject>()

            val buckets = raw["buckets"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosThreeHourBucket(
                    blockIndex = obj.int("block_index") ?: 0,
                    startHour = obj.int("start_hour") ?: 0,
                    endHour = obj.int("end_hour") ?: 3,
                    amount = obj.dbl("amount") ?: 0.0,
                    orders = obj.int("orders") ?: 0
                )
            } ?: emptyThreeHourBuckets()

            val members = raw["members"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val uid = obj.str("user_id") ?: return@mapNotNull null
                PosMemberSaleStat(
                    userId = uid,
                    name = obj.str("name")?.ifBlank { "Staff" } ?: "Staff",
                    role = obj.str("role") ?: "employee",
                    avatarUrl = obj.str("avatar_url"),
                    orderCount = obj.int("order_count") ?: 0,
                    totalSales = obj.dbl("total_sales") ?: 0.0
                )
            } ?: emptyList()

            Result.success(
                PosDailyChartData(
                    targetDateIso = raw.str("target_date") ?: (targetDateIso ?: todayDateKey()),
                    totalSales = raw.dbl("total_sales") ?: 0.0,
                    orderCount = raw.int("order_count") ?: 0,
                    buckets = if (buckets.size == 8) buckets else emptyThreeHourBuckets(),
                    members = members
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "fetchDailySalesChart failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchMonthlySalesChart(
        storeId: String,
        year: Int,
        monthOneBased: Int,
        memberUserId: String? = null
    ): Result<PosMonthlyChartData> = withContext(Dispatchers.IO) {
        try {
            val tzOffsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
            val raw = client.postgrest.rpc(
                "get_pos_monthly_sales_chart",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_year", year)
                    put("p_month", monthOneBased.coerceIn(1, 12))
                    put("p_tz_offset_minutes", tzOffsetMinutes)
                    putNullableString("p_member_user_id", memberUserId)
                }
            ).decodeAs<JsonObject>()

            val days = raw["days"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosMonthlyDayBucket(
                    day = obj.int("day") ?: 1,
                    dateIso = obj.str("date") ?: "",
                    amount = obj.dbl("amount") ?: 0.0,
                    orders = obj.int("orders") ?: 0
                )
            } ?: emptyList()

            val members = raw["members"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val uid = obj.str("user_id") ?: return@mapNotNull null
                PosMemberSaleStat(
                    userId = uid,
                    name = obj.str("name")?.ifBlank { "Staff" } ?: "Staff",
                    role = obj.str("role") ?: "employee",
                    avatarUrl = obj.str("avatar_url"),
                    orderCount = obj.int("order_count") ?: 0,
                    totalSales = obj.dbl("total_sales") ?: 0.0
                )
            } ?: emptyList()

            Result.success(
                PosMonthlyChartData(
                    year = raw.int("year") ?: year,
                    month = raw.int("month") ?: monthOneBased,
                    daysInMonth = raw.int("days_in_month") ?: days.size.coerceAtLeast(28),
                    totalSales = raw.dbl("total_sales") ?: 0.0,
                    orderCount = raw.int("order_count") ?: 0,
                    days = days,
                    members = members
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "fetchMonthlySalesChart failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 6. Lista Utang Ledger & Connected Suki Directory
    // =========================================================================

    suspend fun fetchUtangList(
        storeId: String,
        includeSettled: Boolean = false
    ): Result<List<PosUtangItem>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = try {
                client.postgrest.rpc(
                    "get_pos_utang_list",
                    buildJsonObject {
                        put("p_store_id", storeId)
                        put("p_include_settled", includeSettled)
                    }
                ).decodeAs<JsonArray>()
            } catch (_: Exception) {
                client.postgrest["lista_utang"].select {
                    filter {
                        eq("store_id", storeId)
                        if (!includeSettled) {
                            isIn("status", listOf("unpaid", "partial"))
                        }
                    }
                    order("updated_at", Order.DESCENDING)
                }.decodeAs<JsonArray>()
            }

            val list = rawArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val updatedAt = obj.str("updated_at") ?: obj.str("created_at")
                PosUtangItem(
                    id = id,
                    customerName = obj.str("customer_name") ?: "Customer",
                    phone = obj.str("customer_phone") ?: "",
                    isSuki = obj.bool("is_suki") ?: false,
                    isSelfUtang = obj.bool("is_self_utang") ?: false,
                    balance = obj.dbl("remaining_balance") ?: 0.0,
                    lastDate = formatTimestampShort(updatedAt),
                    totalCredit = obj.dbl("total_credit") ?: 0.0,
                    amountPaid = obj.dbl("amount_paid") ?: 0.0,
                    status = obj.str("status") ?: "unpaid",
                    note = obj.str("note"),
                    orderId = obj.str("order_id"),
                    customerUserId = obj.str("customer_user_id"),
                    createdBy = obj.str("created_by"),
                    recordedByName = obj.str("recorded_by_name") ?: "",
                    staffAvatarUrl = obj.str("staff_avatar_url"),
                    recordedByAvatarUrl = obj.str("recorded_by_avatar_url"),
                    rawUpdatedAt = updatedAt
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Log.e(TAG, "fetchUtangList failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun addManualUtang(
        storeId: String,
        customerName: String,
        customerPhone: String? = null,
        customerUserId: String? = null,
        isSuki: Boolean = false,
        amount: Double,
        note: String? = null,
        isSelfUtang: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "add_manual_utang",
                buildJsonObject {
                    put("p_store_id", storeId)
                    putNullableString("p_customer_name", customerName)
                    putNullableString("p_customer_phone", customerPhone)
                    putNullableString("p_customer_user_id", customerUserId)
                    put("p_is_suki", isSuki)
                    put("p_amount", amount)
                    putNullableString("p_note", note)
                    put("p_is_self_utang", isSelfUtang)
                }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "addManualUtang failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun settleUtangPayment(
        utangId: String,
        amount: Double,
        paymentMethod: String = "cash",
        note: String? = null
    ): Result<Double> = withContext(Dispatchers.IO) {
        try {
            val raw = client.postgrest.rpc(
                "settle_utang_payment",
                buildJsonObject {
                    put("p_utang_id", utangId)
                    put("p_amount", amount)
                    put("p_payment_method", paymentMethod.lowercase(Locale.US).trim())
                    putNullableString("p_note", note)
                }
            ).decodeAs<JsonObject>()
            val remaining = raw.dbl("remaining_balance") ?: 0.0
            Result.success(remaining)
        } catch (e: Exception) {
            Log.e(TAG, "settleUtangPayment failed for $utangId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchUtangPayments(utangId: String): Result<List<PosUtangPaymentRecord>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = client.postgrest["lista_utang_payments"].select {
                filter { eq("utang_id", utangId) }
                order("created_at", Order.DESCENDING)
            }.decodeAs<JsonArray>()

            val list = rawArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                PosUtangPaymentRecord(
                    id = obj.str("id") ?: "",
                    utangId = obj.str("utang_id") ?: utangId,
                    amount = obj.dbl("amount") ?: 0.0,
                    paymentMethod = obj.str("payment_method") ?: "cash",
                    note = obj.str("note"),
                    recordedByName = obj.str("recorded_by_name") ?: "",
                    createdAt = formatTimestampShort(obj.str("created_at"))
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Log.e(TAG, "fetchUtangPayments failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchStoreSukis(storeId: String): Result<List<PosSukiOption>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = client.postgrest.rpc(
                "get_store_sukis",
                buildJsonObject { put("p_store_id", storeId) }
            ).decodeAs<JsonArray>()

            val list = rawArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val status = obj.str("status") ?: "active"
                if (!status.equals("active", ignoreCase = true)) return@mapNotNull null
                val uid = obj.str("user_id") ?: return@mapNotNull null
                PosSukiOption(
                    userId = uid,
                    name = obj.str("name") ?: "Suki Customer",
                    userCode = obj.str("user_code") ?: "",
                    status = status
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Log.e(TAG, "fetchStoreSukis failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 7. Store Expenses (Owner / Manager only)
    // =========================================================================

    suspend fun fetchExpenses(
        storeId: String,
        limit: Int = 100
    ): Result<List<PosExpenseItem>> = withContext(Dispatchers.IO) {
        try {
            val rawArray = client.postgrest["lista_expenses"].select {
                filter { eq("store_id", storeId) }
                order("expense_date", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeAs<JsonArray>()

            val list = rawArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val rawDate = obj.str("expense_date") ?: obj.str("created_at")
                PosExpenseItem(
                    id = id,
                    category = obj.str("category") ?: "Other",
                    description = obj.str("description") ?: "",
                    amount = obj.dbl("amount") ?: 0.0,
                    date = formatTimestampShort(rawDate),
                    loggedByName = obj.str("logged_by_name") ?: "",
                    rawExpenseDate = rawDate
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Log.e(TAG, "fetchExpenses failed for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun addExpense(
        storeId: String,
        category: String,
        amount: Double,
        description: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "add_store_expense",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_category", category.trim().ifBlank { "Other" })
                    put("p_amount", amount)
                    put("p_description", description.trim())
                    put("p_expense_date", JsonNull)
                }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "addExpense failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(expenseId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            client.postgrest.rpc(
                "delete_store_expense",
                buildJsonObject { put("p_expense_id", expenseId) }
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteExpense failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 8. Formatting & Mapping Helpers (Single Source of Truth)
    // =========================================================================

    fun formatPeso(amount: Double): String = String.format(Locale.US, "₱ %,.2f", amount)

    fun formatPaymentMethodLabel(method: String): String = when (method.lowercase(Locale.US).trim()) {
        "gcash" -> "GCash"
        "utang" -> "Utang"
        else -> "Cash"
    }

    fun buildItemsSummary(items: List<PosOrderItemRecord>): String {
        if (items.isEmpty()) return "No items recorded"
        val preview = items.take(2).joinToString(", ") { "${it.productName} x${it.quantity}" }
        val remaining = items.size - 2
        return if (remaining > 0) {
            "Items: $preview (+$remaining more)"
        } else {
            "Items: $preview"
        }
    }

    fun formatRoleDisplay(role: String?): String = when (role?.lowercase(Locale.US)?.trim()) {
        "owner" -> "Owner"
        "manager" -> "Manager"
        else -> "Sales Staff"
    }

    fun emptyThreeHourBuckets(): List<PosThreeHourBucket> = (0..7).map { idx ->
        PosThreeHourBucket(
            blockIndex = idx,
            startHour = idx * 3,
            endHour = (idx + 1) * 3,
            amount = 0.0,
            orders = 0
        )
    }

    fun buildThreeHourBucketsFromHourly(hourly: List<PosHourlySaleBucket>): List<PosThreeHourBucket> {
        val amounts = DoubleArray(8)
        val orders = IntArray(8)
        hourly.forEach { bucket ->
            val blk = (bucket.hour.coerceIn(0, 23)) / 3
            amounts[blk] += bucket.amount
            orders[blk] += bucket.orders
        }
        return (0..7).map { idx ->
            PosThreeHourBucket(
                blockIndex = idx,
                startHour = idx * 3,
                endHour = (idx + 1) * 3,
                amount = amounts[idx],
                orders = orders[idx]
            )
        }
    }

    fun todayDateKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun formatDateKey(iso: String?): String {
        val date = parseIsoDate(iso) ?: return todayDateKey()
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
    }

    fun formatTimeOnly(iso: String?): String {
        val date = parseIsoDate(iso) ?: return "Just now"
        return SimpleDateFormat("h:mm a", Locale.US).format(date)
    }

    fun formatDateHeaderLabel(dateKey: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val date = parser.parse(dateKey) ?: return dateKey
            val nowCal = Calendar.getInstance()
            val targetCal = Calendar.getInstance().apply { time = date }
            val niceDate = SimpleDateFormat("MMM d, yyyy", Locale.US).format(date)
            when {
                nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                    nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR) ->
                    "Today - $niceDate"
                nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                    nowCal.get(Calendar.DAY_OF_YEAR) - 1 == targetCal.get(Calendar.DAY_OF_YEAR) ->
                    "Yesterday - $niceDate"
                else -> SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(date)
            }
        } catch (_: Exception) {
            dateKey
        }
    }

    fun toTransactionItem(order: PosOrderRecord): PosTransactionItem {
        val rawIso = order.completedAt ?: order.createdAt
        return PosTransactionItem(
            orderId = order.orderNumber,
            timestamp = formatTimestampShort(rawIso),
            paymentMethod = formatPaymentMethodLabel(order.paymentMethod),
            isPendingSync = order.isPendingSync,
            itemsSummary = buildItemsSummary(order.items),
            totalAmount = order.totalAmount,
            recordId = order.id,
            clientOrderUuid = order.clientOrderUuid,
            status = order.status,
            amountTendered = order.amountTendered,
            changeAmount = order.changeAmount,
            paymentReference = order.paymentReference,
            customerName = order.customerName,
            cashierUserId = order.cashierUserId,
            cashierName = order.cashierName,
            cashierAvatarUrl = order.cashierAvatarUrl,
            cashierRole = order.cashierRole,
            rawTimestampIso = rawIso,
            timeOnlyLabel = formatTimeOnly(rawIso),
            dateKey = formatDateKey(rawIso),
            items = order.items,
            syncError = order.syncError
        )
    }

    fun formatTimestampShort(iso: String?): String {
        val date = parseIsoDate(iso) ?: return "Just now"
        val nowCal = Calendar.getInstance()
        val targetCal = Calendar.getInstance().apply { time = date }
        val timeFmt = SimpleDateFormat("h:mm a", Locale.US)

        return when {
            nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR) ->
                "Today, ${timeFmt.format(date)}"
            nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                nowCal.get(Calendar.DAY_OF_YEAR) - 1 == targetCal.get(Calendar.DAY_OF_YEAR) ->
                "Yesterday, ${timeFmt.format(date)}"
            else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(date)
        }
    }

    fun isSameLocalDay(iso: String?): Boolean {
        val date = parseIsoDate(iso) ?: return false
        val nowCal = Calendar.getInstance()
        val targetCal = Calendar.getInstance().apply { time = date }
        return nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
    }

    fun isSameLocalMonth(iso: String?): Boolean {
        val date = parseIsoDate(iso) ?: return false
        val nowCal = Calendar.getInstance()
        val targetCal = Calendar.getInstance().apply { time = date }
        return nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.MONTH) == targetCal.get(Calendar.MONTH)
    }

    private fun parseIsoDate(iso: String?): Date? {
        if (iso.isNullOrBlank()) return null
        val cleaned = iso.trim()
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    fmt.timeZone = TimeZone.getTimeZone("UTC")
                }
                return fmt.parse(cleaned)
            } catch (_: Exception) {}
        }
        return null
    }

    private fun currentUtcIso(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun isLikelyNetworkError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is IOException || cur is UnknownHostException || cur is SocketTimeoutException) {
                return true
            }
            val msg = cur.message?.lowercase(Locale.US) ?: ""
            if (msg.contains("unable to resolve host") ||
                msg.contains("failed to connect") ||
                msg.contains("timeout") ||
                msg.contains("network is unreachable") ||
                msg.contains("connection reset") ||
                msg.contains("no address associated")
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun encodeCartItems(items: List<PosCartLine>): JsonArray = buildJsonArray {
        items.forEach { line ->
            add(
                buildJsonObject {
                    putNullableString("product_id", line.productId)
                    put("product_name", line.productName)
                    put("unit", line.unit)
                    put("unit_price", line.unitPrice)
                    put("quantity", line.quantity)
                }
            )
        }
    }

    private fun parseOrderRecord(element: JsonElement): PosOrderRecord? {
        val obj = element as? JsonObject ?: return null
        val id = obj.str("id") ?: return null
        val items = obj["items"]?.jsonArray?.mapNotNull { itemElem ->
            val itemObj = itemElem as? JsonObject ?: return@mapNotNull null
            PosOrderItemRecord(
                id = itemObj.str("id") ?: "",
                productId = itemObj.str("product_id"),
                productName = itemObj.str("product_name") ?: "Item",
                unit = itemObj.str("unit") ?: "",
                unitPrice = itemObj.dbl("unit_price") ?: 0.0,
                quantity = itemObj.int("quantity") ?: 1,
                subtotal = itemObj.dbl("subtotal") ?: 0.0
            )
        } ?: emptyList()

        return PosOrderRecord(
            id = id,
            storeId = obj.str("store_id") ?: "",
            orderNumber = obj.str("order_number") ?: "",
            clientOrderUuid = obj.str("client_order_uuid"),
            cashierUserId = obj.str("cashier_user_id"),
            cashierName = obj.str("cashier_name") ?: "",
            cashierAvatarUrl = obj.str("cashier_avatar_url"),
            cashierRole = obj.str("cashier_role") ?: "employee",
            customerName = obj.str("customer_name"),
            customerPhone = obj.str("customer_phone"),
            totalAmount = obj.dbl("total_amount") ?: 0.0,
            amountTendered = obj.dbl("amount_tendered") ?: 0.0,
            changeAmount = obj.dbl("change_amount") ?: 0.0,
            paymentMethod = obj.str("payment_method") ?: "cash",
            paymentReference = obj.str("payment_reference"),
            status = obj.str("status") ?: "completed",
            notes = obj.str("notes"),
            createdAt = obj.str("created_at"),
            completedAt = obj.str("completed_at"),
            cancelledAt = obj.str("cancelled_at"),
            items = items,
            isPendingSync = false
        )
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putNullableString(key: String, value: String?) {
        val cleaned = value?.trim()
        if (cleaned.isNullOrEmpty()) {
            put(key, JsonNull)
        } else {
            put(key, cleaned)
        }
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull

    private fun JsonObject.dbl(key: String): Double? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.int(key: String): Int? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull

    private fun JsonObject.lng(key: String): Long? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.booleanOrNull
}
