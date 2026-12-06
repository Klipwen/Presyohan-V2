# Phase 2: Upgraded Store POS, Inventory, Lista Ledger & 3-Tier VIP Architecture

**Project:** Presyohan Mobile & Supabase Backend  
**Document Location:** `tempfiles/Phase 2 plan The POS system/Phase_2_Premium_Store_POS_Implementation_Plan.md`  
**Last Updated:** December 6, 2026  
**Status:** Approved Master Implementation Blueprint (Synced with 3-Stage Build Order)  

> **Master Build & Review Order:**  
> 1. **Stage 1:** Update Web Admin + DB for all 5 Tiers with **Admin-editable `max_pos_stores`** (not locked to 3!) + per-store `is_pos_upgraded` slots → **Test & Review**  
> 2. **Stage 2:** Implement & carefully test the full **POS System** sprint-by-sprint (using Free/Admin Overrides — zero real billing risk) → **Test & Review**  
> 3. **Stage 3:** Connect **Google Play Billing** (GoTyme SWIFT, Billing 9.0, Webhooks, Admin→Play Auto-Price Sync) → **License Tester QA & Ship**  
> *(Parallel Prep Tip: Link GoTyme SWIFT `GOTYPHM2XXX` + W-8BEN in Play Console anytime during Stages 1–2.)*

---

## 1. Core Architecture & Store Upgrade Model

1. **Strictly Per-Store Upgrade & Dynamic Pricing:**
   * A store becomes an Upgraded POS Store when tied to an active VIP subscription.
   * All prices, discounts, and store quotas are **100% dynamic**, pulled live from the Supabase `subscription_tiers` table based on the Admin's input. The mobile app never hardcodes prices.
2. **Naming & Labeling Standard:**
   * Never use the term "Premium Store".
   * Use clean, direct labeling: **"Upgrade Store"** (Button: `[ Upgrade Store ]`).
3. **Owner-Only Upgrade Authority:**
   * **Only Store Owners (`role = 'owner'`) can upgrade a store.**
   * The `[ Upgrade Store ]` button only renders in `dialog_owner_menu.xml` for verified owners. Staff and managers have zero access to store upgrades or billing.
4. **Selective Route Gateway:**
   * Tapping a store in `StoreActivity`, `SelectPresyohanActivity`, or drawer checks that store's upgrade status.
   * Standard Store -> Classic `HomeActivity.kt`.
   * Upgraded Store -> POS ecosystem `PremiumHomeActivity.kt`.
5. **Weak-Signal Resilient (Optimistic UI):**
   * Counter checkout processes immediately without freezing on weak cellular data.
   * Uncommitted orders display an orange **"Sync Pending - Tap to Retry"** status badge in Transactions.

---

## 2. Definitive Tier Architecture: Standard Store vs. Upgraded POS Store

```
+--------------------------------------------------------------------------------------------------------------------+
|                                    PRESYOHAN SUBSCRIPTION & VIP TIER LADDER                                        |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| Plan / Tier          | Default Price      | POS Stores Allowed | Catalog & Quotas   | Store Capabilities           |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| FREE                 | ₱0                 | 0 POS Stores       | 100 items, 1 staff | Standard Store ONLY:         |
|                      |                    | (NO POS System)    |                    | Price check, members & suki  |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| PRO                  | ₱99 / mo           | 0 POS Stores       | 500 items, 10 staff| Standard Store + Power Tools:|
|                      | (Admin dynamic)    | (NO POS System)    | Price cloning      | Price check, PDF/Excel, Suki |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| VIP (Single Store)   | ₱299 / mo          | 1 Upgraded Store   | 500+ items         | UNLOCKS FULL POS SYSTEM      |
|                      | (Admin dynamic)    |                    | 10+ staff          | for 1 Store                  |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| VIP Multi            | ₱499 / mo          | Dynamic `max_pos_stores`| Unlimited items    | UNLOCKS FULL POS SYSTEM      |
|                      | (Admin dynamic)    | (Admin editable, def 3) | Unlimited staff    | for Owner-picked N Branches  |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
| VIP Chain            | ₱899 / mo          | UNLIMITED STORES   | Unlimited items    | UNLOCKS FULL POS SYSTEM      |
|                      | (Admin dynamic)    |                    | Unlimited staff    | for ALL Stores (No limits!)  |
+----------------------+--------------------+--------------------+--------------------+------------------------------+
```

