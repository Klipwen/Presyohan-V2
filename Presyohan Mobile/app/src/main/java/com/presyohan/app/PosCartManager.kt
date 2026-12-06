package com.presyohan.app

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shared counter basket manager per store.
 * Keeps PosItemsFragment, PosHomeFragment, and Checkout synchronized in memory and across restarts.
 */
object PosCartManager {

    private const val PREFS_NAME = "presyohan_pos_cart_v1"
    private const val KEY_PREFIX = "cart_lines_"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val cacheByStore = mutableMapOf<String, MutableList<PosCartLine>>()
    private val listeners = CopyOnWriteArraySet<(String) -> Unit>()

    fun addListener(listener: (storeId: String) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (storeId: String) -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun getLines(context: Context, storeId: String): List<PosCartLine> {
        if (storeId.isBlank()) return emptyList()
        return getOrLoadStoreList(context, storeId).toList()
    }

    @Synchronized
    fun getItemCount(context: Context, storeId: String): Int {
        if (storeId.isBlank()) return 0
        return getOrLoadStoreList(context, storeId).sumOf { it.quantity }
    }

    @Synchronized
    fun getTotal(context: Context, storeId: String): Double {
        if (storeId.isBlank()) return 0.0
        return getOrLoadStoreList(context, storeId).sumOf { it.subtotal }
    }

    @Synchronized
    fun getQuantityForProduct(context: Context, storeId: String, productId: String): Int {
        if (storeId.isBlank() || productId.isBlank()) return 0
        return getOrLoadStoreList(context, storeId)
            .firstOrNull { it.productId == productId }
            ?.quantity ?: 0
    }

    @Synchronized
    fun addProduct(
        context: Context,
        storeId: String,
        product: PosProductItem,
        delta: Int = 1
    ): List<PosCartLine> {
        if (storeId.isBlank() || delta <= 0) return getLines(context, storeId)
        val list = getOrLoadStoreList(context, storeId)
        val index = list.indexOfFirst { it.productId == product.id }
        if (index >= 0) {
            val current = list[index]
            list[index] = current.copy(
                productName = product.name,
                unit = product.unit,
                unitPrice = product.price,
                quantity = current.quantity + delta,
                availableStock = product.stockCurrent
            )
        } else {
            list.add(
                PosCartLine(
                    productId = product.id,
                    productName = product.name,
                    unit = product.unit,
                    unitPrice = product.price,
                    quantity = delta,
                    availableStock = product.stockCurrent
                )
            )
        }
        persistAndNotify(context, storeId, list)
        return list.toList()
    }

    @Synchronized
    fun setQuantity(
        context: Context,
        storeId: String,
        productId: String?,
        productName: String,
        newQuantity: Int
    ): List<PosCartLine> {
        if (storeId.isBlank()) return emptyList()
        val list = getOrLoadStoreList(context, storeId)
        val index = list.indexOfFirst {
            if (!productId.isNullOrBlank()) it.productId == productId
            else it.productName.equals(productName, ignoreCase = true)
        }
        if (index >= 0) {
            if (newQuantity <= 0) {
                list.removeAt(index)
            } else {
                list[index] = list[index].copy(quantity = newQuantity)
            }
            persistAndNotify(context, storeId, list)
        }
        return list.toList()
    }

    @Synchronized
    fun removeLine(context: Context, storeId: String, productId: String?, productName: String) {
        setQuantity(context, storeId, productId, productName, 0)
    }

    @Synchronized
    fun loadFromOrder(context: Context, storeId: String, order: PosOrderRecord) {
        if (storeId.isBlank()) return
        val list = getOrLoadStoreList(context, storeId)
        list.clear()
        order.items.forEach { item ->
            list.add(
                PosCartLine(
                    productId = item.productId,
                    productName = item.productName,
                    unit = item.unit,
                    unitPrice = item.unitPrice,
                    quantity = item.quantity.coerceAtLeast(1)
                )
            )
        }
        persistAndNotify(context, storeId, list)
    }

    @Synchronized
    fun clear(context: Context, storeId: String) {
        if (storeId.isBlank()) return
        val list = getOrLoadStoreList(context, storeId)
        list.clear()
        persistAndNotify(context, storeId, list)
    }

    private fun getOrLoadStoreList(context: Context, storeId: String): MutableList<PosCartLine> {
        cacheByStore[storeId]?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PREFIX + storeId, null)
        val parsed = if (!raw.isNullOrBlank()) {
            try {
                json.decodeFromString<List<PosCartLine>>(raw).toMutableList()
            } catch (_: Exception) {
                mutableListOf()
            }
        } else {
            mutableListOf()
        }
        cacheByStore[storeId] = parsed
        return parsed
    }

    private fun persistAndNotify(context: Context, storeId: String, list: List<PosCartLine>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encoded = try {
            json.encodeToString(list)
        } catch (_: Exception) {
            "[]"
        }
        prefs.edit().putString(KEY_PREFIX + storeId, encoded).apply()
        listeners.forEach { listener ->
            try {
                listener(storeId)
            } catch (_: Exception) {}
        }
    }
}
