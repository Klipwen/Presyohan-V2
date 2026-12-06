# Phase 2 Execution Roadmap & Progress Checklist

**Project:** Presyohan Mobile & Supabase Backend  
**File Location:** `tempfiles/Phase 2 plan The POS system/Phase_2_Execution_Progress_Tracker.md`  
**Last Updated:** December 6, 2026  
**Status:** In Progress 🟡 | Sequence: **Stage 1 (Admin 5-Tier)** → **Stage 2 (POS Build & QA)** → **Stage 3 (Google Play Billing)**  

---

## Overall Progress Summary

| Phase / Sprint | Total Tasks | Completed | Status |
| :--- | :---: | :---: | :---: |
| **Sprint 1: Architecture, Upgraded Store Gateway & Initial POS Screen** | 6 | 6 | Completed |
| **Stage 1 (Sprint 2A): Web Admin 5-Tier Editor & Dynamic `max_pos_stores`** | 3 | 3 | Completed |
| **Sprint 2B: Supabase POS Database Schema (Orders, Stock, Lista)** | 4 | 4 | Implemented (Run SQL) |
| **Sprint 3: POS Data Models, Repository & Weak-Signal Sync** | 4 | 4 | Completed |
| **Sprint 4: Counter POS Checkout & Real-Time Stock Engine** | 4 | 4 | Completed |
| **Sprint 5: Lista Financial Ledger & VIP Modules (Utang, Expenses, Staff)**| 6 | 6 | Completed |
| **Sprint 6: Multi-Store Slot Picker, Gating & Full POS QA Sign-Off** | 4 | 2 | Ready for QA |
| **Stage 3: Google Play Billing Cutover (Tracked in Phase 1 Sprint 6)** | — | — | After POS QA |
| **Total** | **31** | **29** | **94% Completed (Ready for Stage 2 QA)** |

---

## Detailed Sprint Checklist

### Sprint 1: Architecture, Upgraded Store Gateway & Initial POS Screen (Initial Setup)

- [x] **Task 1.1: Store Details [Upgrade Store] Button**
  - **Target Files:** [`dialog_owner_menu.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_owner_menu.xml), [`bg_button_upgrade_store.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/drawable/bg_button_upgrade_store.xml)
  - **Details:** Created pill button with soft warm peach background (`#FFF8EC`), subtle orange stroke (`#FFD180`), and orange text placed right above the `[ DONE ]` button, matching user design screenshot.
  - **Status:** ✅ Completed

- [x] **Task 1.2: Store Settings [Upgrade Store] Button**
  - **Target File:** [`activity_manage_store.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_manage_store.xml)
  - **Details:** Added `btnUpgradeStoreSettings` in Store Settings, visible strictly for confirmed store owners (`currentUserRole == "owner"`).
  - **Status:** ✅ Completed

- [x] **Task 1.3: Gateway Routing in HomeActivity & ManageStoreActivity**
  - **Target Files:** [`HomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/HomeActivity.kt), [`ManageStoreActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/ManageStoreActivity.kt)
  - **Details:** Bound click listeners on both Upgrade Store buttons to pass `storeId`, `storeName`, `branchName`, and launch `PosHomeActivity`.
  - **Status:** ✅ Completed

- [x] **Task 1.4: Initial PosHomeActivity & Layout Implementation**
  - **Target Files:** [`PosHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeActivity.kt), [`activity_pos_home.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_pos_home.xml)
  - **Details:** Built POS Home screen featuring top header bar, Sales Hero Card (`₱ 10,234.00` today's sales metric), Store Products quick card, Pending Orders queue (`ORD-2026-089` and `ORD-2026-090`), and docked 5-tab bottom navigation (`navicon_home`, `navicon_items`, `navicon_lista`, `navicon_transactions`, `navicon_settings`).
  - **Status:** ✅ Completed

- [x] **Task 1.5: Temporary Testing Button & Navigation Flow**
  - **Target Files:** [`PosHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeActivity.kt), [`activity_pos_home.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/activity_pos_home.xml)
  - **Details:** Added top `< Stores` button redirecting back to `StoreActivity`, and added temporary `[ Standard View ]` badge button that smoothly jumps back to `HomeActivity.kt` for seamless development testing.
  - **Status:** ✅ Completed

- [x] **Task 1.6: AndroidManifest Registration & Build Verification**
  - **Target File:** [`AndroidManifest.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/AndroidManifest.xml)
  - **Details:** Registered `PosHomeActivity` in manifest and validated compilation via `./gradlew compileDebugKotlin` with 0 errors (`BUILD SUCCESSFUL`).
  - **Status:** ✅ Completed

