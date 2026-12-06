package com.presyohan.app

import kotlinx.serialization.Serializable

/**
 * Single source of truth for all POS data models (Inventory, Cart, Orders, Utang, Expenses, Dashboard).
 * Shared across PosRepository, PosCartManager, PosOfflineQueue, fragments, and adapters.
 */

enum class PosStockStatus {
    OUT_OF_STOCK,
    LOW_STOCK,
    NEAR_LOW,
    IN_STOCK
}

@Serializable
data class PosProductItem(
    val id: String,
    val name: String,
    val description: String = "",
    val category: String = "Uncategorized",
    val price: Double = 0.0,
    val unit: String = "",
    var stockCurrent: Int = 0,
    val lowStockThreshold: Int = 10,
    val categoryId: String? = null,
    val isPublic: Boolean = false
) {
    val stockStatus: PosStockStatus
        get() {
            if (stockCurrent <= 0) return PosStockStatus.OUT_OF_STOCK
            if (lowStockThreshold <= 0) return PosStockStatus.IN_STOCK
            val criticalCutoff = (lowStockThreshold / 2).coerceAtLeast(1)
            return when {
                stockCurrent <= criticalCutoff -> PosStockStatus.LOW_STOCK
                stockCurrent <= lowStockThreshold -> PosStockStatus.NEAR_LOW
                else -> PosStockStatus.IN_STOCK
            }
        }

    val isLowOrOut: Boolean
        get() = stockStatus != PosStockStatus.IN_STOCK

    /**
     * Visual proximity bar fill (0..100) relative to lowStockThreshold (4x alert = full bar).
     * Requires no max capacity column while clearly showing how close stock is to running low.
     */
    val stockBarPercent: Int
        get() {
            if (stockCurrent <= 0) return 0
            if (lowStockThreshold <= 0) return 100
            val safeFullReference = (lowStockThreshold * 4).coerceAtLeast(20)
            return ((stockCurrent * 100) / safeFullReference).coerceIn(6, 100)
        }
}

@Serializable
data class PosCartLine(
    val productId: String? = null,
    val productName: String,
    val unit: String = "",
    val unitPrice: Double = 0.0,
    val quantity: Int = 1,
    val availableStock: Int = 0
) {
    val subtotal: Double
        get() = unitPrice * quantity
}

@Serializable
data class PosOrderItemRecord(
    val id: String = "",
    val productId: String? = null,
    val productName: String = "",
    val unit: String = "",
    val unitPrice: Double = 0.0,
    val quantity: Int = 1,
    val subtotal: Double = 0.0
)

@Serializable
data class PosOrderRecord(
    val id: String = "",
    val storeId: String = "",
    val orderNumber: String = "",
    val clientOrderUuid: String? = null,
    val cashierName: String = "",
    val customerName: String? = null,
    val customerPhone: String? = null,
    val totalAmount: Double = 0.0,
    val amountTendered: Double = 0.0,
    val changeAmount: Double = 0.0,
    val paymentMethod: String = "cash",
    val paymentReference: String? = null,
    val status: String = "completed",
    val notes: String? = null,
    val createdAt: String? = null,
    val completedAt: String? = null,
    val cancelledAt: String? = null,
    val items: List<PosOrderItemRecord> = emptyList(),
    val isPendingSync: Boolean = false,
    val syncError: String? = null
)

@Serializable
data class PendingOfflineOrder(
    val clientOrderUuid: String,
    val storeId: String,
    val localOrderNumber: String,
    val pendingOrderId: String? = null,
    val paymentMethod: String = "cash",
    val amountTendered: Double = 0.0,
    val changeAmount: Double = 0.0,
    val paymentReference: String? = null,
    val customerName: String? = null,
    val customerPhone: String? = null,
    val customerUserId: String? = null,
    val isSuki: Boolean = false,
    val cashierName: String = "",
    val items: List<PosCartLine> = emptyList(),
    val totalAmount: Double = 0.0,
    val createdAtIso: String,
    val lastError: String? = null
)

data class PosCompletedReceipt(
    val orderId: String,
    val orderNumber: String,
    val clientOrderUuid: String?,
    val totalAmount: Double,
    val amountTendered: Double,
    val changeAmount: Double,
    val paymentMethod: String,
    val paymentReference: String? = null,
    val customerName: String? = null,
    val cashierName: String = "",
    val completedAtIso: String? = null,
    val items: List<PosOrderItemRecord> = emptyList(),
    val isPendingSync: Boolean = false
)

data class PosSyncResult(
    val syncedCount: Int,
    val failedCount: Int,
    val lastError: String? = null
)

@Serializable
data class PosUtangItem(
    val id: String,
    val customerName: String,
    val phone: String = "",
    val isSuki: Boolean = false,
    val balance: Double = 0.0,
    val lastDate: String = "",
    val totalCredit: Double = balance,
    val amountPaid: Double = 0.0,
    val status: String = "unpaid",
    val note: String? = null,
    val orderId: String? = null,
    val customerUserId: String? = null,
    val rawUpdatedAt: String? = null
)

@Serializable
data class PosUtangPaymentRecord(
    val id: String = "",
    val utangId: String = "",
    val amount: Double = 0.0,
    val paymentMethod: String = "cash",
    val note: String? = null,
    val createdAt: String = ""
)

@Serializable
data class PosExpenseItem(
    val id: String,
    val category: String,
    val description: String = "",
    val amount: Double = 0.0,
    val date: String = "",
    val rawExpenseDate: String? = null
)

data class PosTransactionItem(
    val orderId: String,
    val timestamp: String,
    val paymentMethod: String,
    val isPendingSync: Boolean,
    val itemsSummary: String,
    val totalAmount: Double,
    val recordId: String = "",
    val clientOrderUuid: String? = null,
    val status: String = "completed",
    val amountTendered: Double = totalAmount,
    val changeAmount: Double = 0.0,
    val paymentReference: String? = null,
    val customerName: String? = null,
    val cashierName: String = "",
    val items: List<PosOrderItemRecord> = emptyList(),
    val syncError: String? = null
)

@Serializable
data class PosHourlySaleBucket(
    val hour: Int = 0,
    val amount: Double = 0.0,
    val orders: Int = 0
)

@Serializable
data class PosTopProductStat(
    val productName: String = "",
    val unit: String = "",
    val quantitySold: Int = 0,
    val revenue: Double = 0.0
)

data class PosDashboardSummary(
    val userRole: String = "employee",
    val canViewFinancials: Boolean = false,
    val todayGrossSales: Double = 0.0,
    val todayCashSales: Double = 0.0,
    val todayGcashSales: Double = 0.0,
    val todayUtangSales: Double = 0.0,
    val todayOrderCount: Int = 0,
    val pendingOrderCount: Int = 0,
    val todayExpenses: Double? = null,
    val monthExpenses: Double? = null,
    val todayNetProfit: Double? = null,
    val activeUtangTotal: Double = 0.0,
    val activeUtangAccounts: Int = 0,
    val totalProductCount: Int = 0,
    val totalStockUnits: Long = 0L,
    val lowStockCount: Int = 0,
    val hourlySales: List<PosHourlySaleBucket> = emptyList(),
    val topProducts: List<PosTopProductStat> = emptyList()
)

data class PosSukiOption(
    val userId: String,
    val name: String,
    val userCode: String = "",
    val status: String = "active"
)
