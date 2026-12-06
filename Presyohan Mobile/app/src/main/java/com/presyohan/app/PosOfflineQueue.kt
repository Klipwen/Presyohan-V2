package com.presyohan.app

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Durable local queue for weak-signal / offline POS checkouts.
 * Every entry carries a unique clientOrderUuid so server retries are 100% idempotent.
 */
object PosOfflineQueue {

    private const val PREFS_NAME = "presyohan_pos_offline_queue_v1"
    private const val KEY_QUEUE = "queued_orders"
    private const val KEY_LOCAL_SEQ = "local_seq_counter"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    @Synchronized
    fun generateLocalOrderNumber(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getInt(KEY_LOCAL_SEQ, 0) + 1
        prefs.edit().putInt(KEY_LOCAL_SEQ, next).apply()
        val year = SimpleDateFormat("yyyy", Locale.US).format(Date())
        return String.format(Locale.US, "OFF-%s-%03d", year, next)
    }

    @Synchronized
    fun enqueue(context: Context, order: PendingOfflineOrder) {
        val all = readAll(context).toMutableList()
        if (all.none { it.clientOrderUuid == order.clientOrderUuid }) {
            all.add(0, order)
            writeAll(context, all)
        }
    }

    @Synchronized
    fun getAll(context: Context): List<PendingOfflineOrder> = readAll(context)

    @Synchronized
    fun getForStore(context: Context, storeId: String): List<PendingOfflineOrder> {
        if (storeId.isBlank()) return emptyList()
        return readAll(context).filter { it.storeId == storeId }
    }

    @Synchronized
    fun getCountForStore(context: Context, storeId: String): Int = getForStore(context, storeId).size

    @Synchronized
    fun remove(context: Context, clientOrderUuid: String) {
        val all = readAll(context).filterNot { it.clientOrderUuid == clientOrderUuid }
        writeAll(context, all)
    }

    @Synchronized
    fun updateLastError(context: Context, clientOrderUuid: String, errorMessage: String?) {
        val all = readAll(context).map { entry ->
            if (entry.clientOrderUuid == clientOrderUuid) {
                entry.copy(lastError = errorMessage)
            } else {
                entry
            }
        }
        writeAll(context, all)
    }

    fun toOrderRecord(entry: PendingOfflineOrder): PosOrderRecord {
        return PosOrderRecord(
            id = "offline_${entry.clientOrderUuid}",
            storeId = entry.storeId,
            orderNumber = entry.localOrderNumber,
            clientOrderUuid = entry.clientOrderUuid,
            cashierName = entry.cashierName,
            customerName = entry.customerName,
            customerPhone = entry.customerPhone,
            totalAmount = entry.totalAmount,
            amountTendered = entry.amountTendered,
            changeAmount = entry.changeAmount,
            paymentMethod = entry.paymentMethod,
            paymentReference = entry.paymentReference,
            status = "completed",
            createdAt = entry.createdAtIso,
            completedAt = entry.createdAtIso,
            items = entry.items.mapIndexed { idx, line ->
                PosOrderItemRecord(
                    id = "offline_item_$idx",
                    productId = line.productId,
                    productName = line.productName,
                    unit = line.unit,
                    unitPrice = line.unitPrice,
                    quantity = line.quantity,
                    subtotal = line.subtotal
                )
            },
            isPendingSync = true,
            syncError = entry.lastError
        )
    }

    private fun readAll(context: Context): List<PendingOfflineOrder> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<PendingOfflineOrder>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeAll(context: Context, entries: List<PendingOfflineOrder>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encoded = try {
            json.encodeToString(entries)
        } catch (_: Exception) {
            "[]"
        }
        prefs.edit().putString(KEY_QUEUE, encoded).apply()
    }
}
