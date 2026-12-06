# 🚀 Phase 1: Play Store Readiness, Dynamic Subscription Engine & Promotional Claim Mode

**Project:** Presyohan Mobile & Supabase Backend  
**Document Location:** `tempfiles/Phase 1 playstore readines and Subscription implementation plan/Phase_1_Implementation_Plan.md`  
**Last Updated:** December 6, 2026  
**Status:** Phase 1 Live in Production ✅ | Stage 1 (Admin 5-Tier) → Stage 2 (POS) → Stage 3 (Google Play Billing) 🟡  

---

## 📌 Executive Summary

Master blueprint for Presyohan Mobile's Play Store launch and monetization:
1. **Play Store Technical & Policy Readiness** — Camera permission, in-app + web account deletion, R8 release signing, verified Personal Account (**Live in Production ✅**).
2. **Dynamic Subscription Engine** — **Google Play Console** owns actual billing prices/cycles/offers; **Web Admin** owns quotas, limits, feature flags, benefits, and active Play offer selection.
3. **Phase 1 Promotional Claim Mode** — Live `PROMO_CLAIM_FREE` launch mode (**Completed ✅**).
4. **Sprint 6: Direct Google Play Billing Cutover** — Paid Monthly & Yearly subscriptions on Personal Account (`SpennyWise`) with **GoTyme Bank SWIFT payouts** (no business permit required by Google).

---

## 🚨 Section 1: Technical Code Blockers (Play Store Readiness)

### 1. Camera Permission (`AndroidManifest.xml`) — [COMPLETED ✅]
* **Problem:** [AddMultipleItemsActivity.kt](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/AddMultipleItemsActivity.kt) requested runtime permission for `android.Manifest.permission.CAMERA` during item photo scans, but the permission was not declared in `AndroidManifest.xml`.
* **Fix Applied:** Declared `<uses-permission android:name="android.permission.CAMERA" />` in `AndroidManifest.xml`.

---

### 2. Mandatory In-App Account Deletion (Google Play Mandate) — [COMPLETED ✅]
* **Problem:** Google Play Policy strictly mandates that any app supporting user sign-up (`SignupActivity`) MUST provide:
  1. An in-app button allowing users to permanently delete their account and personal data.
  2. A public web link for users to submit account deletion requests outside the app.
* **Fix Applied:**
  * Implemented a **"Delete Account"** confirmation dialog in `AccountSecurityActivity.kt`.
  * Created Supabase RPC `delete_user_account()` that purges user records from `auth.users`, `app_users`, and cascading store memberships.
  * Provided public landing page on Presyohan Website (`https://presyohan.com/delete-account`).

---

### 3. Release Build Security & App Protection (`build.gradle.kts`) — [COMPLETED ✅]
* **Fix Applied:**
  * Enabled R8 shrinker/obfuscator: `isMinifyEnabled = true` and `isShrinkResources = true`.
  * Configured `signingConfigs` block in `build.gradle.kts`.
  * Configured BuildConfig injection for `GEMINI_API_KEY`, `SUPABASE_URL`, and `SUPABASE_ANON_KEY`.

---

## 💰 Section 2: Dynamic Subscription Architecture (Admin ↔ Google Play Sync)

> ⚡ **Admin-Controlled Pricing + Google Play Auto-Sync:**  
> Google Play only charges prices stored in Play Console, and the app must display Google Play's live `ProductDetails` price.  
> **How Admin controls prices from Web Admin:** Saving a price in Web Admin triggers a Supabase Edge Function (`sync-play-store-pricing`) that calls Google Play's API to update the Play Console price automatically (new users pay it right away; existing users follow Google's advance notice rules).

| Responsibility | Source of Truth | What It Controls |
| :--- | :--- | :--- |
| **Base Prices (Auto-Synced)** | **Web Admin → Google Play API** | Monthly & Yearly prices for `pro`, `vip` (1 POS), `vip_multi` (Admin-editable `max_pos_stores`, default 3), `vip_chain` (Unlimited POS). |
| **Checkout, VAT & Promos** | **Google Play Console** (`ProductDetails`) | Live checkout, 12% PH VAT, 15% Play fee, and pre-created trial/promo offers toggled via `active_play_offer_id`. |
| **Quotas, Limits & Features** | **Web Admin (`subscription_tiers`)** | Store/POS store caps, staff/item/AI limits, feature flags, benefit lists (100% live, zero app update). |

---

## 🎁 Section 3: Phase 1 Promotional "CLAIM NOW!" Engine & UI Flow