---

### Stage 1 (Sprint 2A): Web Admin 5-Tier & Editable `max_pos_stores`

- [x] **Task 2A.1: Supabase 5-Tier & Per-Store Upgrade Slot Migration**
  - **Target Location:** [`20261206_000000_add_five_tiers_and_pos_store_slots.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_000000_add_five_tiers_and_pos_store_slots.sql)
  - **Details:** Added `max_pos_stores` on `subscription_tiers`, `is_pos_upgraded` + `pos_upgraded_at` on `stores`, seeded `vip_multi` & `vip_chain`, added live slot reconciliation triggers & `toggle_store_pos_upgrade` / `get_owner_pos_slot_summary` RPCs.
  - **Status:** ✅ Implemented *(Run SQL in Supabase SQL Editor)*

- [x] **Task 2A.2: Web Admin 5-Tier Editor & Override Modal (`max_pos_stores`)**
  - **Target Location:** [`SubscriptionManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionManagement.jsx), [`SubscriptionOverrideModal.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/SubscriptionOverrideModal.jsx), [`UserManagement.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/UserManagement.jsx), [`AnalyticsOverview.jsx`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Website/frontend/src/components/admin/AnalyticsOverview.jsx)
  - **Details:** All 5 tiers live in Web Admin with editable `max_pos_stores` number input + quick presets (0, 1, 3, 5, 10, Unlimited), 5-tier mobile preview, and 5-tier override modal. Verified via `npm run build` (0 errors).
  - **Status:** ✅ Completed

- [x] **Task 2A.3: Mobile 5-Tier Reader & Build Verification**
  - **Target Location:** [`SubscriptionManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/SubscriptionManager.kt) + 12 Kotlin tier consumers
  - **Details:** Added `TIER_VIP_MULTI`, `TIER_VIP_CHAIN`, live `maxPosStores`, and POS slot RPC helpers; updated all VIP checks across Mobile. Verified via `:app:compileDebugKotlin --rerun` (`BUILD SUCCESSFUL`, 0 errors).
  - **Status:** ✅ Completed *(Ready for live Admin → Mobile QA check)*

---

### Stage 2 (Sprint 2B): Supabase POS Database Schema

- [x] **Task 2.1: POS Orders & Order Items Tables Migration**
  - **Target Location:** [`20261206_010000_create_pos_system_tables_and_rpcs.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_010000_create_pos_system_tables_and_rpcs.sql)
  - **Details:** Created `pos_orders` and `pos_order_items` with concurrency-safe `ORD-YYYY-NNN` numbering, `client_order_uuid` idempotency, status indexing (`pending`, `completed`, `cancelled`), and atomic RPCs (`create_pending_pos_order`, `delete_pending_pos_order`, `complete_pos_order`, `void_pos_order`, `get_pos_orders_with_items`).
  - **Status:** Implemented *(Run SQL in Supabase SQL Editor)*

- [x] **Task 2.2: Product Inventory Table Alterations**
  - **Target Location:** [`20261206_010000_create_pos_system_tables_and_rpcs.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_010000_create_pos_system_tables_and_rpcs.sql)
  - **Details:** Altered `public.products` to add `stock_quantity` (default 0), `stock_max` (default 100), `low_stock_threshold` (default 10), and `barcode` (indexed), plus `get_pos_store_products` and `update_product_stock` RPCs.
  - **Status:** Implemented *(Run SQL in Supabase SQL Editor)*

- [x] **Task 2.3: Lista Utang Ledger Database Table**
  - **Target Location:** [`20261206_010000_create_pos_system_tables_and_rpcs.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_010000_create_pos_system_tables_and_rpcs.sql)
  - **Details:** Created `lista_utang` and `lista_utang_payments` with atomic `add_manual_utang` and `settle_utang_payment` RPCs.
  - **Status:** Implemented *(Run SQL in Supabase SQL Editor)*

