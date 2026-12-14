package com.presyohan.app

import android.content.Context
import android.util.Log
import androidx.annotation.DrawableRes
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import android.graphics.Color
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Serializable
data class SubscriptionTierDbRow(
    val tier_id: String = "free",
    val name: String = "",
    val price: Double = 0.0,
    val yearly_price: Double? = null,
    val google_play_product_id: String? = null,
    val play_monthly_plan_id: String? = null,
    val play_yearly_plan_id: String? = null,
    val active_play_offer_id: String? = null,
    val last_play_sync_at: String? = null,
    val discount_percent: Double = 0.0,
    val promo_price: Double? = null,
    val promo_badge: String? = null,
    val promo_start_at: String? = null,
    val promo_end_at: String? = null,
    val promo_expiry_label: String? = null,
    val cta_button_text: String? = null,
    val billing_period: String = "month",
    val trial_days: Int = 0,
    val max_stores: Int = 1,
    val max_pos_stores: Int = 0,
    val max_items_per_store: Int = 100,
    val max_staff_per_store: Int = 3,
    val max_categories_per_store: Int = 10,
    val max_ai_parses_per_day: Int = 3,
    val max_photo_scans_per_day: Int = 3,
    val max_suki_partners: Int = 5,
    val max_presyohan_stores: Int = 5,
    val max_internet_searches_per_day: Int = 3,
    val has_excel_export: Boolean = false,
    val has_pdf_export: Boolean = false,
    val has_notes_export: Boolean = true,
    val has_price_cloning: Boolean = false,
    val has_customer_pairing: Boolean = false,
    val has_priority_support: Boolean = false,
    val merchant_benefits: List<String> = emptyList(),
    val customer_benefits: List<String> = emptyList(),
    val description: String? = null
)

@Serializable
data class PosStoreSlotItem(
    val id: String = "",
    val name: String = "",
    val branch: String? = null,
    val type: String? = null,
    val is_pos_upgraded: Boolean = false,
    val pos_upgraded_at: String? = null
)

@Serializable
data class OwnerPosSlotSummary(
    val tier_id: String = "free",
    val max_pos_stores: Int = 0,
    val upgraded_count: Int = 0,
    val remaining_slots: Int = 0,
    val is_unlimited: Boolean = false,
    val stores: List<PosStoreSlotItem> = emptyList()
)

data class SubscriptionTierInfo(
    val id: String,
    val name: String,
    val priceText: String,
    val periodText: String,
    val storeLimit: Int,
    val maxPosStores: Int = 0,
    val membersPerStoreLimit: Int,
    val categoriesPerStoreLimit: Int,
    val itemsPerStoreLimit: Int,
    val aiQuotaDaily: Int,
    val photoScansQuotaDaily: Int = 3,
    val sukiLimit: Int,
    val presyohanStoresLimit: Int,
    val publicItemsLimit: Int,
    val internetSearchQuota: Int,
    val allowPriceCloning: Boolean,
    val allowCustomerPairing: Boolean,
    val allowExcelExport: Boolean,
    val allowPdfExport: Boolean,
    val allowNotesExport: Boolean = true,
    val hasPrioritySupport: Boolean = false,
    val description: String,
    @param:DrawableRes val iconRes: Int = 0,
    val priceValue: Double = 0.0,
    val trialDays: Int = 0,
    val merchantBenefits: List<String> = emptyList(),
    val customerBenefits: List<String> = emptyList(),
    val discountPercent: Double = 0.0,
    val promoPrice: Double? = null,
    val promoBadge: String? = null,
    val promoStartAt: String? = null,
    val promoEndAt: String? = null,
    val promoExpiryLabel: String? = null,
    val ctaButtonText: String? = null,
    val yearlyPriceValue: Double? = null,
    val googlePlayProductId: String? = null,
    val playMonthlyPlanId: String? = null,
    val playYearlyPlanId: String? = null,
    val activePlayOfferId: String? = null,
    val lastPlaySyncAt: String? = null
) {
    val photoScansPerDay: Int get() = photoScansQuotaDaily
    val isPromoActive: Boolean
        get() {
            val hasPromoConfig = (discountPercent > 0.0) ||
                (promoPrice != null && promoPrice > 0.0) ||
                (trialDays > 0) ||
                !promoBadge.isNullOrBlank() ||
                !promoExpiryLabel.isNullOrBlank()
            if (!hasPromoConfig) return false

            val now = System.currentTimeMillis()
            val startMs = SubscriptionManager.parseIsoToEpochMs(promoStartAt) ?: 0L
            val endMs = SubscriptionManager.parseIsoToEpochMs(promoEndAt) ?: Long.MAX_VALUE

            return now in startMs..endMs
        }

    val finalPriceValue: Double
        get() {
            if (!isPromoActive) return priceValue
            if (promoPrice != null && promoPrice > 0.0) return promoPrice
            if (discountPercent > 0.0) return priceValue * (1.0 - discountPercent / 100.0)
            return priceValue
        }

    val effectivePriceText: String
        get() {
            val fp = finalPriceValue
            return if (fp % 1.0 == 0.0) "₱${fp.toInt()}" else "₱%.2f".format(Locale.US, fp)
        }

    val originalPriceText: String?
        get() {
            return if (isPromoActive && finalPriceValue < priceValue) "₱${priceValue.toInt()}" else null
        }

    val effectiveBadgeText: String?
        get() {
            if (!isPromoActive) return null
            return when {
                !promoBadge.isNullOrBlank() -> promoBadge
                discountPercent > 0.0 -> "${discountPercent.toInt()}% OFF"
                trialDays > 0 -> "${trialDays} DAYS TRIAL"
                else -> null
            }
        }

    val promoExpirationText: String?
        get() {
            if (!isPromoActive) return null
            if (!promoExpiryLabel.isNullOrBlank()) return promoExpiryLabel
            val formattedEnd = SubscriptionManager.formatIsoToShortDate(promoEndAt)
            return if (!formattedEnd.isNullOrBlank()) "Special offer valid until $formattedEnd" else null
        }

    val canExportExcel: Boolean get() = allowExcelExport
    val canExportPdf: Boolean get() = allowPdfExport
    val canExportNotes: Boolean get() = allowNotesExport
    val canClonePrices: Boolean get() = allowPriceCloning
    val hasPosAccess: Boolean get() = maxPosStores > 0
    val isUnlimitedPosStores: Boolean get() = maxPosStores >= 999999

    fun resolvePlayProductId(): String {
        val configured = googlePlayProductId?.trim()
        if (!configured.isNullOrBlank()) return configured
        return when (id.lowercase(Locale.US)) {
            "pro" -> "presyohan_pro"
            "vip" -> "presyohan_vip"
            "vip_multi" -> "presyohan_vip_multi"
            "vip_chain" -> "presyohan_vip_chain"
            else -> ""
        }
    }

    fun resolvePlayBasePlanId(isYearly: Boolean): String {
        val configured = if (isYearly) playYearlyPlanId?.trim() else playMonthlyPlanId?.trim()
        if (!configured.isNullOrBlank()) return configured
        val prefix = when (id.lowercase(Locale.US)) {
            "pro" -> "pro"
            "vip" -> "vip"
            "vip_multi" -> "vip-multi"
            "vip_chain" -> "vip-chain"
            else -> ""
        }
        if (prefix.isBlank()) return ""
        return if (isYearly) "$prefix-yearly" else "$prefix-monthly"
    }

    val effectiveYearlyPriceValue: Double
        get() {
            val configured = yearlyPriceValue
            if (configured != null && configured > 0.0) return configured
            return when (id.lowercase(Locale.US)) {
                "pro" -> 999.0
                "vip" -> 2990.0
                "vip_multi" -> 4990.0
                "vip_chain" -> 8990.0
                else -> 0.0
            }
        }

    val effectiveYearlyPriceText: String
        get() {
            val yp = effectiveYearlyPriceValue
            return if (yp % 1.0 == 0.0) "₱${yp.toInt()}" else "₱%.2f".format(Locale.US, yp)
        }
}

enum class SubscriptionStatusType {
    FREE_TIER,
    TIME_BOUND_TRIAL,
    AUTO_RENEW,
    LIFETIME,
    EXPIRED
}

data class UserSubscriptionDetails(
    val tierId: String,
    val tierInfo: SubscriptionTierInfo,
    val expiresAtIso: String?,
    val isAutoRenew: Boolean,
    val statusText: String,
    val statusType: SubscriptionStatusType,
    val daysRemaining: Long?,
    val isExpiringSoon: Boolean,
    val isExpired: Boolean,
    val formattedExpiryDate: String? = null,
    val expiredTierName: String? = null,
    val subscriptionSource: String = "free",
    val subscriptionStatus: String = "inactive",
    val googlePlayProductId: String? = null
)

object SubscriptionManager {

    var liveTierConfigs: Map<String, SubscriptionTierDbRow> = emptyMap()

    @Volatile
    private var lastSilentPlayRestoreAtMs: Long = 0L

    fun isVipTier(tierId: String?): Boolean {
        val clean = tierId?.lowercase()?.trim() ?: return false
        return clean == "vip" || clean == "vip_multi" || clean == "vip_chain"
    }

    fun isPaidTier(tierId: String?): Boolean {
        val clean = tierId?.lowercase()?.trim() ?: return false
        return clean == "pro" || isVipTier(clean)
    }

    fun formatTierShortBadge(tierId: String?): String {
        return when (tierId?.lowercase()?.trim()) {
            "vip_chain" -> "VIP CHAIN"
            "vip_multi" -> "VIP MULTI"
            "vip" -> "VIP"
            "pro" -> "PRO"
            else -> "FREE"
        }
    }

    fun formatPosSlotsLabel(maxPosStores: Int): String {
        return when {
            maxPosStores >= 999999 -> "Unlimited POS Stores"
            maxPosStores <= 0 -> "Standard Store only"
            maxPosStores == 1 -> "1 Upgraded POS Store"
            else -> "Up to $maxPosStores Upgraded POS Stores"
        }
    }