### Why this approach?
* **Zero Play Store Rejection Risk:** When Google Play testers tap **`[ CLAIM NOW! ]`**, it executes a real, working in-app activation flow without broken links or failing payment sheets.
* **No Day-1 Tax or Banking Blockers:** You do not need a BIR TIN, W-8BEN, or bank account setup on Day 1 to publish to Google Play.
* **Preserves ₱99 Value Anchoring:** Users see that PRO is a valuable premium service with a limited-time 100% discount, rather than assuming the app is permanently free.

### The 4-Step Claim Experience (PRO & VIP):
1. **User Taps CTA Button (`[ CLAIM NOW! ]` / `[ UPGRADE TO VIP ]`):**
   * Tapping the button on `SubscriptionPaywallDialog`, `SubscriptionPaywallActivity`, or `SubscriptionStatusActivity` for **either PRO or VIP** triggers a **2.5-second realistic loading state** (`"Activating PRO Tier..."` / `"Activating VIP Tier..."`, giving users a tangible sensation of account verification and upgrade processing — with zero website payment gateway redirection).
2. **Backend Activation (`claimPromotionalTier`):**
   * Supabase updates `app_users.subscription_tier = 'pro'` or `'vip'` with `subscription_auto_renew = false`.
   * Sets `subscription_expires_at` synchronized dynamically with the Admin's active future promotional expiry date (`promo_end_at`, or default *+30 days*).
   * Automatically synchronizes store tiers and unlocks limits.