- [x] **Task 2.4: Store Expenses Table for Net Profit Calculation**
  - **Target Location:** [`20261206_010000_create_pos_system_tables_and_rpcs.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_010000_create_pos_system_tables_and_rpcs.sql)
  - **Details:** Created `lista_expenses` with strict Owner/Manager-only RLS and `add_store_expense`, `delete_store_expense`, and role-aware `get_pos_dashboard_summary` RPCs.
  - **Status:** Implemented *(Run SQL in Supabase SQL Editor)*

---

### Sprint 3: POS Data Models, Repository & Weak-Signal Sync

- [x] **Task 3.1: Kotlin Data Models**
  - **Target File:** [`PosModels.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosModels.kt)
  - **Details:** Consolidated all POS data models into a single source of truth (`PosProductItem`, `PosCartLine`, `PosOrderRecord`, `PosOrderItemRecord`, `PendingOfflineOrder`, `PosCompletedReceipt`, `PosUtangItem`, `PosUtangPaymentRecord`, `PosExpenseItem`, `PosTransactionItem`, `PosDashboardSummary`, `PosSukiOption`) and removed adapter duplicates.
  - **Status:** Completed

- [x] **Task 3.2: POS Repository Layer**
  - **Target File:** [`PosRepository.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosRepository.kt), [`PosCartManager.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosCartManager.kt)
  - **Details:** Built unified repository covering inventory, stock restock, pending queue, atomic checkout, voiding, dashboard summary, Utang ledger, connected Sukis, and store expenses, plus shared persistent cart manager.
  - **Status:** Completed

- [x] **Task 3.3: Weak-Signal Resilient Optimistic Sync**
  - **Target File:** [`PosOfflineQueue.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosOfflineQueue.kt), [`PosRepository.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosRepository.kt), [`PosHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeActivity.kt)
  - **Details:** Local offline checkout fallback keyed by `clientOrderUuid` for idempotent server retries, with orange `"Sync Pending - Tap to Retry"` badge in Transactions, home sync banner, and automatic resume sync.
  - **Status:** Completed

- [x] **Task 3.4: Modular Single-Activity + Fragments Architecture**
  - **Target Files:** [`layout_pos_bottom_nav.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/layout_pos_bottom_nav.xml), [`PosHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeActivity.kt), [`PosHomeFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeFragment.kt), [`PosItemsFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosItemsFragment.kt), [`item_pos_product.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/item_pos_product.xml), [`PosItemsAdapter.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosItemsAdapter.kt)
  - **Details:** Extracted bottom navigation into standalone `layout_pos_bottom_nav.xml` (reusable with 0 copy-pasting), refactored host shell to swap lightweight fragments, and implemented the Items tab with categories, stock progress bar, and user's custom `+ [Basket]` button.
  - **Status:** ✅ Completed

---

### Sprint 4: Counter POS Checkout & Real-Time Stock Engine

- [x] **Task 4.1: Cash, Utang & GCash Checkout Dialog**
  - **Target Files:** [`dialog_pos_checkout.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_checkout.xml), [`PosCheckoutDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosCheckoutDialogHelper.kt)
  - **Details:** Live editable line items, instant cash change calculator with dynamic quick-bill chips, connected Suki picker for Utang, and GCash reference tracking.
  - **Status:** Completed

- [x] **Task 4.2: Hold / Park Orders (Pending Orders Queue Persistence)**
  - **Target Files:** [`PosHomeFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeFragment.kt), [`PosItemsFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosItemsFragment.kt), [`PosPendingOrdersAdapter.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosPendingOrdersAdapter.kt), [`item_pos_pending_order.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/item_pos_pending_order.xml)
  - **Details:** Docked active basket bar (`Hold` / `Checkout`), live pending queue RecyclerView with real Checkout and Delete actions, and barcode scanning via `CustomScannerActivity`.
  - **Status:** Completed

- [x] **Task 4.3: Real-Time Stock Auto-Deduction Engine**
  - **Target File:** `complete_pos_order` & `void_pos_order` RPCs in [`20261206_010000_create_pos_system_tables_and_rpcs.sql`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/supabase/migrations/20261206_010000_create_pos_system_tables_and_rpcs.sql)
  - **Details:** Atomically deducts `products.stock_quantity` on checkout and restores stock if an owner/manager voids the order.
  - **Status:** Completed

- [x] **Task 4.4: Shareable Digital E-Receipt Generation**
  - **Target Files:** [`dialog_digital_receipt.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_digital_receipt.xml), [`PosCheckoutDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosCheckoutDialogHelper.kt)
  - **Details:** Dynamically renders itemized line items, cashier/customer/GCash reference metadata, offline sync notice, Void action (owner/manager), and formatted Android share text.
  - **Status:** Completed

---

### Sprint 5: Lista Financial Ledger & VIP Modules (Utang, Expenses, Staff)

- [x] **Task 5.1: Utang (Credit) Checkout Flow**
  - **Target File:** [`dialog_pos_checkout.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_checkout.xml), [`PosCheckoutDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosCheckoutDialogHelper.kt)
  - **Details:** Enabled live connected Suki chips and manual customer entry on `[ Utang (Suki) ]` checkout, auto-creating `lista_utang` records in Supabase.
  - **Status:** Completed

- [x] **Task 5.2: Lista Utang Ledger Tab & Payment Settlement**
  - **Target Files:** [`fragment_pos_lista.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/fragment_pos_lista.xml), [`PosListaFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosListaFragment.kt), [`PosListaAdapter.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosListaAdapter.kt), [`dialog_pos_add_utang.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_add_utang.xml), [`dialog_pos_settle_utang.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_settle_utang.xml)
  - **Details:** Live collectibles totals, search filter, manual Utang entry, and partial/full payment settlement with payment history.
  - **Status:** Completed