    fun parseIsoToEpochMs(isoString: String?): Long? {
        if (isoString.isNullOrBlank()) return null
        return try {
            Instant.parse(isoString).toEpochMilli()
        } catch (e: Exception) {
            try {
                val cleanDate = isoString.substringBefore("T").substringBefore(" ")
                val date = LocalDate.parse(cleanDate)
                date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (e2: Exception) {
                null
            }
        }
    }

    fun formatIsoToShortDate(isoString: String?): String? {
        if (isoString.isNullOrBlank()) return null
        return try {
            val instant = Instant.parse(isoString)
            val zdt = instant.atZone(ZoneId.systemDefault())
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).format(zdt)
        } catch (e: Exception) {
            try {
                val cleanDate = isoString.substringBefore("T").substringBefore(" ")
                val date = LocalDate.parse(cleanDate)
                DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).format(date)
            } catch (e2: Exception) {
                null
            }
        }
    }

    private fun saveCachedTierConfigs(context: Context, configs: Map<String, SubscriptionTierDbRow>) {
        try {
            val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
            val jsonStr = kotlinx.serialization.json.Json.encodeToString(configs.values.toList())
            prefs.edit().putString("cached_live_tier_configs", jsonStr).apply()
        } catch (_: Exception) {}
    }

    private fun loadCachedTierConfigs(context: Context): Map<String, SubscriptionTierDbRow> {
        try {
            val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
            val jsonStr = prefs.getString("cached_live_tier_configs", null) ?: return emptyMap()
            val list = kotlinx.serialization.json.Json.decodeFromString<List<SubscriptionTierDbRow>>(jsonStr)
            return list.associateBy { it.tier_id.lowercase() }
        } catch (_: Exception) {
            return emptyMap()
        }
    }

    suspend fun fetchLiveTierConfigs(context: Context? = null): Map<String, SubscriptionTierDbRow> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseProvider.client.postgrest["subscription_tiers"]
                .select()
                .decodeList<JsonObject>()

            Log.d("SubscriptionManager", "Raw JSON fetched from Supabase: ${list.size} rows")

            val resultMap = mutableMapOf<String, SubscriptionTierDbRow>()
            for (json in list) {
                val tid = json["tier_id"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: continue
                val isVipVariant = isVipTier(tid)

                val defStores = when { isVipVariant -> 999999; tid == "pro" -> 10; else -> 1 }
                val defPosStores = when (tid) {
                    "vip_chain" -> 999999
                    "vip_multi" -> 3
                    "vip" -> 1
                    else -> 0
                }
                val defItems = when { isVipVariant -> 999999; tid == "pro" -> 500; else -> 100 }
                val defStaff = when { isVipVariant -> 999999; tid == "pro" -> 10; else -> 3 }
                val defCats = when { isVipVariant -> 999999; tid == "pro" -> 25; else -> 10 }
                val defAi = when (tid) {
                    "vip_chain" -> 100
                    "vip_multi", "vip" -> 50
                    "pro" -> 10
                    else -> 3
                }
                val defSuki = when { isVipVariant -> 999999; tid == "pro" -> 15; else -> 5 }
                val defPresyohan = when { isVipVariant -> 999999; tid == "pro" -> 15; else -> 5 }
                val defSearches = when { isVipVariant -> 999999; tid == "pro" -> 15; else -> 3 }

                val priceVal = json["price"]?.jsonPrimitive?.doubleOrNull
                    ?: json["price"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: when (tid) {
                        "vip_chain" -> 899.0
                        "vip_multi" -> 499.0
                        "vip" -> 299.0
                        "pro" -> 99.0
                        else -> 0.0
                    }
                val yearlyPriceVal = json["yearly_price"]?.jsonPrimitive?.doubleOrNull
                    ?: json["yearly_price"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: when (tid) {
                        "vip_chain" -> 8990.0
                        "vip_multi" -> 4990.0
                        "vip" -> 2990.0
                        "pro" -> 999.0
                        else -> null
                    }
                val playProductIdVal = json["google_play_product_id"]?.jsonPrimitive?.contentOrNull
                val playMonthlyPlanVal = json["play_monthly_plan_id"]?.jsonPrimitive?.contentOrNull
                val playYearlyPlanVal = json["play_yearly_plan_id"]?.jsonPrimitive?.contentOrNull
                val activePlayOfferVal = json["active_play_offer_id"]?.jsonPrimitive?.contentOrNull
                val discVal = json["discount_percent"]?.jsonPrimitive?.doubleOrNull
                    ?: json["discount_percent"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: 0.0
                val promoPriceVal = json["promo_price"]?.jsonPrimitive?.doubleOrNull
                    ?: json["promo_price"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                val promoBadgeVal = json["promo_badge"]?.jsonPrimitive?.contentOrNull
                val promoStartAtVal = json["promo_start_at"]?.jsonPrimitive?.contentOrNull
                val promoEndAtVal = json["promo_end_at"]?.jsonPrimitive?.contentOrNull
                val promoExpiryLabelVal = json["promo_expiry_label"]?.jsonPrimitive?.contentOrNull
                val ctaTextVal = json["cta_button_text"]?.jsonPrimitive?.contentOrNull
                val nameVal = json["name"]?.jsonPrimitive?.contentOrNull ?: when (tid) {
                    "vip_chain" -> "VIP Chain"
                    "vip_multi" -> "VIP Multi"
                    "vip" -> "VIP Single"
                    "pro" -> "PRO Tier"
                    else -> "Free Tier"
                }
                val descriptionVal = json["description"]?.jsonPrimitive?.contentOrNull
                val trialDaysVal = json["trial_days"]?.jsonPrimitive?.intOrNull
                    ?: json["trial_days"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: if (tid == "pro") 7 else 0

                val maxStoresVal = json["max_stores"]?.jsonPrimitive?.intOrNull
                    ?: json["max_stores"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defStores
                val maxPosStoresVal = json["max_pos_stores"]?.jsonPrimitive?.intOrNull
                    ?: json["max_pos_stores"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defPosStores
                val maxItemsVal = json["max_items_per_store"]?.jsonPrimitive?.intOrNull
                    ?: json["max_items_per_store"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defItems
                val maxStaffVal = json["max_staff_per_store"]?.jsonPrimitive?.intOrNull
                    ?: json["max_staff_per_store"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defStaff
                val maxCatVal = json["max_categories_per_store"]?.jsonPrimitive?.intOrNull
                    ?: json["max_categories_per_store"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defCats
                val maxAiVal = json["max_ai_parses_per_day"]?.jsonPrimitive?.intOrNull
                    ?: json["max_ai_parses_per_day"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defAi
                val maxPhotoVal = json["max_photo_scans_per_day"]?.jsonPrimitive?.intOrNull
                    ?: json["max_photo_scans_per_day"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defAi
                val maxSukiVal = json["max_suki_partners"]?.jsonPrimitive?.intOrNull
                    ?: json["max_suki_partners"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defSuki
                val maxPresyohanVal = json["max_presyohan_stores"]?.jsonPrimitive?.intOrNull
                    ?: json["max_presyohan_stores"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defPresyohan
                val maxSearchVal = json["max_internet_searches_per_day"]?.jsonPrimitive?.intOrNull
                    ?: json["max_internet_searches_per_day"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: defSearches

                val hasExcelVal = json["has_excel_export"]?.jsonPrimitive?.booleanOrNull ?: (tid != "free")
                val hasPdfVal = json["has_pdf_export"]?.jsonPrimitive?.booleanOrNull ?: (tid != "free")
                val hasNotesVal = json["has_notes_export"]?.jsonPrimitive?.booleanOrNull ?: true
                val hasPriceCloneVal = json["has_price_cloning"]?.jsonPrimitive?.booleanOrNull ?: (tid != "free")
                val hasPairingVal = json["has_customer_pairing"]?.jsonPrimitive?.booleanOrNull ?: (tid != "free")
                val hasPriorityVal = json["has_priority_support"]?.jsonPrimitive?.booleanOrNull ?: isVipVariant

                val merchantBen = json["merchant_benefits"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                val customerBen = json["customer_benefits"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()

                resultMap[tid] = SubscriptionTierDbRow(
                    tier_id = tid,
                    name = nameVal,
                    price = priceVal,
                    yearly_price = yearlyPriceVal,
                    google_play_product_id = playProductIdVal,
                    play_monthly_plan_id = playMonthlyPlanVal,
                    play_yearly_plan_id = playYearlyPlanVal,
                    active_play_offer_id = activePlayOfferVal,
                    discount_percent = discVal,
                    promo_price = promoPriceVal,
                    promo_badge = promoBadgeVal,
                    promo_start_at = promoStartAtVal,
                    promo_end_at = promoEndAtVal,
                    promo_expiry_label = promoExpiryLabelVal,
                    cta_button_text = ctaTextVal,
                    trial_days = trialDaysVal,
                    max_stores = maxStoresVal,
                    max_pos_stores = maxPosStoresVal,
                    max_items_per_store = maxItemsVal,
                    max_staff_per_store = maxStaffVal,
                    max_categories_per_store = maxCatVal,
                    max_ai_parses_per_day = maxAiVal,
                    max_photo_scans_per_day = maxPhotoVal,
                    max_suki_partners = maxSukiVal,
                    max_presyohan_stores = maxPresyohanVal,
                    max_internet_searches_per_day = maxSearchVal,
                    has_excel_export = hasExcelVal,
                    has_pdf_export = hasPdfVal,
                    has_notes_export = hasNotesVal,
                    has_price_cloning = hasPriceCloneVal,
                    has_customer_pairing = hasPairingVal,
                    has_priority_support = hasPriorityVal,
                    merchant_benefits = merchantBen,
                    customer_benefits = customerBen,
                    description = descriptionVal
                )
            }
            Log.d("SubscriptionManager", "Successfully loaded ${resultMap.size} subscription_tiers from Supabase live")
            liveTierConfigs = resultMap
            if (context != null && resultMap.isNotEmpty()) {
                saveCachedTierConfigs(context, resultMap)
            }
            resultMap
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Error fetching subscription_tiers from Supabase: ${e.message}", e)
            if (context != null && liveTierConfigs.isEmpty()) {
                liveTierConfigs = loadCachedTierConfigs(context)
            }
            liveTierConfigs
        }
    }

    fun sanitizeLimit(value: Int?, defaultVal: Int = 1): Int {
        val v = value ?: defaultVal
        return if (v >= 90000) 999999 else v
    }

    fun sanitizePosLimit(value: Int?, defaultVal: Int = 0): Int {
        val v = value ?: defaultVal
        return when {
            v >= 90000 -> 999999
            v < 0 -> 0
            else -> v
        }
    }

    val TIER_FREE: SubscriptionTierInfo
        get() {
            val db = liveTierConfigs["free"]
            return SubscriptionTierInfo(
                id = "free",
                name = db?.name ?: "Free Tier",
                priceText = "₱${db?.price?.toInt() ?: 0}",
                periodText = "forever",
                storeLimit = sanitizeLimit(db?.max_stores, 1),
                maxPosStores = sanitizePosLimit(db?.max_pos_stores, 0),
                membersPerStoreLimit = sanitizeLimit(db?.max_staff_per_store, 3),
                categoriesPerStoreLimit = sanitizeLimit(db?.max_categories_per_store, 10),
                itemsPerStoreLimit = sanitizeLimit(db?.max_items_per_store, 100),
                aiQuotaDaily = sanitizeLimit(db?.max_ai_parses_per_day, 3),
                photoScansQuotaDaily = sanitizeLimit(db?.max_photo_scans_per_day, 3),
                sukiLimit = sanitizeLimit(db?.max_suki_partners, 5),
                presyohanStoresLimit = sanitizeLimit(db?.max_presyohan_stores, 5),
                publicItemsLimit = 5,
                internetSearchQuota = sanitizeLimit(db?.max_internet_searches_per_day, 3),
                allowPriceCloning = db?.has_price_cloning ?: false,
                allowCustomerPairing = db?.has_customer_pairing ?: false,
                allowExcelExport = db?.has_excel_export ?: false,
                allowPdfExport = db?.has_pdf_export ?: false,
                allowNotesExport = db?.has_notes_export ?: true,
                hasPrioritySupport = db?.has_priority_support ?: false,
                description = db?.description?.takeIf { it.isNotBlank() } ?: "Ideal for micro sari-sari stores & single vendors.",
                iconRes = 0,
                priceValue = db?.price ?: 0.0,
                trialDays = db?.trial_days ?: 0,
                merchantBenefits = db?.merchant_benefits?.takeIf { it.isNotEmpty() } ?: listOf("1 Store Branch", "3 Staffs / Store", "10 Categories / Store", "100 Items / Store", "3 AI Parses / day", "Convert as Notes"),
                customerBenefits = db?.customer_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Suking Tindahan Partners: 5 Partners", "Presyohan Store Limit: 5 Stores", "Internet Search Quota: 3 Searches / day"),
                discountPercent = db?.discount_percent ?: 0.0,
                promoPrice = db?.promo_price,
                promoBadge = if (db != null) db.promo_badge?.takeIf { it.isNotBlank() } else "BASIC PLAN",
                promoStartAt = db?.promo_start_at,
                promoEndAt = db?.promo_end_at,
                promoExpiryLabel = db?.promo_expiry_label,
                ctaButtonText = db?.cta_button_text
            )
        }

    val TIER_PRO: SubscriptionTierInfo
        get() {
            val db = liveTierConfigs["pro"]
            return SubscriptionTierInfo(
                id = "pro",
                name = db?.name ?: "PRO Tier",
                priceText = "₱${db?.price?.toInt() ?: 99}",
                periodText = "/ month",
                storeLimit = sanitizeLimit(db?.max_stores, 10),
                maxPosStores = sanitizePosLimit(db?.max_pos_stores, 0),
                membersPerStoreLimit = sanitizeLimit(db?.max_staff_per_store, 10),
                categoriesPerStoreLimit = sanitizeLimit(db?.max_categories_per_store, 25),
                itemsPerStoreLimit = sanitizeLimit(db?.max_items_per_store, 500),
                aiQuotaDaily = sanitizeLimit(db?.max_ai_parses_per_day, 10),
                photoScansQuotaDaily = sanitizeLimit(db?.max_photo_scans_per_day, 10),
                sukiLimit = sanitizeLimit(db?.max_suki_partners, 15),
                presyohanStoresLimit = sanitizeLimit(db?.max_presyohan_stores, 15),
                publicItemsLimit = 15,
                internetSearchQuota = sanitizeLimit(db?.max_internet_searches_per_day, 15),
                allowPriceCloning = db?.has_price_cloning ?: true,
                allowCustomerPairing = db?.has_customer_pairing ?: true,
                allowExcelExport = db?.has_excel_export ?: true,
                allowPdfExport = db?.has_pdf_export ?: true,
                allowNotesExport = db?.has_notes_export ?: true,
                hasPrioritySupport = db?.has_priority_support ?: false,
                description = db?.description?.takeIf { it.isNotBlank() } ?: "Ideal for growing single & multi-branch retail stores.",
                iconRes = R.drawable.icon_pro,
                priceValue = db?.price ?: 99.0,
                trialDays = db?.trial_days ?: 7,
                merchantBenefits = db?.merchant_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Up to 10 Stores", "10 Staffs / Store", "25 Categories / Store", "500 Items / Store", "10 AI Parses / day", "Unlocked Customer Pairing (suki)", "Convert to PDF", "Convert to Excel", "Price Cloning & Export"),
                customerBenefits = db?.customer_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Suking Tindahan Partners: 15 Partners", "Presyohan Store Limit: 15 Stores", "Internet Search Quota: 15 Searches / day"),
                discountPercent = db?.discount_percent ?: 0.0,
                promoPrice = db?.promo_price,
                promoBadge = if (db != null) db.promo_badge?.takeIf { it.isNotBlank() } else "7 DAYS TRIAL",
                promoStartAt = db?.promo_start_at,
                promoEndAt = db?.promo_end_at,
                promoExpiryLabel = db?.promo_expiry_label,
                ctaButtonText = db?.cta_button_text,
                yearlyPriceValue = db?.yearly_price ?: 999.0,
                googlePlayProductId = db?.google_play_product_id ?: "presyohan_pro",
                playMonthlyPlanId = db?.play_monthly_plan_id ?: "pro-monthly",
                playYearlyPlanId = db?.play_yearly_plan_id ?: "pro-yearly",
                activePlayOfferId = db?.active_play_offer_id,
                lastPlaySyncAt = db?.last_play_sync_at
            )
        }

    val TIER_VIP: SubscriptionTierInfo
        get() {
            val db = liveTierConfigs["vip"]
            val posCap = sanitizePosLimit(db?.max_pos_stores, 1)
            return SubscriptionTierInfo(
                id = "vip",
                name = db?.name ?: "VIP Single",
                priceText = "₱${db?.price?.toInt() ?: 299}",
                periodText = "/ month",
                storeLimit = sanitizeLimit(db?.max_stores, 999999),
                maxPosStores = posCap,
                membersPerStoreLimit = sanitizeLimit(db?.max_staff_per_store, 999999),
                categoriesPerStoreLimit = sanitizeLimit(db?.max_categories_per_store, 999999),
                itemsPerStoreLimit = sanitizeLimit(db?.max_items_per_store, 999999),
                aiQuotaDaily = sanitizeLimit(db?.max_ai_parses_per_day, 50),
                photoScansQuotaDaily = sanitizeLimit(db?.max_photo_scans_per_day, 50),
                sukiLimit = sanitizeLimit(db?.max_suki_partners, 999999),
                presyohanStoresLimit = sanitizeLimit(db?.max_presyohan_stores, 999999),
                publicItemsLimit = Int.MAX_VALUE,
                internetSearchQuota = sanitizeLimit(db?.max_internet_searches_per_day, 999999),
                allowPriceCloning = db?.has_price_cloning ?: true,
                allowCustomerPairing = db?.has_customer_pairing ?: true,
                allowExcelExport = db?.has_excel_export ?: true,
                allowPdfExport = db?.has_pdf_export ?: true,
                allowNotesExport = db?.has_notes_export ?: true,
                hasPrioritySupport = db?.has_priority_support ?: true,
                description = db?.description?.takeIf { it.isNotBlank() } ?: "Unlocks the full POS System for ${formatPosSlotsLabel(posCap)}.",
                iconRes = R.drawable.icon_vip,
                priceValue = db?.price ?: 299.0,
                trialDays = db?.trial_days ?: 0,
                merchantBenefits = db?.merchant_benefits?.takeIf { it.isNotEmpty() } ?: listOf(formatPosSlotsLabel(posCap), "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Expenses", "Unlimited Stores, Items & Staff", "50 AI Parses / day", "24/7 VIP Priority Support"),
                customerBenefits = db?.customer_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"),
                discountPercent = db?.discount_percent ?: 0.0,
                promoPrice = db?.promo_price,
                promoBadge = if (db != null) db.promo_badge?.takeIf { it.isNotBlank() } else "1 POS STORE",
                promoStartAt = db?.promo_start_at,
                promoEndAt = db?.promo_end_at,
                promoExpiryLabel = db?.promo_expiry_label,
                ctaButtonText = db?.cta_button_text,
                yearlyPriceValue = db?.yearly_price ?: 2990.0,
                googlePlayProductId = db?.google_play_product_id ?: "presyohan_vip",
                playMonthlyPlanId = db?.play_monthly_plan_id ?: "vip-monthly",
                playYearlyPlanId = db?.play_yearly_plan_id ?: "vip-yearly",
                activePlayOfferId = db?.active_play_offer_id,
                lastPlaySyncAt = db?.last_play_sync_at
            )
        }

    val TIER_VIP_MULTI: SubscriptionTierInfo
        get() {
            val db = liveTierConfigs["vip_multi"]
            val posCap = sanitizePosLimit(db?.max_pos_stores, 3)
            return SubscriptionTierInfo(
                id = "vip_multi",
                name = db?.name ?: "VIP Multi",
                priceText = "₱${db?.price?.toInt() ?: 499}",
                periodText = "/ month",
                storeLimit = sanitizeLimit(db?.max_stores, 999999),
                maxPosStores = posCap,
                membersPerStoreLimit = sanitizeLimit(db?.max_staff_per_store, 999999),
                categoriesPerStoreLimit = sanitizeLimit(db?.max_categories_per_store, 999999),
                itemsPerStoreLimit = sanitizeLimit(db?.max_items_per_store, 999999),
                aiQuotaDaily = sanitizeLimit(db?.max_ai_parses_per_day, 50),
                photoScansQuotaDaily = sanitizeLimit(db?.max_photo_scans_per_day, 50),
                sukiLimit = sanitizeLimit(db?.max_suki_partners, 999999),
                presyohanStoresLimit = sanitizeLimit(db?.max_presyohan_stores, 999999),
                publicItemsLimit = Int.MAX_VALUE,
                internetSearchQuota = sanitizeLimit(db?.max_internet_searches_per_day, 999999),
                allowPriceCloning = db?.has_price_cloning ?: true,
                allowCustomerPairing = db?.has_customer_pairing ?: true,
                allowExcelExport = db?.has_excel_export ?: true,
                allowPdfExport = db?.has_pdf_export ?: true,
                allowNotesExport = db?.has_notes_export ?: true,
                hasPrioritySupport = db?.has_priority_support ?: true,
                description = db?.description?.takeIf { it.isNotBlank() } ?: "Full POS System for multi-branch owners (${formatPosSlotsLabel(posCap)}).",
                iconRes = R.drawable.icon_vip,
                priceValue = db?.price ?: 499.0,
                trialDays = db?.trial_days ?: 0,
                merchantBenefits = db?.merchant_benefits?.takeIf { it.isNotEmpty() } ?: listOf(formatPosSlotsLabel(posCap), "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Expenses", "Unlimited Stores, Items & Staff", "50 AI Parses / day", "24/7 VIP Priority Support"),
                customerBenefits = db?.customer_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"),
                discountPercent = db?.discount_percent ?: 0.0,
                promoPrice = db?.promo_price,
                promoBadge = if (db != null) db.promo_badge?.takeIf { it.isNotBlank() } else "MULTI-BRANCH POS",
                promoStartAt = db?.promo_start_at,
                promoEndAt = db?.promo_end_at,
                promoExpiryLabel = db?.promo_expiry_label,
                ctaButtonText = db?.cta_button_text,
                yearlyPriceValue = db?.yearly_price ?: 4990.0,
                googlePlayProductId = db?.google_play_product_id ?: "presyohan_vip_multi",
                playMonthlyPlanId = db?.play_monthly_plan_id ?: "vip-multi-monthly",
                playYearlyPlanId = db?.play_yearly_plan_id ?: "vip-multi-yearly",
                activePlayOfferId = db?.active_play_offer_id,
                lastPlaySyncAt = db?.last_play_sync_at
            )
        }

    val TIER_VIP_CHAIN: SubscriptionTierInfo
        get() {
            val db = liveTierConfigs["vip_chain"]
            val posCap = sanitizePosLimit(db?.max_pos_stores, 999999)
            return SubscriptionTierInfo(
                id = "vip_chain",
                name = db?.name ?: "VIP Chain",
                priceText = "₱${db?.price?.toInt() ?: 899}",
                periodText = "/ month",
                storeLimit = sanitizeLimit(db?.max_stores, 999999),
                maxPosStores = posCap,
                membersPerStoreLimit = sanitizeLimit(db?.max_staff_per_store, 999999),
                categoriesPerStoreLimit = sanitizeLimit(db?.max_categories_per_store, 999999),
                itemsPerStoreLimit = sanitizeLimit(db?.max_items_per_store, 999999),
                aiQuotaDaily = sanitizeLimit(db?.max_ai_parses_per_day, 100),
                photoScansQuotaDaily = sanitizeLimit(db?.max_photo_scans_per_day, 100),
                sukiLimit = sanitizeLimit(db?.max_suki_partners, 999999),
                presyohanStoresLimit = sanitizeLimit(db?.max_presyohan_stores, 999999),
                publicItemsLimit = Int.MAX_VALUE,
                internetSearchQuota = sanitizeLimit(db?.max_internet_searches_per_day, 999999),
                allowPriceCloning = db?.has_price_cloning ?: true,
                allowCustomerPairing = db?.has_customer_pairing ?: true,
                allowExcelExport = db?.has_excel_export ?: true,
                allowPdfExport = db?.has_pdf_export ?: true,
                allowNotesExport = db?.has_notes_export ?: true,
                hasPrioritySupport = db?.has_priority_support ?: true,
                description = db?.description?.takeIf { it.isNotBlank() } ?: "Unlimited Upgraded POS Stores for high-volume chains & enterprise managers.",
                iconRes = R.drawable.icon_vip,
                priceValue = db?.price ?: 899.0,
                trialDays = db?.trial_days ?: 0,
                merchantBenefits = db?.merchant_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Unlimited Upgraded POS Stores", "Auto-Unlock POS on Every New Branch", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Net Profit Reports", "100 AI Parses / day", "24/7 VIP Priority Support"),
                customerBenefits = db?.customer_benefits?.takeIf { it.isNotEmpty() } ?: listOf("Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"),
                discountPercent = db?.discount_percent ?: 0.0,
                promoPrice = db?.promo_price,
                promoBadge = if (db != null) db.promo_badge?.takeIf { it.isNotBlank() } else "UNLIMITED POS",
                promoStartAt = db?.promo_start_at,
                promoEndAt = db?.promo_end_at,
                promoExpiryLabel = db?.promo_expiry_label,
                ctaButtonText = db?.cta_button_text,
                yearlyPriceValue = db?.yearly_price ?: 8990.0,
                googlePlayProductId = db?.google_play_product_id ?: "presyohan_vip_chain",
                playMonthlyPlanId = db?.play_monthly_plan_id ?: "vip-chain-monthly",
                playYearlyPlanId = db?.play_yearly_plan_id ?: "vip-chain-yearly",
                activePlayOfferId = db?.active_play_offer_id,
                lastPlaySyncAt = db?.last_play_sync_at
            )
        }

    data class PlanDisplayModel(
        val priceText: String,
        val periodText: String,
        val strikethroughPriceText: String?,
        val badgeText: String?,
        val promoSubtitle: String?
    )

    fun formatPhpPrice(value: Double): String {
        val safeVal = value.coerceAtLeast(0.0)
        return if (safeVal % 1.0 == 0.0) {
            "₱${java.text.NumberFormat.getIntegerInstance(Locale.US).format(safeVal.toLong())}"
        } else {
            val nf = java.text.NumberFormat.getNumberInstance(Locale.US).apply {
                minimumFractionDigits = 2
                maximumFractionDigits = 2
            }
            "₱${nf.format(safeVal)}"
        }
    }

    /**
     * Single source of truth for subscription card prices, strikethroughs, badges,
     * and promo subtitles across Paywall, Subscriptions & Plans, Full Benefits, and
     * the POS Upgrade Store dialog.
     */
    fun resolvePlanDisplay(
        tier: SubscriptionTierInfo,
        liveOffer: GooglePlayBillingManager.LivePlayOffer? = null,
        isYearly: Boolean = false
    ): PlanDisplayModel {
        val isFree = tier.id.equals("free", ignoreCase = true)
        val isVip = isVipTier(tier.id)
        val isGooglePlayMode = SubscriptionConfig.BILLING_MODE == BillingMode.GOOGLE_PLAY_BILLING

        val priceText: String
        val periodText: String
        val strikethroughPriceText: String?

        if (isFree) {
            priceText = formatPhpPrice(tier.priceValue)
            periodText = "/ forever"
            strikethroughPriceText = null
        } else if (isGooglePlayMode) {
            periodText = if (isYearly) "/ year" else "/ month"
            val syncedBasePhp = if (isYearly) tier.effectiveYearlyPriceValue else tier.priceValue
            val hasSyncedPlayPrice = !tier.lastPlaySyncAt.isNullOrBlank() && syncedBasePhp > 0.0

            when {
                liveOffer != null && liveOffer.hasIntroDiscount -> {
                    priceText = liveOffer.formattedPrice
                    strikethroughPriceText = liveOffer.recurringFormattedPrice
                }
                liveOffer != null && !liveOffer.currencyCode.equals("PHP", ignoreCase = true) -> {
                    priceText = liveOffer.formattedPrice
                    strikethroughPriceText = null
                }
                hasSyncedPlayPrice -> {
                    // Use exact Admin-synced PHP price so stale on-device Play Store cache
                    // never masks a freshly synced price that live Play checkout already charges.
                    priceText = formatPhpPrice(syncedBasePhp)
                    strikethroughPriceText = null
                }
                liveOffer != null -> {
                    priceText = liveOffer.formattedPrice
                    strikethroughPriceText = null
                }
                else -> {
                    priceText = formatPhpPrice(syncedBasePhp)
                    strikethroughPriceText = null
                }
            }
        } else {
            priceText = if (isYearly) formatPhpPrice(tier.effectiveYearlyPriceValue) else tier.effectivePriceText
            periodText = if (isYearly) "/ year" else tier.periodText
            strikethroughPriceText = if (!isYearly) tier.originalPriceText else null
        }

        val promoSubtitle = if (!isFree && !isYearly && !tier.promoExpirationText.isNullOrBlank()) {
            tier.promoExpirationText
        } else {
            null
        }

        val adminBadge = tier.effectiveBadgeText?.takeIf { it.isNotBlank() }
        val badgeText = when {
            isFree -> adminBadge ?: "BASIC PLAN"
            isGooglePlayMode && isYearly ->
                liveOffer?.freeTrialLabel?.uppercase(Locale.US) ?: "YEARLY SAVE"
            adminBadge != null -> adminBadge
            isGooglePlayMode && !liveOffer?.freeTrialLabel.isNullOrBlank() ->
                liveOffer?.freeTrialLabel?.uppercase(Locale.US)
            isVip && tier.maxPosStores >= 999999 -> "UNLIMITED POS"
            isVip && tier.maxPosStores == 1 -> "1 POS STORE"
            isVip && tier.maxPosStores > 1 -> "${tier.maxPosStores} POS STORES"
            else -> null
        }

        return PlanDisplayModel(
            priceText = priceText,
            periodText = periodText,
            strikethroughPriceText = strikethroughPriceText,
            badgeText = badgeText,
            promoSubtitle = promoSubtitle
        )
    }

    /**
     * Resolves the subscription CTA button label across Paywall and Subscriptions & Plans.
     * Always obeys Web Admin's Custom CTA Button Label for upgrades & Paywall purchases,
     * and uses clean "SWITCH TO <PLAN>" only for lower-tier switches on Subscriptions & Plans.
     */
    fun resolveCtaLabel(
        tier: SubscriptionTierInfo,
        isDowngrade: Boolean = false
    ): String {
        val upperName = tier.name.uppercase(Locale.US)
        if (isDowngrade) {
            return "SWITCH TO $upperName"
        }
        val adminCta = tier.ctaButtonText?.trim()?.takeIf { it.isNotBlank() }
        if (adminCta != null) {
            return adminCta
        }
        return "UPGRADE TO $upperName"
    }

    fun getTierInfo(tierId: String?): SubscriptionTierInfo {
        return when (tierId?.lowercase()?.trim()) {
            "pro" -> TIER_PRO
            "vip" -> TIER_VIP
            "vip_multi" -> TIER_VIP_MULTI
            "vip_chain" -> TIER_VIP_CHAIN
            else -> TIER_FREE
        }
    }

    fun getAllVipTiers(): List<SubscriptionTierInfo> = listOf(TIER_VIP, TIER_VIP_MULTI, TIER_VIP_CHAIN)

    suspend fun fetchOwnerPosSlotSummary(): OwnerPosSlotSummary? = withContext(Dispatchers.IO) {
        try {
            val raw = SupabaseProvider.client.postgrest.rpc("get_owner_pos_slot_summary").decodeAs<JsonObject>()
            val storesArr = raw["stores"]?.jsonArray?.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                PosStoreSlotItem(
                    id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "",
                    name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "",
                    branch = obj["branch"]?.jsonPrimitive?.contentOrNull,
                    type = obj["type"]?.jsonPrimitive?.contentOrNull,
                    is_pos_upgraded = obj["is_pos_upgraded"]?.jsonPrimitive?.booleanOrNull ?: false,
                    pos_upgraded_at = obj["pos_upgraded_at"]?.jsonPrimitive?.contentOrNull
                )
            } ?: emptyList()

            OwnerPosSlotSummary(
                tier_id = raw["tier_id"]?.jsonPrimitive?.contentOrNull ?: "free",
                max_pos_stores = raw["max_pos_stores"]?.jsonPrimitive?.intOrNull ?: 0,
                upgraded_count = raw["upgraded_count"]?.jsonPrimitive?.intOrNull ?: 0,
                remaining_slots = raw["remaining_slots"]?.jsonPrimitive?.intOrNull ?: 0,
                is_unlimited = raw["is_unlimited"]?.jsonPrimitive?.booleanOrNull ?: false,
                stores = storesArr
            )
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Failed to fetch owner POS slot summary: ${e.message}", e)
            null
        }
    }

    suspend fun toggleStorePosUpgrade(storeId: String, enable: Boolean): Result<OwnerPosSlotSummary> = withContext(Dispatchers.IO) {
        try {
            val raw = SupabaseProvider.client.postgrest.rpc(
                "toggle_store_pos_upgrade",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_enable", enable)
                }
            ).decodeAs<JsonObject>()

            val updatedSummary = fetchOwnerPosSlotSummary() ?: OwnerPosSlotSummary(
                tier_id = raw["tier_id"]?.jsonPrimitive?.contentOrNull ?: "free",
                max_pos_stores = raw["max_pos_stores"]?.jsonPrimitive?.intOrNull ?: 0,
                upgraded_count = raw["upgraded_count"]?.jsonPrimitive?.intOrNull ?: 0,
                remaining_slots = raw["remaining_slots"]?.jsonPrimitive?.intOrNull ?: 0,
                is_unlimited = raw["is_unlimited"]?.jsonPrimitive?.booleanOrNull ?: false
            )
            Result.success(updatedSummary)
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Failed to toggle POS upgrade for $storeId: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Compute full status text, remaining days, and status type based on tier and expiration metadata.
     */
    fun calculateSubscriptionDetails(
        tierId: String,
        expiresAtIso: String?,
        isAutoRenew: Boolean = false,
        wasRecentlyExpired: Boolean = false,
        expiredTierName: String? = null,
        subscriptionSource: String = "free",
        subscriptionStatus: String = "inactive",
        googlePlayProductId: String? = null
    ): UserSubscriptionDetails {
        val sanitizedTier = tierId.lowercase()
        val tierInfo = getTierInfo(sanitizedTier)
        val now = System.currentTimeMillis()
        val expMs = parseIsoToEpochMs(expiresAtIso)
        val formattedDate = formatIsoToShortDate(expiresAtIso)

        // Case 1: Free Tier
        if (sanitizedTier == "free") {
            if (wasRecentlyExpired && !expiredTierName.isNullOrBlank()) {
                return UserSubscriptionDetails(
                    tierId = "free",
                    tierInfo = TIER_FREE,
                    expiresAtIso = null,
                    isAutoRenew = false,
                    statusText = "Standard quota limits (No expiration)",
                    statusType = SubscriptionStatusType.EXPIRED,
                    daysRemaining = null,
                    isExpiringSoon = false,
                    isExpired = true,
                    formattedExpiryDate = null,
                    expiredTierName = expiredTierName,
                    subscriptionSource = "free",
                    subscriptionStatus = "expired",
                    googlePlayProductId = googlePlayProductId
                )
            }
            return UserSubscriptionDetails(
                tierId = "free",
                tierInfo = TIER_FREE,
                expiresAtIso = null,
                isAutoRenew = false,
                statusText = "Standard quota limits (No expiration)",
                statusType = SubscriptionStatusType.FREE_TIER,
                daysRemaining = null,
                isExpiringSoon = false,
                isExpired = false,
                formattedExpiryDate = null,
                subscriptionSource = "free",
                subscriptionStatus = "inactive",
                googlePlayProductId = googlePlayProductId
            )
        }

        // Case 2: Permanent / Lifetime Access (PRO or VIP without expiration)
        if (expMs == null || expMs <= 0L) {
            return UserSubscriptionDetails(
                tierId = sanitizedTier,
                tierInfo = tierInfo,
                expiresAtIso = null,
                isAutoRenew = false,
                statusText = "Permanent Access (Never Expires)",
                statusType = SubscriptionStatusType.LIFETIME,
                daysRemaining = null,
                isExpiringSoon = false,
                isExpired = false,
                formattedExpiryDate = null,
                subscriptionSource = subscriptionSource,
                subscriptionStatus = subscriptionStatus.ifBlank { "active" },
                googlePlayProductId = googlePlayProductId
            )
        }

        // Check if expiration timestamp has passed
        if (now >= expMs) {
            return UserSubscriptionDetails(
                tierId = "free",
                tierInfo = TIER_FREE,
                expiresAtIso = expiresAtIso,
                isAutoRenew = false,
                statusText = "Standard quota limits (No expiration)",
                statusType = SubscriptionStatusType.EXPIRED,
                daysRemaining = 0L,
                isExpiringSoon = false,
                isExpired = true,
                formattedExpiryDate = formattedDate,
                expiredTierName = tierInfo.name,
                subscriptionSource = subscriptionSource,
                subscriptionStatus = "expired",
                googlePlayProductId = googlePlayProductId
            )
        }

        // Active with expiration
        val diffMs = expMs - now
        val days = Math.ceil(diffMs.toDouble() / (1000.0 * 60 * 60 * 24)).toLong().coerceAtLeast(0)
        val isExpiringSoon = days in 0..3

        // Case 3: Auto-Renewing Subscriptions (e.g. Monthly Google Play / Store Billing)
        if (isAutoRenew) {
            val monthlyPriceFormatted = "₱%.2f/mo".format(Locale.US, tierInfo.finalPriceValue)
            val statusText = if (subscriptionSource.equals("google_play", ignoreCase = true)) {
                "Renews via Google Play on $formattedDate"
            } else {
                "Renews automatically on $formattedDate ($monthlyPriceFormatted)"
            }

            return UserSubscriptionDetails(
                tierId = sanitizedTier,
                tierInfo = tierInfo,
                expiresAtIso = expiresAtIso,
                isAutoRenew = true,
                statusText = statusText,
                statusType = SubscriptionStatusType.AUTO_RENEW,
                daysRemaining = days,
                isExpiringSoon = false, // Auto-renew handles payment automatically
                isExpired = false,
                formattedExpiryDate = formattedDate,
                subscriptionSource = subscriptionSource,
                subscriptionStatus = subscriptionStatus.ifBlank { "active" },
                googlePlayProductId = googlePlayProductId
            )
        }

        // Case 4: Free Trial or Time-Bound Access (e.g., 7-Day PRO Trial / Admin Override / Canceled Play Sub)
        val remainingPart = when {
            days <= 0 -> "(Expires today)"
            days == 1L -> "(1 day remaining)"
            else -> "($days days remaining)"
        }
        val statusText = if (subscriptionSource.equals("google_play", ignoreCase = true) &&
            subscriptionStatus.equals("canceled", ignoreCase = true)
        ) {
            "Canceled in Google Play - active until $formattedDate"
        } else {
            "Expires on $formattedDate $remainingPart"
        }

        return UserSubscriptionDetails(
            tierId = sanitizedTier,
            tierInfo = tierInfo,
            expiresAtIso = expiresAtIso,
            isAutoRenew = false,
            statusText = statusText,
            statusType = SubscriptionStatusType.TIME_BOUND_TRIAL,
            daysRemaining = days,
            isExpiringSoon = isExpiringSoon,
            isExpired = false,
            formattedExpiryDate = formattedDate,
            subscriptionSource = subscriptionSource,
            subscriptionStatus = subscriptionStatus.ifBlank { "active" },
            googlePlayProductId = googlePlayProductId
        )
    }

    fun getCachedTier(context: Context): SubscriptionTierInfo {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val tierId = prefs.getString("user_subscription_tier", "free") ?: "free"
        return getTierInfo(tierId)
    }

    fun getCachedSubscriptionDetails(context: Context): UserSubscriptionDetails {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val tierId = prefs.getString("user_subscription_tier", "free") ?: "free"
        val expiresAt = prefs.getString("user_subscription_expires_at", null)
        val isAutoRenew = prefs.getBoolean("user_subscription_auto_renew", false)
        val wasExpired = prefs.getBoolean("user_subscription_was_expired", false)
        val expiredTierName = prefs.getString("user_subscription_expired_tier_name", null)
        val source = prefs.getString("user_subscription_source", if (tierId == "free") "free" else "promo_claim") ?: "free"
        val status = prefs.getString("user_subscription_status", if (tierId == "free") "inactive" else "active") ?: "inactive"
        val playProductId = prefs.getString("user_google_play_product_id", null)

        return calculateSubscriptionDetails(
            tierId = tierId,
            expiresAtIso = expiresAt,
            isAutoRenew = isAutoRenew,
            wasRecentlyExpired = wasExpired,
            expiredTierName = expiredTierName,
            subscriptionSource = source,
            subscriptionStatus = status,
            googlePlayProductId = playProductId
        )
    }

    fun saveCachedDetails(
        context: Context,
        tierId: String,
        expiresAt: String?,
        isAutoRenew: Boolean = false,
        wasExpired: Boolean = false,
        expiredTierName: String? = null,
        subscriptionSource: String = if (tierId.equals("free", ignoreCase = true)) "free" else "promo_claim",
        subscriptionStatus: String = if (tierId.equals("free", ignoreCase = true)) "inactive" else "active",
        googlePlayProductId: String? = null
    ) {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("user_subscription_tier", tierId.lowercase())
            .putString("user_subscription_expires_at", expiresAt)
            .putBoolean("user_subscription_auto_renew", isAutoRenew)
            .putBoolean("user_subscription_was_expired", wasExpired)
            .putString("user_subscription_expired_tier_name", expiredTierName)
            .putString("user_subscription_source", subscriptionSource)
            .putString("user_subscription_status", subscriptionStatus)
            .putString("user_google_play_product_id", googlePlayProductId)
            .apply()
    }

    fun clearExpiredNotice(context: Context) {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("user_subscription_was_expired", false)
            .putString("user_subscription_expired_tier_name", null)
            .apply()
    }

    suspend fun fetchUserTier(context: Context): SubscriptionTierInfo {
        val details = fetchUserSubscriptionDetails(context)
        return details.tierInfo
    }

    /**
     * Fetches user profile, calculates detailed status, and handles graceful expiration fallback if needed.
     */
    suspend fun fetchUserSubscriptionDetails(context: Context): UserSubscriptionDetails = withContext(Dispatchers.IO) {
        try {
            fetchLiveTierConfigs(context)
        } catch (_: Exception) {}

        val userId = SupabaseAuthService.getCurrentUserId() ?: return@withContext getCachedSubscriptionDetails(context)
        try {
            val profile = SupabaseAuthService.getUserProfile()
            val rawTier = profile?.subscription_tier ?: "free"
            val rawExpiresAt = profile?.subscription_expires_at
            val rawAutoRenew = profile?.subscription_auto_renew ?: false
            val rawSource = profile?.subscription_source ?: if (rawTier == "free") "free" else "promo_claim"
            val rawStatus = profile?.subscription_status ?: if (rawTier == "free") "inactive" else "active"
            val rawPlayProductId = profile?.google_play_product_id

            val details = calculateSubscriptionDetails(
                tierId = rawTier,
                expiresAtIso = rawExpiresAt,
                isAutoRenew = rawAutoRenew,
                subscriptionSource = rawSource,
                subscriptionStatus = rawStatus,
                googlePlayProductId = rawPlayProductId
            )

            // Graceful Expiration Fallback: If expired, downgrade user in Supabase to free without deleting stores/products.
            // For Google Play subscriptions, silently check Google Play first in case a renewal webhook was briefly delayed.
            if (details.isExpired && rawTier != "free") {
                if (rawSource.equals("google_play", ignoreCase = true)) {
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastSilentPlayRestoreAtMs > 30_000L) {
                        lastSilentPlayRestoreAtMs = nowMs
                        val restore = runCatching { GooglePlayBillingManager.restorePurchases(context) }.getOrNull()
                        if (restore?.isSuccess == true && (restore.getOrNull()?.first ?: 0) > 0) {
                            val refreshedProfile = runCatching { SupabaseAuthService.getUserProfile() }.getOrNull()
                            if (refreshedProfile != null) {
                                val rTier = refreshedProfile.subscription_tier ?: "free"
                                val rExp = refreshedProfile.subscription_expires_at
                                val rAuto = refreshedProfile.subscription_auto_renew ?: false
                                val rSource = refreshedProfile.subscription_source ?: "google_play"
                                val rStatus = refreshedProfile.subscription_status ?: "active"
                                val rProd = refreshedProfile.google_play_product_id
                                val refreshedDetails = calculateSubscriptionDetails(
                                    tierId = rTier,
                                    expiresAtIso = rExp,
                                    isAutoRenew = rAuto,
                                    subscriptionSource = rSource,
                                    subscriptionStatus = rStatus,
                                    googlePlayProductId = rProd
                                )
                                if (!refreshedDetails.isExpired && refreshedDetails.tierId != "free") {
                                    saveCachedDetails(
                                        context = context,
                                        tierId = refreshedDetails.tierId,
                                        expiresAt = refreshedDetails.expiresAtIso,
                                        isAutoRenew = refreshedDetails.isAutoRenew,
                                        wasExpired = false,
                                        expiredTierName = null,
                                        subscriptionSource = refreshedDetails.subscriptionSource,
                                        subscriptionStatus = refreshedDetails.subscriptionStatus,
                                        googlePlayProductId = refreshedDetails.googlePlayProductId
                                    )
                                    return@withContext refreshedDetails
                                }
                            }
                        }
                    }
                }

                val expiredTierInfo = getTierInfo(rawTier)
                if (!rawSource.equals("google_play", ignoreCase = true)) {
                    try {
                        val payload = buildJsonObject {
                            put("subscription_tier", "free")
                            put("subscription_expires_at", kotlinx.serialization.json.JsonNull)
                            put("subscription_auto_renew", false)
                        }
                        SupabaseProvider.client.postgrest["app_users"].update(payload) {
                            filter { eq("id", userId) }
                        }
                        // Sync stores owned by this user to free as well
                        val storePayload = buildJsonObject {
                            put("subscription_tier", "free")
                            put("subscription_expires_at", kotlinx.serialization.json.JsonNull)
                            put("subscription_auto_renew", false)
                        }
                        SupabaseProvider.client.postgrest["stores"].update(storePayload) {
                            filter { eq("owner_id", userId) }
                        }
                    } catch (ex: Exception) {
                        Log.w("SubscriptionManager", "Note: Graceful expiration sync failed: ${ex.message}")
                    }
                }

                saveCachedDetails(
                    context = context,
                    tierId = "free",
                    expiresAt = null,
                    isAutoRenew = false,
                    wasExpired = true,
                    expiredTierName = expiredTierInfo.name,
                    subscriptionSource = rawSource,
                    subscriptionStatus = "expired",
                    googlePlayProductId = rawPlayProductId
                )

                return@withContext details.copy(
                    tierId = "free",
                    tierInfo = TIER_FREE,
                    statusType = SubscriptionStatusType.EXPIRED,
                    expiredTierName = expiredTierInfo.name
                )
            }

            saveCachedDetails(
                context = context,
                tierId = details.tierId,
                expiresAt = details.expiresAtIso,
                isAutoRenew = details.isAutoRenew,
                wasExpired = false,
                expiredTierName = null,
                subscriptionSource = details.subscriptionSource,
                subscriptionStatus = details.subscriptionStatus,
                googlePlayProductId = details.googlePlayProductId
            )
            return@withContext details
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Error fetching user subscription: ${e.message}", e)
            return@withContext getCachedSubscriptionDetails(context)
        }
    }

    /**
     * Updates the user's subscription tier.
     * When upgrading to PRO/VIP, sets duration & auto-renew automatically based on tier configs if not explicitly specified.
     */
    suspend fun updateUserSubscription(
        context: Context,
        newTierId: String,
        durationDays: Int? = null,
        isAutoRenew: Boolean = false,
        explicitExpiresAtIso: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val userId = SupabaseAuthService.getCurrentUserId() ?: return@withContext false
        val sanitizedTier = newTierId.lowercase()
        val targetInfo = getTierInfo(sanitizedTier)

        try {
            val expiresAtIso: String? = when {
                sanitizedTier == "free" -> null
                !explicitExpiresAtIso.isNullOrBlank() -> explicitExpiresAtIso
                durationDays != null -> {
                    val expMs = System.currentTimeMillis() + (durationDays.toLong() * 24 * 60 * 60 * 1000)
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(expMs))
                }
                targetInfo.trialDays > 0 -> {
                    val expMs = System.currentTimeMillis() + (targetInfo.trialDays.toLong() * 24 * 60 * 60 * 1000)
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(expMs))
                }
                else -> {
                    // Default monthly subscription (30 days) with auto-renew
                    val expMs = System.currentTimeMillis() + (30L * 24 * 60 * 60 * 1000)
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(expMs))
                }
            }

            val autoRenewFlag = if (sanitizedTier == "free") {
                false
            } else if (!explicitExpiresAtIso.isNullOrBlank()) {
                isAutoRenew
            } else {
                isAutoRenew || (targetInfo.trialDays == 0 && durationDays == null)
            }

            val payload = buildJsonObject {
                put("subscription_tier", sanitizedTier)
                if (expiresAtIso != null) {
                    put("subscription_expires_at", expiresAtIso)
                } else {
                    put("subscription_expires_at", kotlinx.serialization.json.JsonNull)
                }
                put("subscription_auto_renew", autoRenewFlag)
            }

            SupabaseProvider.client.postgrest["app_users"].update(payload) {
                filter { eq("id", userId) }
            }

            // Sync stores owned by this user
            try {
                val storePayload = buildJsonObject {
                    put("subscription_tier", sanitizedTier)
                    if (expiresAtIso != null) {
                        put("subscription_expires_at", expiresAtIso)
                    } else {
                        put("subscription_expires_at", kotlinx.serialization.json.JsonNull)
                    }
                    put("subscription_auto_renew", autoRenewFlag)
                    if (!targetInfo.allowCustomerPairing) {
                        put("is_public", false)
                    }
                }
                SupabaseProvider.client.postgrest["stores"].update(storePayload) {
                    filter { eq("billing_owner_id", userId) }
                }
            } catch (_: Exception) {}

            saveCachedDetails(
                context = context,
                tierId = sanitizedTier,
                expiresAt = expiresAtIso,
                isAutoRenew = autoRenewFlag,
                wasExpired = false,
                expiredTierName = null
            )
            true
        } catch (e: Exception) {
            e.printStackTrace()
            saveCachedDetails(
                context = context,
                tierId = sanitizedTier,
                expiresAt = null,
                isAutoRenew = false,
                wasExpired = false,
                expiredTierName = null
            )
            true
        }
    }

    /**
     * Cancels an active subscription / auto-renewal and downgrades the user to the Free tier.
     * All stores and items remain completely preserved.
     */
    suspend fun cancelSubscription(context: Context): Boolean = withContext(Dispatchers.IO) {
        updateUserSubscription(context, "free")
    }

    /**
     * Fetches the live active subscription tier for a specific store.
     * Looks up billing owner's active status and handles expiration.
     */
    suspend fun fetchStoreSubscriptionTier(storeId: String): SubscriptionTierInfo = withContext(Dispatchers.IO) {
        try {
            @Serializable
            data class StoreBillingRow(
                val id: String,
                val billing_owner_id: String? = null,
                val subscription_tier: String? = null,
                val subscription_expires_at: String? = null,
                val is_public: Boolean = false,
                val is_public_preference: Boolean = false
            )

            val rows = SupabaseProvider.client.postgrest["stores"].select {
                filter { eq("id", storeId) }
                limit(1)
            }.decodeList<StoreBillingRow>()

            val store = rows.firstOrNull() ?: return@withContext TIER_FREE
            var tierId = "free"
            val expIso = store.subscription_expires_at

            // 1. Resolve store owner ID (check billing_owner_id first, fallback to store_members)
            var ownerId = store.billing_owner_id
            if (ownerId.isNullOrBlank()) {
                try {
                    @Serializable
                    data class MemberRow(val user_id: String, val role: String)
                    val memberRows = SupabaseProvider.client.postgrest["store_members"].select {
                        filter {
                            eq("store_id", storeId)
                            eq("role", "owner")
                        }
                        limit(1)
                    }.decodeList<MemberRow>()
                    ownerId = memberRows.firstOrNull()?.user_id
                } catch (_: Exception) {}
            }

            // 2. Fetch the owner's active tier from app_users
            if (!ownerId.isNullOrBlank()) {
                try {
                    @Serializable
                    data class OwnerUserRow(
                        val id: String,
                        val subscription_tier: String? = null,
                        val subscription_expires_at: String? = null
                    )
                    val ownerRows = SupabaseProvider.client.postgrest["app_users"].select {
                        filter { eq("id", ownerId) }
                        limit(1)
                    }.decodeList<OwnerUserRow>()
                    val owner = ownerRows.firstOrNull()
                    if (owner != null) {
                        val oTier = owner.subscription_tier?.lowercase()?.trim() ?: "free"
                        val ownerExpIso = owner.subscription_expires_at
                        val ownerExpMs = parseIsoToEpochMs(ownerExpIso)
                        if (ownerExpMs != null && System.currentTimeMillis() >= ownerExpMs) {
                            tierId = "free"
                        } else {
                            tierId = oTier
                        }
                    } else {
                        tierId = "free"
                    }
                } catch (_: Exception) {
                    tierId = "free"
                }
            } else {
                // If no owner could be identified, check store record expiration
                val sTier = store.subscription_tier?.lowercase()?.trim() ?: "free"
                val expMs = parseIsoToEpochMs(expIso)
                if (expMs != null && System.currentTimeMillis() >= expMs) {
                    tierId = "free"
                } else {
                    tierId = sTier
                }
            }

            val resolvedTierInfo = getTierInfo(tierId)
            val targetIsPublic = if (resolvedTierInfo.allowCustomerPairing) store.is_public_preference else false

            // 3. Keep stores table in sync asynchronously if stale or if public status does not match tier preference
            if (store.subscription_tier?.lowercase()?.trim() != tierId || 
                (store.billing_owner_id.isNullOrBlank() && !ownerId.isNullOrBlank()) ||
                store.is_public != targetIsPublic) {
                try {
                    val updateObj = buildJsonObject {
                        put("subscription_tier", tierId)
                        if (!ownerId.isNullOrBlank()) {
                            put("billing_owner_id", ownerId)
                        }
                        put("is_public", targetIsPublic)
                    }
                    SupabaseProvider.client.postgrest["stores"].update(updateObj) {
                        filter { eq("id", storeId) }
                    }
                } catch (_: Exception) {}
            }

            resolvedTierInfo
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Failed to fetch store subscription tier for $storeId: ${e.message}")
            TIER_FREE
        }
    }

    fun formatLimitText(limit: Int): String {
        return if (limit == Int.MAX_VALUE || limit >= 90000) "Unlimited" else limit.toString()
    }

    fun formatCountWithLimit(count: Int, limit: Int, isVip: Boolean = false): CharSequence {
        if (isVip || limit >= 90000 || limit <= 0 || limit == Int.MAX_VALUE) {
            return count.toString()
        }
        val countStr = count.toString()
        val limitStr = " /$limit"
        val fullText = "$countStr$limitStr"
        val spannable = SpannableString(fullText)
        val start = countStr.length
        val end = fullText.length
        spannable.setSpan(
            ForegroundColorSpan(Color.parseColor("#757575")),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        spannable.setSpan(
            RelativeSizeSpan(0.65f),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return spannable
    }

    fun resolveEffectiveTier(userTier: String?, storeTier: String?): String {
        val s = storeTier?.lowercase()?.trim()
        if (!s.isNullOrBlank()) return s
        val u = userTier?.lowercase()?.trim()
        return if (!u.isNullOrBlank()) u else "free"
    }

    /**
     * Shows a consistent, friendly paywall modal when a gated feature is tapped.
     */
    fun showFeatureGatedDialog(
        activity: android.app.Activity,
        featureName: String,
        requiredTier: String = "pro",
        onDismiss: (() -> Unit)? = null
    ) {
        val tierName = if (requiredTier.equals("vip", ignoreCase = true)) "VIP" else "PRO"
        if (requiredTier.equals("vip", ignoreCase = true) && !SubscriptionConfig.IS_VIP_VISIBLE) {
            ReusableDialogHelper.showCustomDialog(
                context = activity,
                title = "Feature Unavailable",
                message = "$featureName is not available on your current plan.",
                positiveButtonText = "Got It",
                positiveAction = {
                    onDismiss?.invoke()
                },
                negativeButtonText = null
            )
            return
        }
        ReusableDialogHelper.showCustomDialog(
            context = activity,
            title = "Upgrade to $tierName",
            message = "$featureName is available on the $tierName plan. Upgrade today to unlock this feature and enjoy more tools to grow your store.",
            positiveButtonText = "UPGRADE",
            positiveAction = {
                onDismiss?.invoke()
                SubscriptionPaywallActivity.launch(activity, requiredTier)
            },
            negativeButtonText = "Cancel",
            negativeAction = {
                onDismiss?.invoke()
            }
        )
    }

    /**
     * Shows a consistent, friendly modal when a resource capacity limit is reached.
     */
    fun showCapacityReachedDialog(
        activity: android.app.Activity,
        resourceName: String,
        limit: Int,
        requiredTier: String = "pro"
    ) {
        val tierName = if (requiredTier.equals("vip", ignoreCase = true)) "VIP" else "PRO"
        val word = if (limit == 1) resourceName else "${resourceName}s"
        if (requiredTier.equals("vip", ignoreCase = true) && !SubscriptionConfig.IS_VIP_VISIBLE) {
            ReusableDialogHelper.showCustomDialog(
                context = activity,
                title = "Limit Reached",
                message = "You have reached your limit of $limit $word on your current plan.",
                positiveButtonText = "Got It",
                positiveAction = {},
                negativeButtonText = null
            )
            return
        }
        ReusableDialogHelper.showCustomDialog(
            context = activity,
            title = "Upgrade to $tierName",
            message = "You have reached your limit of $limit $word on your current plan. Upgrade to $tierName to increase your capacity and add more $word.",
            positiveButtonText = "UPGRADE",
            positiveAction = {
                SubscriptionPaywallActivity.launch(activity, requiredTier)
            },
            negativeButtonText = "Cancel"
        )
    }

    // Daily Quota Tracking (with local midnight reset & bonus ad reward)
    enum class DailyQuotaType {
        AI_PARSE,
        PHOTO_SCAN,
        INTERNET_SEARCH
    }

    fun getTodayDateKey(): String {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            sdf.format(Date())
        } catch (e: Exception) {
            "today"
        }
    }

    private fun getUsagePrefKey(uid: String?, type: DailyQuotaType, dateKey: String): String {
        val resolvedUid = uid ?: "guest"
        return "quota_usage_${type.name}_${resolvedUid}_$dateKey"
    }

    private fun getBonusPrefKey(uid: String?, type: DailyQuotaType, dateKey: String): String {
        val resolvedUid = uid ?: "guest"
        return "quota_bonus_${type.name}_${resolvedUid}_$dateKey"
    }

    fun getDailyUsage(context: Context, uid: String?, type: DailyQuotaType): Int {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val dateKey = getTodayDateKey()
        return prefs.getInt(getUsagePrefKey(uid, type, dateKey), 0)
    }

    fun getRemainingBaseQuota(context: Context, uid: String?, type: DailyQuotaType, tierLimit: Int): Int {
        if (tierLimit >= 999999) return 999999
        val usage = getDailyUsage(context, uid, type)
        return (tierLimit - usage).coerceAtLeast(0)
    }

    fun getBonusQuota(context: Context, uid: String?, type: DailyQuotaType): Int {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val dateKey = getTodayDateKey()
        return prefs.getInt(getBonusPrefKey(uid, type, dateKey), 0)
    }

    fun hasQuotaAvailable(context: Context, uid: String?, type: DailyQuotaType, tierLimit: Int): Boolean {
        if (tierLimit >= 999999) return true
        val baseRemaining = getRemainingBaseQuota(context, uid, type, tierLimit)
        val adPasses = getBonusQuota(context, uid, type)
        return (baseRemaining > 0 || adPasses > 0)
    }

    fun consumeQuota(context: Context, uid: String?, type: DailyQuotaType, tierLimit: Int = 1) {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val dateKey = getTodayDateKey()
        val currentUsage = prefs.getInt(getUsagePrefKey(uid, type, dateKey), 0)
        val currentAdPasses = prefs.getInt(getBonusPrefKey(uid, type, dateKey), 0)

        if (currentUsage < tierLimit) {
            // Consume from standard base daily tier limit
            prefs.edit().putInt(getUsagePrefKey(uid, type, dateKey), currentUsage + 1).apply()
        } else if (currentAdPasses > 0) {
            // Consume 1 temporary ad pass
            prefs.edit().putInt(getBonusPrefKey(uid, type, dateKey), currentAdPasses - 1).apply()
        } else {
            prefs.edit().putInt(getUsagePrefKey(uid, type, dateKey), currentUsage + 1).apply()
        }
    }

    fun incrementDailyUsage(context: Context, uid: String?, type: DailyQuotaType, tierLimit: Int = 1) {
        consumeQuota(context, uid, type, tierLimit)
    }

    fun grantBonusAccess(context: Context, uid: String?, type: DailyQuotaType, count: Int = 1) {
        val prefs = context.getSharedPreferences("presyo_prefs", Context.MODE_PRIVATE)
        val dateKey = getTodayDateKey()
        val current = prefs.getInt(getBonusPrefKey(uid, type, dateKey), 0)
        prefs.edit().putInt(getBonusPrefKey(uid, type, dateKey), current + count).apply()
    }

    /**
     * Shows a friendly, non-technical soft gate dialog when daily quota is exhausted.
     * Free Tier -> Upgrade to PRO with Watch Ad option
     * PRO Tier -> Upgrade to VIP with Watch Ad option
     */
    fun showQuotaExhaustedDialog(
        activity: android.app.Activity,
        quotaType: DailyQuotaType,
        currentTierId: String,
        onBonusGranted: () -> Unit
    ) {
        val isPro = currentTierId.equals("pro", ignoreCase = true)
        val isVip = isVipTier(currentTierId)
        val uid = SupabaseAuthService.getCurrentUserId()

        val typeName = when (quotaType) {
            DailyQuotaType.AI_PARSE -> "AI parsing"
            DailyQuotaType.PHOTO_SCAN -> "photo scanning"
            DailyQuotaType.INTERNET_SEARCH -> "internet search"
        }

        val bonusTypeName = when (quotaType) {
            DailyQuotaType.AI_PARSE -> "AI parse"
            DailyQuotaType.PHOTO_SCAN -> "photo scan"
            DailyQuotaType.INTERNET_SEARCH -> "internet search"
        }

        val title: String
        val message: String
        val positiveBtnText: String
        val positiveAction: () -> Unit

        if (!isPro && !isVip) {
            // Free Tier user
            title = "Upgrade to PRO"
            message = "You have used all your daily $typeName limit for today. You can watch a short ad to get 1 bonus access for $bonusTypeName right away, or upgrade to PRO for higher daily limits."
            positiveBtnText = "UPGRADE"
            positiveAction = {
                SubscriptionPaywallDialog.show(activity, "pro")
            }
        } else if (isPro && SubscriptionConfig.IS_VIP_VISIBLE) {
            // PRO Tier user (When VIP is enabled)
            title = "Upgrade to VIP"
            message = "You have used all your daily PRO limit for $typeName. You can watch a short ad to get 1 bonus access for $bonusTypeName right away, or upgrade to VIP for unlimited daily limits."
            positiveBtnText = "UPGRADE"
            positiveAction = {
                SubscriptionPaywallDialog.show(activity, "vip")
            }
        } else {
            // VIP Tier or PRO tier when VIP is hidden
            title = "Daily Limit Reached"
            message = "You have reached your daily $typeName limit. You can watch a short ad to get 1 bonus access for $bonusTypeName right away."
            positiveBtnText = "Close"
            positiveAction = {}
        }

        ReusableDialogHelper.showCustomDialog(
            context = activity,
            title = title,
            message = message,
            positiveButtonText = positiveBtnText,
            positiveAction = positiveAction,
            negativeButtonText = "Watch Ad",
            negativeAction = {
                grantBonusAccess(activity, uid, quotaType, 1)
                android.widget.Toast.makeText(
                    activity,
                    "1 bonus access added for today.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                onBonusGranted.invoke()
            }
        )
    }

    /**
     * Claims a promotional tier (PRO or VIP) for the current user.
     * Synchronizes promotional expiration timestamp with the Admin configuration (e.g. future promo_end_at or default +30 days).
     */
    suspend fun claimPromotionalTier(
        context: Context,
        tierId: String = "pro"
    ): Result<UserSubscriptionDetails> = withContext(Dispatchers.IO) {
        val normalized = tierId.lowercase().trim()
        val sanitizedTier = if (normalized in setOf("pro", "vip", "vip_multi", "vip_chain")) normalized else "pro"
        try {
            val userId = SupabaseAuthService.getCurrentUserId()
                ?: return@withContext Result.failure(IllegalStateException("User is not authenticated"))

            // 1. Fetch live tier configs from Supabase
            val configs = fetchLiveTierConfigs(context)
            val tierConfig = configs[sanitizedTier]

            // 2. Resolve dynamic promotional expiration date (use Admin promo_end_at if configured and in the future, else +30 days)
            val configuredPromoEnd = tierConfig?.promo_end_at?.takeIf { it.isNotBlank() }
            val configuredPromoEndMs = parseIsoToEpochMs(configuredPromoEnd)
            val hasValidFuturePromoEnd = configuredPromoEnd != null &&
                configuredPromoEndMs != null &&
                configuredPromoEndMs > System.currentTimeMillis()

            val resolvedExpiresAtIso: String = if (hasValidFuturePromoEnd) {
                configuredPromoEnd!!
            } else {
                val expMs = System.currentTimeMillis() + (30L * 24 * 60 * 60 * 1000)
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(expMs))
            }

            // 3. Update user subscription record in Supabase & local cache atomically with isAutoRenew = false
            updateUserSubscription(
                context = context,
                newTierId = sanitizedTier,
                durationDays = 30,
                isAutoRenew = false,
                explicitExpiresAtIso = resolvedExpiresAtIso
            )

            // 4. Log ₱0 promotional payment record
            try {
                val paymentPayload = buildJsonObject {
                    put("user_id", userId)
                    put("tier_id", sanitizedTier)
                    put("amount", 0.0)
                    put("currency", "PHP")
                    put("payment_method", "promotional_claim")
                    put("status", "paid")
                }
                SupabaseProvider.client.postgrest["subscription_payments"].insert(paymentPayload)
            } catch (e: Exception) {
                Log.w("SubscriptionManager", "Non-critical: Could not insert promotional record into subscription_payments: ${e.message}")
            }

            val details = calculateSubscriptionDetails(sanitizedTier, resolvedExpiresAtIso, isAutoRenew = false)
            Result.success(details)
        } catch (e: Exception) {
            Log.e("SubscriptionManager", "Error claiming promotional ${sanitizedTier.uppercase()} tier", e)
            Result.failure(e)
        }
    }

    /**
     * Backwards-compatible wrapper for claiming the promotional PRO Tier.
     */
    suspend fun claimPromotionalProTier(context: Context): Result<UserSubscriptionDetails> {
        return claimPromotionalTier(context, "pro")
    }
}