3. **Custom Presyohan Success Dialog:**
   * Uses the bespoke Presyohan dialog layout ([`dialog_export_complete.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_export_complete.xml)):
     * **Top-Left Logo:** Authentic Presyohan brand header (`atong presyohan?`).
     * **Graphic:** Clean grey checkmark (`ic_checkmark`).
     * **Title:** `"${tier.name} Activated!"` (e.g., `"PRO Tier Activated!"` in Warm Tangerine / `"VIP Tier Activated!"` in Market Cyan; Font: *Balsamiq Sans*, Bold, 20sp).
     * **Dynamic Message (100% Data-Driven):**  
       `"You have successfully claimed the promotional ${tier.name}. Enjoy ${storesText}, ${itemsText}, and ${aiText}."` (Font: *Radio Canada Big*, 14sp).
     * **Done Button:** Full-width pill **`[ Done ]`** button in Market Cyan (`#00bcd4`).
4. **Instant Unlock:**
   * Dismissing the dialog immediately refreshes the UI and unlocks PRO or VIP limits across the app.

---

## 👁️ Section 4: VIP Tier & Pill Tab Visibility Architecture — [UNHIDDEN & ACTIVE ✅]

VIP tier visibility and upgrade funnels are controlled centrally via `SubscriptionConfig.IS_VIP_VISIBLE = true`:
1. **`SubscriptionPaywallDialog.kt` / `activity_subscription_paywall.xml`:**
   * **Pill Tab container is visible** (`btnTabPro` / `btnTabVip` toggle bar).
   * Supports interactive 2-tier carousel swiping (PRO and VIP cards).
2. **`SubscriptionStatusActivity.kt`:**
   * Fully displays all 3 plan comparison cards (**PRO**, **VIP**, and **Free**).
   * PRO users see the `"UPGRADE TO VIP"` action button on their active card.
3. **Capacity Reached Alerts (`SubscriptionManager.kt`, `CreateStoreDialogHelper.kt`, `SelectPresyohanActivity.kt`):**
   * Soft-lock prompts guide users reaching PRO limits to *"Upgrade to VIP"* with direct deep-links to the VIP paywall.

---

## ⚡ Section 5: Sprint 6 — Direct Google Play Billing Blueprint (Personal Account + GoTyme)

Google acts as Merchant of Record on your verified Personal Account (`SpennyWise`, ID `8486090963981976962`). **No DTI / Mayor's Business Permit required** to enable subscriptions or receive payouts. Buyers in the Philippines automatically get **GCash, Maya, ShopeePay, Carrier Billing, and Cards** via Google Play.

### 5.1 Play Console & GoTyme Bank Setup (No Code)
* **Payout Bank (Wire Transfer / SWIFT):**
  * **Bank Name:** `GoTyme Bank Corporation` | **SWIFT:** `GOTYPHM2XXX` *(verify in GoTyme app → `+ Deposit` → `Receive money from abroad` → `SWIFT`)*
  * **Account:** Main everyday GoTyme account number *(NOT Go Save)*, exact legal name match to verified Google Payments Profile.
  * **Payout Terms:** USD wire (auto-converted to PHP in 1–5 days) | **\$100 USD** minimum payout | GoTyme fee: **\$5 flat + 0.6% FX** *(+ possible intermediary bank fee)*.
* **Tax & Fees:** Submit digital **Form W-8BEN** (individual) in Payments Profile. Subscription fee is **15% from Day 1**; Google collects **12% PH VAT (RA 12023)** automatically (~₱75 net on ₱99 PRO / ~₱227 net on ₱299 VIP).
* **Play Console Subscriptions (4 Paid Tiers — Aligned with Phase 2 POS):**
  * `presyohan_pro` — **PRO** (Standard Store power tools, `max_pos_stores = 0`) → `pro-monthly` (₱99), `pro-yearly`, + optional 7-day trial offer.
  * `presyohan_vip` — **VIP Single** (`max_pos_stores = 1`, Admin editable) → `vip-monthly` (₱299), `vip-yearly`.
  * `presyohan_vip_multi` — **VIP Multi** (`max_pos_stores` dynamically editable by Admin — e.g., 3, 5, 10; default `3`) → `vip-multi-monthly` (₱499), `vip-multi-yearly`.
  * `presyohan_vip_chain` — **VIP Chain** (`max_pos_stores = 999999` / Unlimited) → `vip-chain-monthly` (₱899), `vip-chain-yearly`.
  * Enable **7-day Grace Period** & **30-day Account Hold**; add team Gmail accounts under **License Testing** for free 5-min test renewals.
  * *Parallel Prep Tip:* Link GoTyme SWIFT + W-8BEN in Play Console anytime during Stages 1–2 so payout approval is already done before Stage 3.

### 5.2 Technical Changes Required (Direct Billing Library 9.0+ & Supabase)
1. **Database Migration (`supabase/migrations`):**
   * `app_users`: Add `subscription_source` (`free | promo_claim | admin_override | google_play`), `subscription_status`, `google_play_product_id`, `google_play_base_plan_id`, `google_play_purchase_token` (unique).
   * `subscription_tiers`: Ensure rows for `free`, `pro`, `vip`, `vip_multi`, `vip_chain` + Play mapping columns (`google_play_product_id`, `play_monthly_plan_id`, `play_yearly_plan_id`, `active_play_offer_id`, `max_pos_stores`).
   * `subscription_payments`: Add `google_play_order_id` (unique for idempotency) & `google_play_purchase_token`.
   * Add atomic `SECURITY DEFINER` RPC `sync_google_play_subscription(...)` that updates `app_users` + `stores` + logs payments while **never overwriting active `admin_override` accounts**.
   * Lock down direct client updates to `app_users.subscription_tier` via RLS once live.
2. **Supabase Edge Functions (Direct Play API — Zero 3rd-Party SDK):**
   * `verify-google-play-subscription`: Verifies `purchaseToken` via Android Publisher API v3 (`subscriptionsv2.get`), **acknowledges within 3 days** (prevents auto-refund), calls `sync_google_play_subscription()`.
   * `google-play-rtdn-webhook`: Receives Google Cloud Pub/Sub RTDN events (renewals, cancellations, grace periods, account holds, revocations, tier switches `pro → vip → vip_multi → vip_chain`).
   * `sync-play-store-pricing`: Admin-only Edge Function triggered when Web Admin edits a tier price; pushes updated price to Google Play via Android Publisher API (`monetization.subscriptions.patch` + `basePlans.migratePrices`).
3. **Android Mobile (`Presyohan Mobile`):**
   * Add `com.android.billingclient:billing-ktx:9.0.0` (Play Console enforces 8.0.0+ minimum) + ProGuard rules.
   * Create `GooglePlayBillingManager.kt` (query `ProductDetails` for all 4 paid SKUs, launch checkout with `obfuscatedAccountId = supabaseUserId`, handle pending payments, 1-tap proration upgrades `pro → vip → vip_multi → vip_chain`, and **Restore Purchases**).
   * Switch `SubscriptionConfig.BILLING_MODE = BillingMode.GOOGLE_PLAY_BILLING`.
   * **Remove `openWebCheckout()` fallback** in `SubscriptionPaywallActivity.kt` & `SubscriptionPaywallDialog.kt` (violates Play Payments Policy).
   * Display live Play `ProductDetails` prices + Monthly/Yearly toggle + auto-renew disclosure footer; connect Phase 2 `[ Upgrade Store ]` sheet to the VIP SKUs.
   * Update `SubscriptionStatusActivity.kt` **Cancel/Manage** button: if `subscription_source == 'google_play'`, open Google Play Subscriptions Manager (`https://play.google.com/store/account/subscriptions?sku=<id>&package=com.presyohan.app`) instead of cancelling locally.
4. **Web Admin Portal (`Presyohan Website`):**
   * `SubscriptionManagement.jsx`: Support all 5 tiers (`free`, `pro`, `vip`, `vip_multi`, `vip_chain`), add Play Product/Offer ID fields + **"Sync Price to Google Play"** auto-push via `sync-play-store-pricing`.
   * `SubscriptionOverrideModal.jsx`: Set `subscription_source = 'admin_override'` so Play sync respects manual overrides.

---

## 🎨 Section 6: Bespoke UI/UX Design System Compliance

* **Typography:**
  * Brand & Section Headings: **Balsamiq Sans**
  * Numbers, Graphs, Tables & Microcopy: **Radio Canada Big**
* **Color Hierarchy:**
  * Primary Accent: **Presyohan Warm Tangerine** (`#ff8c00`, `#ea580c`)
  * Secondary Accent: **Market Cyan** (`#00bcd4`, `#0891b2`)
  * Data Accents: **Emerald** (`#10b981`), Neutral Slate (`#0f172a`, `#475569`, `#64748b`)
* **Visual Rules:**
  * Zero default AI aesthetics (no purple/blue gradients, no floating blobs, no emojis in buttons).
  * Clean, authentic layouts with purposeful spacing and native elevation.

---

## 📅 Section 7: Master Execution Roadmap (3-Stage Sequence)

> **Confirmed Build & Review Sequence:**  
> **Stage 1:** Web Admin + DB 5-Tier Setup (editable `max_pos_stores` + per-store `is_pos_upgraded`) → **Test & Review**  
> **Stage 2:** Full Phase 2 POS System (sprint-by-sprint using Admin/Promo overrides; see `Phase_2_Premium_Store_POS_Implementation_Plan.md`) → **Test & Review**  
> **Stage 3:** Connect Real Payments via Google Play Billing (GoTyme SWIFT + Billing 9.0 + Webhooks + Auto-Price Sync) → **License Tester QA & Ship**

```
[x] Step 1–14: Phase 1 Core Complete & App Live in Play Store Production!

--- Stage 1: Web Admin + DB 5-Tier Foundation (Before POS & Payments) ---
[ ] Step 15: DB Migration for 5 Tiers (free, pro, vip, vip_multi, vip_chain), dynamic max_pos_stores & stores.is_pos_upgraded
[ ] Step 16: Update Web Admin (SubscriptionManagement.jsx & Override Modal) with editable max_pos_stores + Mobile SubscriptionManager.kt 5-tier support
[ ] Step 17: Stage 1 Review & QA (Edit VIP Multi max_pos_stores live in Admin → verify Mobile reads updated slot count & owner can pick upgraded stores)

--- Stage 2: Full POS System Build & Careful Testing (Phase 2 Plan) ---
[ ] Step 18: Build & test POS Sprints 2–6 (Orders, Inventory, Utang/Lista, Expenses/Profit, Staff Permissions) using Free/Admin Overrides
    *(Parallel Prep: Link GoTyme SWIFT + W-8BEN in Google Play Console while finishing Stages 1–2)*

--- Stage 3: Google Play Billing Cutover (Sprint 6 — After POS QA Passes) ---
[ ] Step 19: Play Console Setup (Verify GoTyme SWIFT + W-8BEN, create 4 SKUs Monthly+Yearly, add License Testers)
[ ] Step 20: Supabase Billing Migration (subscription_source, Play IDs/tokens, sync_google_play_subscription RPC & RLS lock)
[ ] Step 21: Supabase Edge Functions (verify-google-play-subscription, google-play-rtdn-webhook & sync-play-store-pricing)
[ ] Step 22: Android Billing Integration (billing-ktx:9.0.0, Monthly/Yearly Paywall, Upgrade Store VIP Sheet, Remove openWebCheckout, Play Cancel Link)
[ ] Step 23: Web Admin Auto-Price Sync (Trigger sync-play-store-pricing on Save + admin_override protection)
[ ] Step 24: Stage 3 QA (Internal Track License Tester: buy, renew, cancel, upgrade pro→vip→vip_multi→vip_chain, price sync, restore) & Production Rollout
```
