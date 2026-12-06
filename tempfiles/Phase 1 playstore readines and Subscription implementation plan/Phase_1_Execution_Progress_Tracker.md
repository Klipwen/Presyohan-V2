# 🚀 Phase 1 Execution Roadmap & Progress Checklist

**Project:** Presyohan Mobile & Supabase Backend  
**File Location:** `tempfiles/Phase 1 playstore readines and Subscription implementation plan/Phase_1_Execution_Progress_Tracker.md`  
**Last Updated:** December 6, 2026  
**Status:** Phase 1 Live ✅ | Sequence: Stage 1 (Admin 5-Tier) → Stage 2 (Phase 2 POS) → Stage 3 (Sprint 6 Play Billing) 🟡  

---

## 📊 Overall Progress Summary

| Phase / Sprint | Total Tasks | Completed | Status |
| :--- | :---: | :---: | :---: |
| **Sprint 1: Google Play Store & Technical Blockers** | 5 | 5 | ✅ Completed |
| **Sprint 2: Customer Search-First UX & Onboarding** | 6 | 6 | ✅ Completed |
| **Sprint 3: 100% Dynamic Subscription Engine & Admin Tiering** | 7 | 7 | ✅ Completed |
| **Sprint 4: Phase 1 Promotional Claim Engine & UI Streamlining** | 4 | 4 | ✅ Completed |
| **Sprint 5: Production Build, Keystore & Play Store Launch** | 6 | 6 | ✅ Completed |
| **Stage 1 (Pre-POS): Web Admin & DB 5-Tier Setup (`max_pos_stores`)** | 3 | 3 | ✅ Implemented (Run SQL + Live QA) |
| **Stage 3 (Sprint 6): Direct Google Play Billing Monetization (GoTyme)** | 6 | 0 | 📋 After Phase 2 POS |
| **Total** | **37** | **31** | **84% Completed** |

---

## 🏆 Detailed Sprint Checklist

### 🏃‍♂️ Sprint 1: Google Play Store & Technical Blockers (High Priority)

- [x] **Task 1.1: Camera Manifest Permission Fix**
  - **Target File:** [`AndroidManifest.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/AndroidManifest.xml)
  - **Details:** Add `<uses-permission android:name="android.permission.CAMERA" />` to fix camera crash in `AddMultipleItemsActivity.kt`.
  - **Status:** ✅ Completed

- [x] **Task 1.2: In-App Account Deletion UI & Confirmation Dialog**
  - **Target Files:** [`AccountSecurityActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/AccountSecurityActivity.kt), [`activity_account_security.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_account_security.xml)
  - **Details:** Add "Danger Zone: Delete Account" button and confirmation dialog compliant with Google Play Data Safety policy.
  - **Status:** ✅ Completed

- [x] **Task 1.3: Supabase Account Deletion Backend RPC**
  - **Target Location:** [`20260924_000000_add_delete_user_account_rpc.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20260924_000000_add_delete_user_account_rpc.sql)
  - **Details:** Write `delete_user_account()` RPC purging record from `auth.users`, `app_users`, store memberships, and suki customers.
  - **Status:** ✅ Completed

- [x] **Task 1.4: Release Build Security & Minification Setup**
  - **Target Files:** [`build.gradle.kts`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/build.gradle.kts), [`proguard-rules.pro`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/proguard-rules.pro)
  - **Details:** Enable R8 shrinker (`isMinifyEnabled = true`, `isShrinkResources = true`) and add ProGuard rules for Supabase/Ktor/FastExcel.
  - **Status:** ✅ Completed

- [x] **Task 1.5: Release Keystore & Environment Secrets Audit**
  - **Target Files:** [`build.gradle.kts`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/build.gradle.kts)
  - **Details:** Audited BuildConfig fallback injection for `GEMINI_API_KEY`, `SUPABASE_URL`, and `SUPABASE_ANON_KEY`.
  - **Status:** ✅ Completed

---

### 🎨 Sprint 2: Customer Search-First UX & Onboarding Flow