- [x] **Task 5.3: Store Expenses Log & Net Profit Formula**
  - **Target Files:** [`dialog_pos_add_expense.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_add_expense.xml), [`PosListaFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosListaFragment.kt), [`PosHomeFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeFragment.kt)
  - **Details:** Category-tagged expense entry and deletion, today/month expense totals, and live Today's Net Profit display (`Gross Sales - Expenses`).
  - **Status:** Completed

- [x] **Task 5.4: Hourly Sales Trend Sparkline & Top-Selling Items**
  - **Target File:** [`PosHomeFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeFragment.kt), [`fragment_pos_home.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/fragment_pos_home.xml)
  - **Details:** Rendered live hourly sales velocity bar chart and top 5 selling products card powered by `get_pos_dashboard_summary`.
  - **Status:** Completed

- [x] **Task 5.5: Staff Role Permissions (Hide Profits/Expenses from Cashier)**
  - **Target File:** [`PosHomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeActivity.kt), [`PosHomeFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosHomeFragment.kt), [`PosListaFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosListaFragment.kt), [`PosTransactionsFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosTransactionsFragment.kt) + DB RLS
  - **Details:** Server-side RLS and RPC masking plus client-side UI hiding prevent `employee` (cashier) accounts from viewing Net Profit, Store Expenses, Export/Void controls, or Store Settings.
  - **Status:** Completed

- [x] **Task 5.6: Export Transactions to PDF & Excel**
  - **Target File:** [`PosExportHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosExportHelper.kt), [`PosTransactionsFragment.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosTransactionsFragment.kt)
  - **Details:** Generates FastExcel `.xlsx` (Summary + Transactions sheets) and Android `PdfDocument` `.pdf` sales reports saved to Downloads with share sheet support.
  - **Status:** Completed

---

### Sprint 6: VIP Upgrade Flow, Multi-Store Gating & Release Verification

- [x] **Task 6.1: Connect [Upgrade Store] to Dynamic VIP Paywall Sheet**
  - **Target Files:** [`PosUpgradeStoreDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosUpgradeStoreDialogHelper.kt), [`dialog_pos_upgrade_slots.xml`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/res/layout/dialog_pos_upgrade_slots.xml), [`HomeActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/HomeActivity.kt), [`ManageStoreActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/ManageStoreActivity.kt)
  - **Details:** Displays live VIP Single / VIP Multi / VIP Chain plans and Admin-configured `max_pos_stores` limits when tapping `[ Upgrade Store ]` on non-VIP plans.
  - **Status:** Completed