*Note: Prices (`₱299`, `₱499`, `₱899`) and **VIP Multi `max_pos_stores`** (default `3`, editable to any number like `5` or `10`) are **100% dynamic** from Web Admin (`subscription_tiers`). Owners choose **which** stores use their `max_pos_stores` slots via `stores.is_pos_upgraded`.*

---

## 3. Strict Feature Division: Standard Store vs. Upgraded POS Store

### Standard Store (Free & PRO Tiers — `HomeActivity.kt`):
* **Price Checking & Pricelist Catalog:** View and manage products, categories, and selling prices.
* **Member Management:** Add staff and store members.
* **Suki Management:** Connect with Suki customers and display pairing QR codes.
* **Pricelist Export:** Export simple pricelists (PRO unlocks PDF/Excel and price cloning).
* **NO POS SYSTEM:** Standard stores have **zero POS screens** (no counter checkout, no orders queue, no stock auto-decrement, no Utang ledger).

### Upgraded POS Store (VIP Exclusive — `PremiumHomeActivity.kt`):
When a store owner subscribes to VIP and upgrades their store, the **entire POS ecosystem** unlocks with all features included:
* **Counter Checkout & Orders:** Cash checkout, change calculator, Hold/Pending Orders Queue (`ORD-2026-089`), Digital E-Receipt (in-app view & share via Messenger/SMS).
* **Utang (Credit) Management:** Utang checkout (type name or pick from Suki with 1 tap, optional phone), Lista Utang Ledger, customer balance tracking, and partial/full payment logging.
* **Live Inventory Control:** Real-time stock auto-deduct on sale, quick counter `+ / -` adjustments, low-stock alert badges, and restocking delivery logs.
* **Reports & Financials:** Today's Sales Total, hourly sales trend graph, top-selling items, Net Profit calculation (`Sales - Expenses`), store expenses log, and permanent transactions archive with PDF/Excel export.
* **Staff Control:** Staff sales attribution (who sold what) and role permissions (hide profit metrics & expenses from cashiers).

---

## 4. Multi-Store Upgrading Flow

1. **Store 1 Upgrade:** 
   * Maria taps `[ Upgrade Store ]` on Store 1.
   * She selects **VIP (Single Store)** (e.g. ₱299/mo).
   * Store 1 is upgraded to full POS.
2. **Multi-Store Slot Selection (`VIP Multi` — Dynamic `max_pos_stores`):**
   * Maria taps `[ Upgrade Store ]` on Store 2 (or any extra store).
   * App reads live `max_pos_stores` from Admin (e.g., 3, 5, or 10) and prompts: *"Upgrade to **VIP Multi** to unlock POS for up to N stores."*
   * Owners choose **which specific stores** occupy their `max_pos_stores` slots (e.g., pick 5 upgraded stores out of 7 total stores; `stores.is_pos_upgraded = true`).
3. **Exceeding `VIP Multi` Slot Limit (`VIP Chain`):**
   * When Maria tries to upgrade store `N + 1`, the app prompts: *"Upgrade to **VIP Chain** for **Unlimited Stores**."*
   * Once on VIP Chain (`max_pos_stores = 999999`), **every single store she creates is automatically unlocked with full POS** without hitting any ceilings.

---

## 5. Screen & Navigation (Modular Architecture & Bottom Nav)