- [x] **Task 2.1: Onboarding Step 2 Card A & Card B Redesign**
  - **Target File:** [`OnboardingActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/OnboardingActivity.kt), [`activity_onboarding.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_onboarding.xml)
  - **Details:** Updated Customer Step 2 UI with Card A ("Direct Price Search") and Card B ("Become a Suki").
  - **Status:** ✅ Completed

- [x] **Task 2.2: Customer App Launch Intent Routing**
  - **Target File:** [`OnboardingActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/OnboardingActivity.kt)
  - **Details:** Route Card A directly to pure `CustomerHomeActivity` (`extra_pure_search_mode = true`) and Card B with `extra_open_add_store_sheet = true`.
  - **Status:** ✅ Completed

- [x] **Task 2.3: Pure Search Mode Customer Home Screen**
  - **Target File:** [`CustomerHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/CustomerHomeActivity.kt), [`activity_customer_home.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_customer_home.xml)
  - **Details:** Clean hero search bar UI with 2-column minimalist text card grid (`Rice`, `Softdrinks`, `Canned Goods`, `Mineral Water`, `Instant Noodles`, `Coffee`, `Powdered Milk`, `Biscuits`) without forced random item dumping.
  - **Status:** ✅ Completed

- [x] **Task 2.4: Public Product Full-Text Search Database Index**
  - **Target Location:** [`20260924_010000_add_products_public_search_idx.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20260924_010000_add_products_public_search_idx.sql)
  - **Details:** Created GIN index `products_public_search_idx` on `public.products(name)` WHERE `is_public = true` for fast multi-store public item search.
  - **Status:** ✅ Completed

- [x] **Task 2.5: Search-to-Suki Conversion Funnel (`[ 🤝 Request Suki ]`)**
  - **Target File:** [`item_customer_product.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/item_customer_product.xml), [`CustomerHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/CustomerHomeActivity.kt)
  - **Details:** Displayed `Request Suki` button on public product rows for unpartnered stores.
  - **Status:** ✅ Completed

- [x] **Task 2.6: Suki Request RPC Integration**
  - **Target Location:** [`CustomerHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/CustomerHomeActivity.kt)
  - **Details:** Wired `send_suki_request(store_id)` RPC to notify store merchant and update customer state to pending.
  - **Status:** ✅ Completed

---

### 💳 Sprint 3: 100% Dynamic Subscription Engine & Admin Tiering

- [x] **Task 3.1: Database Schema Migration & Dynamic Subscription Tiers Table**
  - **Target Location:** [`20260930_000000_enforce_subscription_rules_and_quotas.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20260930_000000_enforce_subscription_rules_and_quotas.sql)
  - **Details:** Created dynamic `subscription_tiers` table, quota checks in `create_store()`, Role Cap enforcement in `update_store_member_role()`, billing owner re-assignment in `leave_store()`, and automatic database trigger `trigger_sync_user_stores_tier`.
  - **Status:** ✅ Completed

- [x] **Task 3.2: Capacity & Feature Gating Validator (Mobile & Web)**
  - **Target Location:** [`SubscriptionManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionManager.kt), [`StoreActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/StoreActivity.kt), [`ManageStoreActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/ManageStoreActivity.kt), [`ManageMembersActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/ManageMembersActivity.kt)
  - **Details:** Implemented `fetchStoreSubscriptionTier()` to dynamically resolve active store tier & expiration. Added feature gating for Excel/PDF export and price cloning. Enforced staff capacity check on member invites and Role Cap handling on promotions.
  - **Status:** ✅ Completed

- [x] **Task 3.3: Soft Lock UI & Capacity Validator**
  - **Target Location:** [`AddEditItemDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/AddEditItemDialogHelper.kt), [`ReviewImportActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/ReviewImportActivity.kt), [`CreateStoreDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/CreateStoreDialogHelper.kt)
  - **Details:** Enforced soft-lock capacity checks on single item creation, category creation, and bulk draft import. Existing data is preserved unconditionally; creation past tier limit displays standard upgrade dialog without harsh colors or emojis.
  - **Status:** ✅ Completed

- [x] **Task 3.4: Web Portal PayMongo Checkout Engine (Web Dashboard Only)**
  - **Target Location:** Web Frontend ([`SubscriptionCheckout.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/pages/SubscriptionCheckout.jsx), [`SubscriptionCheckout.css`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/styles/SubscriptionCheckout.css)), Supabase Edge Functions (`create-paymongo-checkout`, `paymongo-webhook`), Database Table (`subscription_payments`)
  - **Details:** Built bespoke Neumorphic checkout page for web browser users, supporting GCash, Maya, GrabPay, Cards, and QR Ph with automatic Supabase webhook fulfillment.
  - **Status:** ✅ Completed