- [x] **Task 6.2: Multi-Store VIP Slot Picker & Dynamic Entitlement Verification**
  - **Target File:** [`PosUpgradeStoreDialogHelper.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/PosUpgradeStoreDialogHelper.kt), [`StoreActivity.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/StoreActivity.kt), [`StoreAdapter.kt`](file:///c:/Users/Gee%20Caliph/Desktop/Programming/System/Presyohan/Presyohan-V2/Presyohan%20Mobile/app/src/main/java/com/presyohan/app/adapter/StoreAdapter.kt)
  - **Details:** Enforces dynamic Admin `max_pos_stores` slots via `toggle_store_pos_upgrade`, lets owners activate or swap POS stores, and auto-routes upgraded stores directly to `PosHomeActivity` from `StoreActivity`.
  - **Status:** Completed

- [ ] **Task 6.3: Clean Up Temporary Testing Buttons**
  - **Target File:** `activity_pos_home.xml`
  - **Details:** Keep `[ Standard View ]` switch available during Stage 2 QA; remove or finalize once QA sign-off is complete.
  - **Status:** Pending QA Sign-Off

- [ ] **Task 6.4: Stage 2 Full POS QA Testing & Sign-Off (Before Stage 3 Billing)**
  - **Details:** Run `20261206_010000_create_pos_system_tables_and_rpcs.sql` in Supabase and test checkout, stock auto-deduct, offline retry, Utang settlement, expenses/Net Profit, cashier role hiding, voiding, Excel/PDF export, and dynamic VIP slot limits before moving to Stage 3 (Google Play Billing).
  - **Status:** Ready for QA

---

## Log of Completed Changes

| Date | Sprint | Task | Description |
| :--- | :---: | :---: | :--- |
| **Nov 20, 2026** | Sprint 1 | Task 1.1 | Added `[ Upgrade Store ]` pill button in `dialog_owner_menu.xml` with `bg_button_upgrade_store.xml`. |
| **Nov 20, 2026** | Sprint 1 | Task 1.2 | Added `btnUpgradeStoreSettings` in `activity_manage_store.xml` (restricted to store owners). |
| **Nov 20, 2026** | Sprint 1 | Task 1.3 | Bound Upgrade Store button in `HomeActivity.kt` and `ManageStoreActivity.kt` to route to `PosHomeActivity`. |
| **Nov 20, 2026** | Sprint 1 | Task 1.4 | Implemented `PosHomeActivity.kt` and `activity_pos_home.xml` with sales hero card, pending orders, and 5-tab bottom navigation (`navicon_*.png`). |
| **Nov 20, 2026** | Sprint 1 | Task 1.5 | Implemented `< Stores` back navigation and temporary `[ Standard View ]` test switcher. |
| **Nov 20, 2026** | Sprint 1 | Task 1.6 | Registered `PosHomeActivity` in `AndroidManifest.xml` and validated compilation via `./gradlew compileDebugKotlin` (BUILD SUCCESSFUL). |
| **Nov 22, 2026** | Sprint 3 | Task 3.4 | Modularized bottom nav into `layout_pos_bottom_nav.xml`, built `PosHomeFragment`, `PosItemsFragment`, `PosItemsAdapter`, and pixel-perfect item card `item_pos_product.xml` with custom `+ [Basket]` button and stock progress bar. |
| **Dec 6, 2026** | Plan Sync | Stage 1–3 | Added 3-Stage execution sequence (Stage 1: Web Admin 5-Tier + editable `max_pos_stores` & `is_pos_upgraded` → Stage 2: Full POS Build & QA → Stage 3: Google Play Billing Cutover) and review checkpoints across Phase 1 & Phase 2 docs. |
| **Dec 6, 2026** | Stage 1 | 2A.1–2A.3 | Implemented Stage 1 across DB (`20261206_000000_add_five_tiers_and_pos_store_slots.sql`), Web Admin (5-tier editor, editable `max_pos_stores` + presets, 5-tier override modal, user/analytics VIP support), and Android Mobile (`SubscriptionManager.kt` + 12 files). Verified via Vite Build & `:app:compileDebugKotlin --rerun`. |
| **Dec 6, 2026** | Stage 2 | 2B–6.2 | Implemented complete Stage 2 POS backend migration (`20261206_010000_create_pos_system_tables_and_rpcs.sql`) and full Android POS layer (`PosModels`, `PosCartManager`, `PosOfflineQueue`, `PosRepository`, `PosPendingOrdersAdapter`, `PosExportHelper`, `PosUpgradeStoreDialogHelper`, live Home/Items/Lista/Transactions fragments, checkout/receipt/utang/expense/slot-picker dialogs, and `StoreActivity` auto-routing). Verified via `:app:compileDebugKotlin` (`BUILD SUCCESSFUL`, 0 errors, 0 POS warnings). |