### Modular Single-Activity + Fragments Standard
To prevent code duplication and avoid monolithic files, the POS ecosystem utilizes the modern Android Single-Activity architecture:
* **Host Shell Activity (`PosHomeActivity.kt`):** Only ~80 lines. Hosts the top header, the Fragment container (`FragmentContainerView`), and the persistent Bottom Navigation Bar. It coordinates tab swaps with zero screen reloading or blinking.
* **Standalone Bottom Nav XML (`layout_pos_bottom_nav.xml`):** Written in **only ONE file** and included into the host via `<include layout="@layout/layout_pos_bottom_nav" />`. Tab screens never copy or paste bottom nav code.
* **Independent Lightweight Tab Fragments:**
  * `PosHomeFragment.kt` + `fragment_pos_home.xml` (Sales metrics & pending queue)
  * `PosItemsFragment.kt` + `fragment_pos_items.xml` (Catalog, inventory stocks & quick `+ / -`)
  * `PosListaFragment.kt` + `fragment_pos_lista.xml` (Utang credit ledger & store expenses)
  * `PosTransactionsFragment.kt` + `fragment_pos_transactions.xml` (Past sales archive & receipt export)
  * `PosSettingsFragment.kt` + `fragment_pos_settings.xml` (Store settings & cashier permissions)

### Dedicated Navigation Icons (`res/drawable/`):
* **Home:** `navicon_home.png` (Sales total, hourly chart, Net Profit, pending orders queue)
* **Items:** `navicon_items.png` (Category pills, stock progress bars, quick `+ / -`, `+ Basket`)
* **Lista:** `navicon_lista.png` (Utang ledger and Store expenses log)
* **Transactions:** `navicon_transactions.png` (History log, cashier attribution, sync retry indicator, shareable e-receipt)
* **Settings:** `navicon_settings.png` (Store info, staff permissions, subscription status, upgrade plan picker)

Active tab is highlighted in Warm Orange (`#FB8500`); inactive tabs remain Slate Grey (`#94A3B8`).

---

## 6. Database Schema Additions (Supabase PostgreSQL)

```sql
-- 0. Dynamic POS Store Slots & Per-Store Upgrade Flag (Stage 1)
ALTER TABLE public.subscription_tiers
  ADD COLUMN IF NOT EXISTS max_pos_stores integer NOT NULL DEFAULT 0;

ALTER TABLE public.stores
  ADD COLUMN IF NOT EXISTS is_pos_upgraded boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS pos_upgraded_at timestamp with time zone;

-- 1. POS Orders Table
CREATE TABLE public.pos_orders (
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  store_id uuid NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
  order_number text NOT NULL,
  cashier_user_id uuid NOT NULL REFERENCES public.app_users(id),
  customer_name text DEFAULT 'Walk-in',
  customer_id uuid,
  total_amount numeric(12,2) NOT NULL DEFAULT 0.00,
  amount_tendered numeric(12,2) DEFAULT 0.00,
  change_amount numeric(12,2) DEFAULT 0.00,
  payment_method text NOT NULL DEFAULT 'cash', -- 'cash' or 'utang'
  status text NOT NULL DEFAULT 'pending', -- 'pending', 'completed', 'cancelled'
  sync_status text NOT NULL DEFAULT 'synced', -- 'synced' or 'pending_retry'
  created_at timestamp with time zone NOT NULL DEFAULT now(),
  completed_at timestamp with time zone,
  CONSTRAINT pos_orders_pkey PRIMARY KEY (id)
);
CREATE INDEX idx_pos_orders_store_status ON public.pos_orders(store_id, status);

-- 2. POS Order Items Table
CREATE TABLE public.pos_order_items (
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  order_id uuid NOT NULL REFERENCES public.pos_orders(id) ON DELETE CASCADE,
  product_id uuid NOT NULL REFERENCES public.products(id),
  product_name text NOT NULL,
  unit_price numeric(12,2) NOT NULL,
  quantity integer NOT NULL DEFAULT 1,
  subtotal numeric(12,2) NOT NULL,
  CONSTRAINT pos_order_items_pkey PRIMARY KEY (id)
);
CREATE INDEX idx_pos_order_items_order ON public.pos_order_items(order_id);

-- 3. Products Inventory Extension
ALTER TABLE public.products
  ADD COLUMN IF NOT EXISTS stock_quantity integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS stock_max integer NOT NULL DEFAULT 100,
  ADD COLUMN IF NOT EXISTS low_stock_threshold integer NOT NULL DEFAULT 10;

-- 4. Lista: Utang Ledger
CREATE TABLE public.lista_utang (
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  store_id uuid NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
  order_id uuid REFERENCES public.pos_orders(id),
  customer_name text NOT NULL,
  customer_phone text,
  customer_user_id uuid,
  total_credit numeric(12,2) NOT NULL DEFAULT 0.00,
  amount_paid numeric(12,2) NOT NULL DEFAULT 0.00,
  remaining_balance numeric(12,2) NOT NULL DEFAULT 0.00,
  status text NOT NULL DEFAULT 'unpaid', -- 'unpaid', 'partial', 'settled'
  created_at timestamp with time zone NOT NULL DEFAULT now(),
  updated_at timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT lista_utang_pkey PRIMARY KEY (id)
);
CREATE INDEX idx_lista_utang_store ON public.lista_utang(store_id);

-- 5. Lista: Store Expenses (Feeds Net Profit)
CREATE TABLE public.lista_expenses (
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  store_id uuid NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
  category text NOT NULL, -- 'Restocking', 'Bills', 'Rent', 'Other'
  amount numeric(12,2) NOT NULL,
  description text,
  logged_by_user_id uuid NOT NULL REFERENCES public.app_users(id),
  expense_date date NOT NULL DEFAULT CURRENT_DATE,
  created_at timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT lista_expenses_pkey PRIMARY KEY (id)
);
CREATE INDEX idx_lista_expenses_store_date ON public.lista_expenses(store_id, expense_date);
```