- [x] **Task 3.5: Dynamic AI Usage & Internet Search Daily Quota Enforcement**
  - **Target Location:** [`AiParsingDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/AiParsingDialogHelper.kt), [`GeminiParser.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/GeminiParser.kt), [`SubscriptionManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionManager.kt), [`SubscriptionStatusActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionStatusActivity.kt)
  - **Details:** Enforced dynamic daily AI parses, photo scans, and internet search caps loaded in real-time from `subscription_tiers`. Added midnight auto-reset counter and quota-exhausted soft prompts.
  - **Status:** ✅ Completed

- [x] **Task 3.6: Dynamic Subscription Status UI, Live Cards & Paywall Modal**
  - **Target Location:** [`SettingsActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SettingsActivity.kt), [`SubscriptionStatusActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionStatusActivity.kt), [`SubscriptionPaywallDialog.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionPaywallDialog.kt), [`activity_subscription_status.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_subscription_status.xml)
  - **Details:** Subscriptions card in Settings with live active tier badge. Built dynamic plan comparison cards displaying live Supabase pricing, promo badges (`100% OFF`), expiry dates, and usage progress bars.
  - **Status:** ✅ Completed

- [x] **Task 3.7: Web Admin Portal Subscription Plan Manager & Live Quota Editor**
  - **Target Location:** [`AdminDashboard.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/pages/AdminDashboard.jsx), [`SubscriptionManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionManagement.jsx), [`20260925_000000_subscription_tiers_and_admin.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20260925_000000_subscription_tiers_and_admin.sql)
  - **Details:** Built full-featured Web Admin Editor allowing real-time editing of base prices, discount %, trial days, promo text presets, custom button labels (`CLAIM NOW!`), store/staff/item caps, and AI quotas with real-time mobile preview card.
  - **Status:** ✅ Completed

---

### 🎁 Sprint 4: Phase 1 Promotional Claim Engine & UI Streamlining

- [x] **Task 4.1: Central Subscription Configuration & 1-Action Switch Architecture**
  - **Target Location:** [`SubscriptionConfig.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionConfig.kt)
  - **Details:** Declared `BILLING_MODE = BillingMode.PROMO_CLAIM_FREE`, `IS_VIP_VISIBLE = true` (VIP unhidden and enabled), and clean 1-action toggle for future Google Play Billing integration.
  - **Status:** ✅ Completed

- [x] **Task 4.2: Realistic 2.5-Second Claim Flow & Supabase Activation (PRO & VIP)**
  - **Target Location:** [`SubscriptionManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionManager.kt), [`SubscriptionPaywallDialog.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionPaywallDialog.kt), [`SubscriptionPaywallActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionPaywallActivity.kt), [`SubscriptionStatusActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionStatusActivity.kt)
  - **Details:** Replaced web checkout redirect with unified `claimPromotionalTier(context, tierId)` on mobile for **both PRO and VIP** (disconnected VIP redirection to the website PayMongo payment gateway). Added 2.5s realistic loading overlay and synchronized promotional expiry timestamp (`promo_end_at` if in the future, else +30 days) with `subscription_auto_renew = false`.
  - **Status:** ✅ Completed

- [x] **Task 4.3: Custom Presyohan Success Dialog with Dynamic Quotas (PRO & VIP)**
  - **Target Location:** [`SubscriptionSuccessDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionSuccessDialogHelper.kt)
  - **Details:** Built bespoke subscription success dialog (`showTierClaimSuccessDialog`) matching the `dialog_export_complete.xml` template with Presyohan logo, checkmark, Balsamiq Sans title (`"${tier.name} Activated!"`, themed Warm Tangerine for PRO and Market Cyan for VIP), Radio Canada Big dynamic message pulling live quotas, and Market Cyan `[ Done ]` button.
  - **Status:** ✅ Completed

- [x] **Task 4.4: Paywall & Plans Screen UI (Unhide VIP & Enable Pill Tabs)**
  - **Target Location:** [`SubscriptionPaywallDialog.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionPaywallDialog.kt), [`SubscriptionPaywallActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionPaywallActivity.kt), [`activity_subscription_paywall.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_subscription_paywall.xml), [`SubscriptionStatusActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionStatusActivity.kt), [`activity_subscription_status.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_subscription_status.xml)
  - **Details:** Enabled top pill tab container in paywall screen (PRO & VIP tabs), interactive 2-card carousel with scaling & peek, unhid the VIP plan card and VIP feature bullets in Subscriptions & Plans screen, and enabled "UPGRADE TO VIP" buttons.
  - **Status:** ✅ Completed

---

### 🚀 Sprint 5: Production Build, Keystore & Closed Beta Release

- [x] **Task 5.1: Google Play Developer Account Registration & Identity Verification**
  - **Target Location:** Google Play Console (`SpennyWise`, Account ID: `8486090963981976962`)
  - **Details:** Registered developer account, paid $25 fee, linked mobile Android device via Play Console app, submitted government ID for identity verification, configured Public Merchant Profile with 15% reduced fee tier.
  - **Status:** ✅ Completed (Identity Verified on Oct 8, 2026)

- [x] **Task 5.2: Production Signing Keystore Generation (`.keystore`)**
  - **Target Location:** `Presyohan Mobile/release.keystore` & [`build.gradle.kts`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/build.gradle.kts)
  - **Details:** Generated production release keystore (`release.keystore`, alias `presyohan`, valid through 2054) using Java `keytool`, configured Gradle `signingConfigs.release`, and securely stored passwords in `local.properties`.
  - **Status:** ✅ Completed

- [x] **Task 5.3: Signed Production App Bundle Build (`.aab`)**
  - **Target Location:** [`app-release.aab`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/build/outputs/bundle/release/app-release.aab)
  - **Details:** Built and verified signed release bundle (`./gradlew bundleRelease`) with R8 minification, resource shrinking, ProGuard optimization, and lint vital checks (10.6 MB bundle).
  - **Status:** ✅ Completed

- [x] **Task 5.4: Privacy Policy & Public Account Deletion Web Landing Page**
  - **Target Location:** `Presyohan Website/frontend/src/pages/PrivacyPolicyPage.jsx`, `AccountDeletionPage.jsx`
  - **Details:** Built and deployed responsive, bespoke public web pages for Presyohan Privacy Policy (`/privacy`) and Account Deletion (`/delete-account`) compliant with Google Play Data Safety, GDPR, and RA 10173.
  - **Status:** ✅ Completed

- [x] **Task 5.5: Store Listing Graphic Assets & Metadata Copy**
  - **Target Location:** [`Google_Play_Store_Submission_Guide.md`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/tempfiles/Phase%201%20playstore%20readines%20and%20Subscription%20implementation%20plan/Google_Play_Store_Submission_Guide.md)
  - **Details:** Prepared complete store listing metadata copy (Short Description, Full Description, App Content answers, Data Safety form declarations, and test reviewer credentials).
  - **Status:** ✅ Completed

- [x] **Task 5.6: Closed Testing Track & Production Launch**
  - **Target Location:** Google Play Console (`com.presyohan.app`)
  - **Details:** Completed closed testing and launched Presyohan live to **Production** (0 policy tasks).
  - **Status:** ✅ Completed

---

### 🧩 Stage 1 (Next Up): Web Admin & DB 5-Tier Foundation (Editable `max_pos_stores`)