---

## 7. Implementation Roadmap & Review Checkpoints (3-Stage Order)

### Stage 1: Web Admin + 5-Tier DB Foundation (Build & Test First)
- [ ] Add `max_pos_stores` to `subscription_tiers` and seed all 5 tiers:
  - `free` (`max_pos_stores = 0`), `pro` (`max_pos_stores = 0`)
  - `vip` (Single: default `1`, Admin editable, e.g. ₱299)
  - `vip_multi` (Multi: **Admin-editable count** — default `3`, can be changed to 5/10/etc., e.g. ₱499)
  - `vip_chain` (Chain: `999999` / Unlimited, e.g. ₱899)
- [ ] Add `stores.is_pos_upgraded` & `stores.pos_upgraded_at` so owners pick which stores use their slots.
- [ ] Update Web Admin (`SubscriptionManagement.jsx` & `SubscriptionOverrideModal.jsx`) + Mobile `SubscriptionManager.kt`.
- [ ] **Stage 1 Review Checkpoint:** Change `vip_multi.max_pos_stores` in Admin (e.g., 3 → 5) → verify Mobile updates slot limit live & Admin Override can switch a test account across all 5 tiers.

### Stage 2: Full POS System Build & Careful Testing (Free/Admin Overrides)
- [ ] Run SQL migrations for `pos_orders`, `pos_order_items`, `lista_utang`, `lista_expenses`, and `products` inventory columns.
- [ ] Create data models (`PosOrder.kt`, `PosOrderItem.kt`, `ListaUtang.kt`, `ListaExpense.kt`) & `PosRepository.kt` with weak-signal optimistic sync.
- [ ] Complete all 5 modular tab fragments (Home, Items, Lista, Transactions, Settings) + Checkout, Utang, Expenses, E-Receipt, Cashier permissions, PDF/Excel export.
- [ ] Wire `[ Upgrade Store ]` slot picker & `StoreActivity.kt` routing (`Standard → HomeActivity` vs `Upgraded → PosHomeActivity`).
- [ ] **Stage 2 QA Checkpoint:**
  - Verify VIP Single upgrades 1 store without upgrading Store 2.
  - Verify VIP Multi respects dynamic Admin `max_pos_stores` (e.g., owner picks 5 of 7 stores).
  - Verify VIP Chain unlocks all stores automatically.
  - Verify counter speed, weak-signal retry badge, stock auto-deduct, Utang settlement, Net Profit, cashier restrictions, and zero regression on standard stores.

### Stage 3: Google Play Billing Cutover (After Stage 2 QA Passes)
- [ ] Execute Phase 1 Sprint 6 (`Phase_1_Implementation_Plan.md` Sec 5): Play Billing 9.0+, 4 paid SKUs (`pro`, `vip`, `vip_multi`, `vip_chain`), GoTyme SWIFT payout, Supabase RTDN webhooks, Admin→Play Auto-Price Sync, and License Tester QA before Production rollout.