- [x] **Task S1.1: Supabase 5-Tier & Per-Store POS Slot Migration**
  - **Target Location:** [`20261206_000000_add_five_tiers_and_pos_store_slots.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_000000_add_five_tiers_and_pos_store_slots.sql)
  - **Details:** Added `max_pos_stores` on `subscription_tiers`, `is_pos_upgraded` + `pos_upgraded_at` on `stores`, seeded `vip_multi` & `vip_chain`, added live POS slot reconciliation triggers, updated `override_subscription_tier` / `create_store` / `process_subscription_payment_success`, and added `toggle_store_pos_upgrade` & `get_owner_pos_slot_summary` RPCs.
  - **Status:** ✅ Implemented *(Run SQL in Supabase SQL Editor)*

- [x] **Task S1.2: Web Admin 5-Tier Editor & Override Modal Update**
  - **Target Location:** [`SubscriptionManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionManagement.jsx), [`SubscriptionOverrideModal.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionOverrideModal.jsx), [`UserManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/UserManagement.jsx), [`AnalyticsOverview.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/AnalyticsOverview.jsx)
  - **Details:** Added all 5 tiers (`free`, `pro`, `vip`, `vip_multi`, `vip_chain`), dynamic `max_pos_stores` number editor + quick presets (0, 1, 3, 5, 10, Unlimited), 5-tier mobile live preview, 5-tier override modal, POS slot badges, and 4-tier MRR calc. Verified via Vite production build (0 errors).
  - **Status:** ✅ Completed

- [x] **Task S1.3: Mobile 5-Tier Reader & Stage 1 Build Verification**
  - **Target Location:** [`SubscriptionManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionManager.kt) + 12 Kotlin tier consumers
  - **Details:** Added `TIER_VIP_MULTI`, `TIER_VIP_CHAIN`, `maxPosStores`, `isVipTier()`, `fetchOwnerPosSlotSummary()`, `toggleStorePosUpgrade()`, and updated all VIP checks across UI/helpers. Verified via forced `:app:compileDebugKotlin --rerun` (`BUILD SUCCESSFUL`, 0 errors).
  - **Status:** ✅ Completed *(Ready for live Admin → Mobile QA check)*

> **Stage 2 (After Stage 1 QA Passes):** Complete and carefully test the full POS System in [`Phase_2_Execution_Progress_Tracker.md`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/tempfiles/Phase%202%20plan%20The%20POS%20system/Phase_2_Execution_Progress_Tracker.md) using Free/Admin Overrides. *(Optional parallel prep: bind GoTyme SWIFT + W-8BEN in Play Console during Stages 1–2.)*

---

### 💳 Stage 3 (Sprint 6 — After Phase 2 POS QA): Direct Google Play Billing Monetization

- [ ] **Task 6.1: Play Console Payout (GoTyme SWIFT), W-8BEN & 4 Subscription SKUs**
  - **Target Location:** Google Play Console (`SpennyWise`)
  - **Details:** Verify GoTyme Bank (`GOTYPHM2XXX`, everyday account) + W-8BEN + 15% fee tier; create `presyohan_pro`, `presyohan_vip`, `presyohan_vip_multi` (uses Admin `max_pos_stores`), and `presyohan_vip_chain` (Monthly + Yearly base plans & offers); add License Testers.
  - **Status:** 📋 After Phase 2 POS

- [ ] **Task 6.2: Supabase Billing Migration (Play Fields, Sync RPC & RLS Lock)**
  - **Target Location:** `supabase/migrations/` (new migration)
  - **Details:** Add `subscription_source`, `subscription_status`, Play IDs/tokens, `sync_google_play_subscription()` RPC (protects `admin_override`), and block direct client tier writes.
  - **Status:** 📋 After Phase 2 POS

- [ ] **Task 6.3: Supabase Edge Functions (Verify, RTDN Webhook & Auto-Price Sync)**
  - **Target Location:** `supabase/functions/verify-google-play-subscription/`, `google-play-rtdn-webhook/`, `sync-play-store-pricing/`
  - **Details:** Verify purchases via Android Publisher API v3 + acknowledge within 3 days; handle Google Cloud Pub/Sub RTDN events; push Web Admin price edits straight to Google Play via API.
  - **Status:** 📋 After Phase 2 POS

- [ ] **Task 6.4: Android Google Play Billing (`billing-ktx:9.0.0`) & Paywall Cutover**
  - **Target Location:** `build.gradle.kts`, `GooglePlayBillingManager.kt`, `SubscriptionConfig.kt`, `SubscriptionPaywallActivity.kt`, `SubscriptionPaywallDialog.kt`, `SubscriptionStatusActivity.kt`
  - **Details:** Add Billing 9.0+ for all 4 paid SKUs (including `[ Upgrade Store ]` VIP tiers), display live Play prices + Monthly/Yearly toggle, remove `openWebCheckout()` fallback, add Restore Purchases, and route Google Play Cancel to Play Store Subscriptions.
  - **Status:** 📋 After Phase 2 POS

- [ ] **Task 6.5: Web Admin Billing Sync (Auto-Price Sync & Override Protection)**
  - **Target Location:** [`SubscriptionManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionManagement.jsx), [`SubscriptionOverrideModal.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionOverrideModal.jsx)
  - **Details:** Wire Play SKU/Offer mapping + trigger `sync-play-store-pricing` on price save, and tag manual grants as `subscription_source = 'admin_override'`.
  - **Status:** 📋 After Phase 2 POS

- [ ] **Task 6.6: License Tester QA (Internal Track) & Production Rollout**
  - **Target Location:** Google Play Console Internal Testing → Production
  - **Details:** Test purchase, 5-min renewal, Play cancel, tier upgrades (`pro → vip → vip_multi → vip_chain`), Admin→Play price sync, reinstall restore, and Admin Override safety before Production rollout.
  - **Status:** 📋 After Phase 2 POS

---

## 📜 Execution & Completion Log

| Date & Time | Task ID | Description | Changed Files | Status | Verified By |
| :--- | :---: | :--- | :--- | :---: | :--- |
| 2026-09-24 15:26 | **Task 1.1** | Added `android.permission.CAMERA` and camera hardware feature to Manifest | `AndroidManifest.xml` | ✅ Completed | Gradle Build |
| 2026-09-24 16:05 | **Task 1.2** | Implemented In-App & Web Account Deletion UI with RPC status validation & error checking | `AccountSecurityActivity.kt`, `activity_account_security.xml` | ✅ Completed | Code & UI Audit |
| 2026-09-24 16:04 | **Task 1.3** | Hardened `delete_user_account()` RPC with cascading cleanup across notifications, suki, ratings & stores | `20260924_000000_add_delete_user_account_rpc.sql` | ✅ Completed | SQL Schema Audit |
| 2026-09-24 15:29 | **Task 1.4** | Enabled R8 Shrinking, Minification & ProGuard Rules | `build.gradle.kts`, `proguard-rules.pro` | ✅ Completed | Gradle Build |
| 2026-09-24 16:09 | **Task 1.5** | Added Release Keystore signingConfigs block and BuildConfig secrets injection | `build.gradle.kts` | ✅ Completed | Gradle Build |
| 2026-09-24 17:00 | **Task 2.1** | Redesigned Onboarding Step 2 Card A ("Direct Price Search") and Card B ("Become a Suki") | `activity_onboarding.xml`, `OnboardingActivity.kt` | ✅ Completed | Code & Layout Audit |
| 2026-09-24 17:02 | **Task 2.2** | Implemented Intent Routing (`extra_pure_search_mode` & `extra_open_add_store_sheet`) | `OnboardingActivity.kt` | ✅ Completed | Code Audit |
| 2026-09-24 17:05 | **Task 2.3** | Built 2-Column Minimalist Quick Search Text Card Grid (8 items) & Search Integration | `activity_customer_home.xml`, `CustomerHomeActivity.kt` | ✅ Completed | Code & Layout Audit |
| 2026-09-24 17:06 | **Task 2.4** | Created SQL Migration for `products_public_search_idx` GIN index on public products | `20260924_010000_add_products_public_search_idx.sql` | ✅ Completed | SQL Schema Audit |
| 2026-09-24 17:07 | **Task 2.5** | Added `btnRequestSuki` UI component to customer product list items for unpartnered stores | `item_customer_product.xml`, `CustomerHomeActivity.kt` | ✅ Completed | Code & Layout Audit |
| 2026-09-24 17:08 | **Task 2.6** | Wired Supabase RPC `send_suki_request(store_id)` for search-to-suki conversion | `CustomerHomeActivity.kt` | ✅ Completed | Code Audit |
| 2026-09-25 19:05 | **Task 3.6** | Implemented Subscriptions Settings Card and SubscriptionStatusActivity UI screen with plan comparison cards, live capacity progress bars & paywall upgrade modals | `activity_settings.xml`, `SettingsActivity.kt`, `SubscriptionManager.kt`, `SubscriptionStatusActivity.kt`, `activity_subscription_status.xml` | ✅ Completed | Gradle Build & Code Audit |
| 2026-09-25 21:54 | **Task 3.7** | Built Web Admin Portal Subscription Plan Manager & Manual Overrides | `AdminDashboard.jsx`, `SubscriptionManagement.jsx`, `20260925_000000_subscription_tiers_and_admin.sql` | ✅ Completed | Vite Production Build |
| 2026-09-30 21:40 | **Task 3.1** | Implemented Database Tier Quota & Role Cap Migration (create_store quota, update_store_member_role role cap, leave_store billing transfer & sync trigger) | `20260930_000000_enforce_subscription_rules_and_quotas.sql` | ✅ Completed | SQL Schema Audit |
| 2026-09-30 21:45 | **Task 3.2** | Implemented dynamic store tier resolution (`fetchStoreSubscriptionTier`), feature gating (clone, export) and staff limit checks | `SubscriptionManager.kt`, `StoreActivity.kt`, `ManageStoreActivity.kt`, `ManageMembersActivity.kt` | ✅ Completed | Gradle Compile Build (0 errors) |
| 2026-09-30 21:45 | **Task 3.3** | Implemented soft-lock capacity enforcement across item/category creation and bulk import with clean reusable dialogs | `AddEditItemDialogHelper.kt`, `ReviewImportActivity.kt`, `CreateStoreDialogHelper.kt` | ✅ Completed | Gradle Compile Build (0 errors) |
| 2026-09-30 22:50 | **Task 3.2** | Implemented Store Publishing Gating (`allowCustomerPairing`), auto-private store mode on owner downgrade, and updated Publish Store confirmation copy | `ManageStoreActivity.kt`, `SubscriptionManager.kt`, `20260930_000000_enforce_subscription_rules_and_quotas.sql` | ✅ Completed | Gradle AssembleDebug (0 errors) |
| 2026-10-04 00:30 | **Task 3.4** | Built bespoke Neumorphic Web Checkout UI (`SubscriptionCheckout.jsx`), PayMongo API & Webhook Edge Functions, `subscription_payments` DB migration, and Android App deep-link routing | `SubscriptionCheckout.jsx`, `SubscriptionCheckout.css`, `paymongoService.js`, `20261004_000000_subscription_payments_and_paymongo.sql`, `SubscriptionManager.kt`, `SubscriptionPaywallDialog.kt`, `AndroidManifest.xml` | ✅ Completed | Vite Build & Gradle Compile (0 errors) |
| 2026-10-08 01:27 | **Task 5.1** | Google Play Developer Account Registered, $25 fee paid, Merchant profile configured, and Identity Verified by Google Play team | Google Play Console (`8486090963981976962`) | ✅ Completed | Google Play Console Email Confirmation |
| 2026-10-08 14:51 | **Sprint 4** | Implemented 1-Action Switch Architecture (`SubscriptionConfig.kt`), 2.5s Claim Flow & Supabase Activation (`claimPromotionalProTier`), Custom Success Dialog with Dynamic Live Quotas (`SubscriptionSuccessDialogHelper.kt`), and Clean Single-Card Paywall UI | `SubscriptionConfig.kt`, `SubscriptionSuccessDialogHelper.kt`, `SubscriptionManager.kt`, `SubscriptionPaywallDialog.kt`, `SubscriptionPaywallActivity.kt`, `activity_subscription_paywall.xml`, `SubscriptionStatusActivity.kt` | ✅ Completed | Gradle AssembleDebug (0 errors) |
| 2026-10-08 15:14 | **Task 5.2** | Generated production release keystore (`release.keystore`, alias `presyohan`, 28-year validity) and configured Gradle signing | `release.keystore`, `local.properties`, `build.gradle.kts` | ✅ Completed | Keytool & Gradle Validation |
| 2026-10-08 15:16 | **Task 5.4** | Created and deployed bespoke Privacy Policy (`/privacy`) and Account Deletion (`/delete-account`) landing pages | `PrivacyPolicyPage.jsx`, `PrivacyPolicy.css`, `main.jsx`, `Footer.jsx` | ✅ Completed | Vite Production Build (0 errors) |
| 2026-10-08 15:18 | **Task 5.5** | Formatted complete Google Play Store listing metadata, Data Safety responses, and submission guide | `Google_Play_Store_Submission_Guide.md` | ✅ Completed | Documentation Audit |
| 2026-10-08 15:37 | **Task 5.3** | Built production-ready, R8-minified, resource-shrunk signed Android App Bundle (`app-release.aab`, 10.6 MB) | `app-release.aab`, `proguard-rules.pro`, `item_store.xml` | ✅ Completed | `./gradlew bundleRelease` (Exit Code 0) |
| 2026-12-03 21:00 | **Task 4.2 / 4.3** | Disconnected VIP plan redirection to website payment gateway (`/checkout`) and unified VIP to use the exact same in-app 2.5s promotional claim flow & success dialog as PRO (`claimPromotionalTier`, `showTierClaimSuccessDialog`) | `SubscriptionManager.kt`, `SubscriptionSuccessDialogHelper.kt`, `SubscriptionPaywallDialog.kt`, `SubscriptionPaywallActivity.kt`, `Phase_1_Implementation_Plan.md`, `Phase_1_Execution_Progress_Tracker.md` | ✅ Completed | `:app:compileDebugKotlin` (BUILD SUCCESSFUL, 0 errors) |
| 2026-12-05 22:08 | **Sprint 5 / 6 Plan** | Marked Production launch complete, added Sprint 6 Direct Google Play Billing (GoTyme SWIFT, Billing 9.0+, Supabase RTDN), added Admin→Play Auto-Price Sync (`sync-play-store-pricing`), and aligned all 4 paid SKUs (`pro`, `vip`, `vip_multi`, `vip_chain`) with Phase 2 POS | `Phase_1_Implementation_Plan.md`, `Phase_1_Execution_Progress_Tracker.md` | ✅ Completed | Plan Audit (No Code Changes) |
| 2026-12-06 11:48 | **Master Sequence** | Locked 3-Stage execution order (Stage 1: Web Admin + DB 5-Tier with editable `max_pos_stores` & `is_pos_upgraded` → Stage 2: Full Phase 2 POS Build & QA → Stage 3: Google Play Billing Cutover) across Phase 1 & Phase 2 docs | `Phase_1_Implementation_Plan.md`, `Phase_1_Execution_Progress_Tracker.md`, `Phase_2_Premium_Store_POS_Implementation_Plan.md`, `Phase_2_Execution_Progress_Tracker.md` | ✅ Completed | Plan Sync (No Code Changes) |
| 2026-12-06 12:34 | **Stage 1 (S1.1–S1.3)** | Implemented 5-tier VIP architecture (`free`, `pro`, `vip`, `vip_multi`, `vip_chain`), editable `max_pos_stores`, per-store `is_pos_upgraded` RPCs/triggers, Web Admin 5-tier editor/preview/override modal, and full Mobile 5-tier Kotlin support | `20261206_000000_add_five_tiers_and_pos_store_slots.sql`, `SubscriptionManagement.jsx`, `SubscriptionOverrideModal.jsx`, `UserManagement.jsx`, `AnalyticsOverview.jsx`, `SubscriptionManager.kt` (+12 Kotlin files) | ✅ Completed | Vite Build (`3.38s`) & `:app:compileDebugKotlin --rerun` (`BUILD SUCCESSFUL`) |

---

## 💡 How We Will Use This Tracker

1. **Before Starting a Task:** We will mark the task as `🟡 In Progress`.
2. **After Implementation:** We will test and verify the changes with `./gradlew assembleDebug` or Supabase tests.
3. **Upon Completion:** We will check `[x]` the box, update the summary table, and append a formal log entry in the **Execution & Completion Log** table above!
