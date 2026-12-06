-- Migration: Stage 2 (Milestone 1) - Full POS System Schema, RLS & Atomic RPCs
-- Date: December 6, 2026
-- Covers:
--   1. Product inventory & barcode columns (stock_quantity, stock_max, low_stock_threshold, barcode)
--   2. POS tables: pos_orders, pos_order_items, lista_utang, lista_utang_payments, lista_expenses
--   3. Role-aware RLS policies (owner/manager vs employee/cashier)
--   4. Atomic SECURITY DEFINER RPCs with idempotent offline sync & stock auto-deduction

BEGIN;

-- ============================================================================
-- 1. Alter public.products to add inventory & barcode tracking (non-breaking)
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'products' AND column_name = 'stock_quantity'
    ) THEN
        ALTER TABLE public.products ADD COLUMN stock_quantity INTEGER NOT NULL DEFAULT 0;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'products' AND column_name = 'stock_max'
    ) THEN
        ALTER TABLE public.products ADD COLUMN stock_max INTEGER NOT NULL DEFAULT 100;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'products' AND column_name = 'low_stock_threshold'
    ) THEN
        ALTER TABLE public.products ADD COLUMN low_stock_threshold INTEGER NOT NULL DEFAULT 10;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'products' AND column_name = 'barcode'
    ) THEN
        ALTER TABLE public.products ADD COLUMN barcode TEXT DEFAULT NULL;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_products_store_barcode
    ON public.products (store_id, barcode)
    WHERE barcode IS NOT NULL AND barcode <> '';

-- ============================================================================
-- 2. Membership & Role Helper (reused by RLS and all POS RPCs)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_pos_member_role(p_store_id UUID)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
STABLE
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT;
BEGIN
    IF v_uid IS NULL OR p_store_id IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT LOWER(TRIM(sm.role))
    INTO v_role
    FROM public.store_members sm
    WHERE sm.store_id = p_store_id
      AND sm.user_id = v_uid
    LIMIT 1;

    IF v_role IS NOT NULL THEN
        RETURN v_role;
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.stores s
        WHERE s.id = p_store_id AND s.billing_owner_id = v_uid
    ) THEN
        RETURN 'owner';
    END IF;

    RETURN NULL;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_member_role(UUID) TO authenticated;

-- ============================================================================
-- 3. Core POS Tables
-- ============================================================================

-- 3A. POS Orders (Pending / Completed / Cancelled)
CREATE TABLE IF NOT EXISTS public.pos_orders (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id UUID NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
    order_number TEXT NOT NULL,
    client_order_uuid TEXT UNIQUE,
    cashier_user_id UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    cashier_name TEXT NOT NULL DEFAULT '',
    customer_name TEXT DEFAULT NULL,
    customer_phone TEXT DEFAULT NULL,
    customer_user_id UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    total_amount NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (total_amount >= 0),
    amount_tendered NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (amount_tendered >= 0),
    change_amount NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (change_amount >= 0),
    payment_method TEXT NOT NULL DEFAULT 'cash' CHECK (payment_method IN ('cash', 'utang', 'gcash')),
    payment_reference TEXT DEFAULT NULL,
    status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'completed', 'cancelled')),
    notes TEXT DEFAULT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ DEFAULT NULL,
    cancelled_at TIMESTAMPTZ DEFAULT NULL,
    cancelled_by UUID REFERENCES public.app_users(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_pos_orders_store_status_created
    ON public.pos_orders (store_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_pos_orders_store_completed
    ON public.pos_orders (store_id, completed_at DESC)
    WHERE status = 'completed';

CREATE INDEX IF NOT EXISTS idx_pos_orders_store_number
    ON public.pos_orders (store_id, order_number);

-- 3B. POS Order Line Items
CREATE TABLE IF NOT EXISTS public.pos_order_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id UUID NOT NULL REFERENCES public.pos_orders(id) ON DELETE CASCADE,
    product_id UUID REFERENCES public.products(id) ON DELETE SET NULL,
    product_name TEXT NOT NULL,
    unit TEXT NOT NULL DEFAULT '',
    unit_price NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (unit_price >= 0),
    quantity INTEGER NOT NULL DEFAULT 1 CHECK (quantity > 0),
    subtotal NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (subtotal >= 0)
);

CREATE INDEX IF NOT EXISTS idx_pos_order_items_order
    ON public.pos_order_items (order_id);

CREATE INDEX IF NOT EXISTS idx_pos_order_items_product
    ON public.pos_order_items (product_id);

-- 3C. Lista Utang (Customer Credit Ledger)
CREATE TABLE IF NOT EXISTS public.lista_utang (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id UUID NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
    order_id UUID REFERENCES public.pos_orders(id) ON DELETE SET NULL,
    customer_name TEXT NOT NULL,
    customer_phone TEXT DEFAULT NULL,
    customer_user_id UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    is_suki BOOLEAN NOT NULL DEFAULT FALSE,
    note TEXT DEFAULT NULL,
    total_credit NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (total_credit >= 0),
    amount_paid NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (amount_paid >= 0),
    remaining_balance NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (remaining_balance >= 0),
    status TEXT NOT NULL DEFAULT 'unpaid' CHECK (status IN ('unpaid', 'partial', 'settled', 'cancelled')),
    created_by UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_lista_utang_store_status
    ON public.lista_utang (store_id, status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_lista_utang_store_customer
    ON public.lista_utang (store_id, customer_name);

-- 3D. Lista Utang Settlement Payment History
CREATE TABLE IF NOT EXISTS public.lista_utang_payments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    utang_id UUID NOT NULL REFERENCES public.lista_utang(id) ON DELETE CASCADE,
    store_id UUID NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
    amount NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    payment_method TEXT NOT NULL DEFAULT 'cash' CHECK (payment_method IN ('cash', 'gcash')),
    note TEXT DEFAULT NULL,
    recorded_by UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_lista_utang_payments_utang
    ON public.lista_utang_payments (utang_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_lista_utang_payments_store
    ON public.lista_utang_payments (store_id, created_at DESC);

-- 3E. Store Expenses (Owner / Manager only)
CREATE TABLE IF NOT EXISTS public.lista_expenses (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id UUID NOT NULL REFERENCES public.stores(id) ON DELETE CASCADE,
    category TEXT NOT NULL DEFAULT 'Other',
    amount NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    description TEXT NOT NULL DEFAULT '',
    logged_by_user_id UUID REFERENCES public.app_users(id) ON DELETE SET NULL,
    expense_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_lista_expenses_store_date
    ON public.lista_expenses (store_id, expense_date DESC);

-- ============================================================================
-- 4. Row Level Security (RLS)
-- ============================================================================
ALTER TABLE public.pos_orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.pos_order_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.lista_utang ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.lista_utang_payments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.lista_expenses ENABLE ROW LEVEL SECURITY;

-- pos_orders policies
DROP POLICY IF EXISTS pos_orders_member_select ON public.pos_orders;
CREATE POLICY pos_orders_member_select ON public.pos_orders
    FOR SELECT TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS pos_orders_member_insert ON public.pos_orders;
CREATE POLICY pos_orders_member_insert ON public.pos_orders
    FOR INSERT TO authenticated
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS pos_orders_member_update ON public.pos_orders;
CREATE POLICY pos_orders_member_update ON public.pos_orders
    FOR UPDATE TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL)
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS pos_orders_member_delete ON public.pos_orders;
CREATE POLICY pos_orders_member_delete ON public.pos_orders
    FOR DELETE TO authenticated
    USING (
        public.get_pos_member_role(store_id) IS NOT NULL
        AND (status = 'pending' OR public.get_pos_member_role(store_id) IN ('owner', 'manager'))
    );

-- pos_order_items policies
DROP POLICY IF EXISTS pos_order_items_member_all ON public.pos_order_items;
CREATE POLICY pos_order_items_member_all ON public.pos_order_items
    FOR ALL TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.pos_orders o
            WHERE o.id = pos_order_items.order_id
              AND public.get_pos_member_role(o.store_id) IS NOT NULL
        )
    )
    WITH CHECK (
        EXISTS (
            SELECT 1 FROM public.pos_orders o
            WHERE o.id = pos_order_items.order_id
              AND public.get_pos_member_role(o.store_id) IS NOT NULL
        )
    );

-- lista_utang policies
DROP POLICY IF EXISTS lista_utang_member_select ON public.lista_utang;
CREATE POLICY lista_utang_member_select ON public.lista_utang
    FOR SELECT TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS lista_utang_member_insert ON public.lista_utang;
CREATE POLICY lista_utang_member_insert ON public.lista_utang
    FOR INSERT TO authenticated
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS lista_utang_member_update ON public.lista_utang;
CREATE POLICY lista_utang_member_update ON public.lista_utang
    FOR UPDATE TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL)
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS lista_utang_manager_delete ON public.lista_utang;
CREATE POLICY lista_utang_manager_delete ON public.lista_utang
    FOR DELETE TO authenticated
    USING (public.get_pos_member_role(store_id) IN ('owner', 'manager'));

-- lista_utang_payments policies
DROP POLICY IF EXISTS lista_utang_payments_member_select ON public.lista_utang_payments;
CREATE POLICY lista_utang_payments_member_select ON public.lista_utang_payments
    FOR SELECT TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS lista_utang_payments_member_insert ON public.lista_utang_payments;
CREATE POLICY lista_utang_payments_member_insert ON public.lista_utang_payments
    FOR INSERT TO authenticated
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

-- lista_expenses policies (STRICTLY Owner & Manager only; Cashier/Employee cannot access)
DROP POLICY IF EXISTS lista_expenses_manager_select ON public.lista_expenses;
CREATE POLICY lista_expenses_manager_select ON public.lista_expenses
    FOR SELECT TO authenticated
    USING (public.get_pos_member_role(store_id) IN ('owner', 'manager'));

DROP POLICY IF EXISTS lista_expenses_manager_insert ON public.lista_expenses;
CREATE POLICY lista_expenses_manager_insert ON public.lista_expenses
    FOR INSERT TO authenticated
    WITH CHECK (public.get_pos_member_role(store_id) IN ('owner', 'manager'));

DROP POLICY IF EXISTS lista_expenses_manager_update ON public.lista_expenses;
CREATE POLICY lista_expenses_manager_update ON public.lista_expenses
    FOR UPDATE TO authenticated
    USING (public.get_pos_member_role(store_id) IN ('owner', 'manager'))
    WITH CHECK (public.get_pos_member_role(store_id) IN ('owner', 'manager'));

DROP POLICY IF EXISTS lista_expenses_manager_delete ON public.lista_expenses;
CREATE POLICY lista_expenses_manager_delete ON public.lista_expenses
    FOR DELETE TO authenticated
    USING (public.get_pos_member_role(store_id) IN ('owner', 'manager'));

-- ============================================================================
-- 5. Inventory & Product RPCs (POS-specific, zero change to Standard Stores)
-- ============================================================================

-- 5A. Get store products with live stock & barcode fields
DROP FUNCTION IF EXISTS public.get_pos_store_products(UUID, TEXT, TEXT);
CREATE OR REPLACE FUNCTION public.get_pos_store_products(
    p_store_id UUID,
    p_category_filter TEXT DEFAULT NULL,
    p_search_query TEXT DEFAULT NULL
)
RETURNS TABLE (
    product_id UUID,
    store_id UUID,
    name TEXT,
    description TEXT,
    price NUMERIC,
    unit TEXT,
    category_id UUID,
    category TEXT,
    is_public BOOLEAN,
    stock_quantity INTEGER,
    stock_max INTEGER,
    low_stock_threshold INTEGER,
    barcode TEXT
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
    IF public.get_pos_member_role(p_store_id) IS NULL THEN
        RETURN;
    END IF;

    RETURN QUERY
    SELECT
        p.id AS product_id,
        p.store_id,
        p.name,
        COALESCE(p.description, '') AS description,
        p.price,
        COALESCE(p.unit, '') AS unit,
        p.category_id,
        COALESCE(c.name, 'Uncategorized') AS category,
        p.is_public,
        COALESCE(p.stock_quantity, 0) AS stock_quantity,
        GREATEST(COALESCE(p.stock_max, 100), 1) AS stock_max,
        GREATEST(COALESCE(p.low_stock_threshold, 10), 0) AS low_stock_threshold,
        p.barcode
    FROM public.products p
    LEFT JOIN public.categories c ON c.id = p.category_id
    WHERE p.store_id = p_store_id
      AND (
          p_category_filter IS NULL
          OR TRIM(p_category_filter) = ''
          OR UPPER(TRIM(p_category_filter)) = 'ALL'
          OR LOWER(COALESCE(c.name, 'Uncategorized')) = LOWER(TRIM(p_category_filter))
      )
      AND (
          p_search_query IS NULL
          OR TRIM(p_search_query) = ''
          OR p.name ILIKE '%' || TRIM(p_search_query) || '%'
          OR COALESCE(p.description, '') ILIKE '%' || TRIM(p_search_query) || '%'
          OR COALESCE(p.unit, '') ILIKE '%' || TRIM(p_search_query) || '%'
          OR COALESCE(c.name, '') ILIKE '%' || TRIM(p_search_query) || '%'
          OR COALESCE(p.barcode, '') = TRIM(p_search_query)
      )
    ORDER BY p.name ASC;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_store_products(UUID, TEXT, TEXT) TO authenticated;

-- 5B. Update product stock, capacity, low-stock threshold, and optional barcode
CREATE OR REPLACE FUNCTION public.update_product_stock(
    p_product_id UUID,
    p_new_stock INTEGER,
    p_new_max INTEGER DEFAULT NULL,
    p_low_threshold INTEGER DEFAULT NULL,
    p_barcode TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_store_id UUID;
    v_safe_stock INTEGER;
    v_safe_max INTEGER;
    v_safe_low INTEGER;
    v_row RECORD;
BEGIN
    SELECT store_id, stock_max, low_stock_threshold
    INTO v_row
    FROM public.products
    WHERE id = p_product_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Product not found.';
    END IF;

    v_store_id := v_row.store_id;
    IF public.get_pos_member_role(v_store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_safe_stock := GREATEST(COALESCE(p_new_stock, 0), 0);
    v_safe_max := GREATEST(COALESCE(p_new_max, v_row.stock_max, 100), v_safe_stock, 1);
    v_safe_low := GREATEST(COALESCE(p_low_threshold, v_row.low_stock_threshold, 10), 0);

    UPDATE public.products
    SET
        stock_quantity = v_safe_stock,
        stock_max = v_safe_max,
        low_stock_threshold = v_safe_low,
        barcode = CASE
            WHEN p_barcode IS NULL THEN barcode
            WHEN TRIM(p_barcode) = '' THEN NULL
            ELSE TRIM(p_barcode)
        END,
        updated_at = NOW()
    WHERE id = p_product_id;

    RETURN jsonb_build_object(
        'product_id', p_product_id,
        'stock_quantity', v_safe_stock,
        'stock_max', v_safe_max,
        'low_stock_threshold', v_safe_low
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.update_product_stock(UUID, INTEGER, INTEGER, INTEGER, TEXT) TO authenticated;

-- ============================================================================
-- 6. Atomic Order Numbering, Pending Queue, Checkout & Void RPCs
-- ============================================================================

-- 6A. Concurrency-safe sequential order number generator: ORD-YYYY-NNN
CREATE OR REPLACE FUNCTION public.generate_pos_order_number(p_store_id UUID)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_year TEXT := TO_CHAR(NOW() AT TIME ZONE 'Asia/Manila', 'YYYY');
    v_prefix TEXT := 'ORD-' || v_year || '-';
    v_lock_key BIGINT;
    v_max_seq INTEGER := 0;
BEGIN
    v_lock_key := hashtext(p_store_id::TEXT || ':' || v_year);
    PERFORM pg_advisory_xact_lock(v_lock_key);

    SELECT COALESCE(
        MAX(
            CASE
                WHEN SUBSTRING(order_number FROM LENGTH(v_prefix) + 1) ~ '^[0-9]+$'
                THEN SUBSTRING(order_number FROM LENGTH(v_prefix) + 1)::INTEGER
                ELSE 0
            END
        ),
        0
    )
    INTO v_max_seq
    FROM public.pos_orders
    WHERE store_id = p_store_id
      AND order_number LIKE v_prefix || '%';

    RETURN v_prefix || LPAD((v_max_seq + 1)::TEXT, 3, '0');
END;
$$;

GRANT EXECUTE ON FUNCTION public.generate_pos_order_number(UUID) TO authenticated;

-- 6B. Create / Hold a Pending Order Ticket
CREATE OR REPLACE FUNCTION public.create_pending_pos_order(
    p_store_id UUID,
    p_customer_name TEXT DEFAULT NULL,
    p_notes TEXT DEFAULT NULL,
    p_items JSONB DEFAULT '[]'::jsonb
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_cashier_name TEXT;
    v_order_id UUID;
    v_order_number TEXT;
    v_total NUMERIC(12, 2) := 0;
    v_item JSONB;
    v_qty INTEGER;
    v_price NUMERIC(12, 2);
    v_subtotal NUMERIC(12, 2);
    v_product_id UUID;
BEGIN
    IF public.get_pos_member_role(p_store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF p_items IS NULL OR jsonb_typeof(p_items) <> 'array' OR jsonb_array_length(p_items) = 0 THEN
        RAISE EXCEPTION 'Cannot hold an empty order.';
    END IF;

    SELECT COALESCE(NULLIF(TRIM(name), ''), email, 'Staff')
    INTO v_cashier_name
    FROM public.app_users
    WHERE id = v_uid;

    v_order_number := public.generate_pos_order_number(p_store_id);

    INSERT INTO public.pos_orders (
        store_id,
        order_number,
        cashier_user_id,
        cashier_name,
        customer_name,
        total_amount,
        payment_method,
        status,
        notes
    ) VALUES (
        p_store_id,
        v_order_number,
        v_uid,
        COALESCE(v_cashier_name, 'Staff'),
        NULLIF(TRIM(COALESCE(p_customer_name, '')), ''),
        0,
        'cash',
        'pending',
        NULLIF(TRIM(COALESCE(p_notes, '')), '')
    )
    RETURNING id INTO v_order_id;

    FOR v_item IN SELECT * FROM jsonb_array_elements(p_items)
    LOOP
        v_qty := GREATEST(COALESCE((v_item->>'quantity')::INTEGER, 1), 1);
        v_price := GREATEST(COALESCE((v_item->>'unit_price')::NUMERIC(12, 2), 0), 0);
        v_subtotal := ROUND(v_price * v_qty, 2);
        v_product_id := NULLIF(TRIM(COALESCE(v_item->>'product_id', '')), '')::UUID;

        INSERT INTO public.pos_order_items (
            order_id,
            product_id,
            product_name,
            unit,
            unit_price,
            quantity,
            subtotal
        ) VALUES (
            v_order_id,
            v_product_id,
            COALESCE(NULLIF(TRIM(v_item->>'product_name'), ''), 'Item'),
            COALESCE(v_item->>'unit', ''),
            v_price,
            v_qty,
            v_subtotal
        );

        v_total := v_total + v_subtotal;
    END LOOP;

    UPDATE public.pos_orders
    SET total_amount = v_total
    WHERE id = v_order_id;

    RETURN jsonb_build_object(
        'order_id', v_order_id,
        'order_number', v_order_number,
        'total_amount', v_total,
        'status', 'pending'
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.create_pending_pos_order(UUID, TEXT, TEXT, JSONB) TO authenticated;

-- 6C. Delete a Pending (Held) Order
CREATE OR REPLACE FUNCTION public.delete_pending_pos_order(p_order_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_order RECORD;
BEGIN
    SELECT id, store_id, status
    INTO v_order
    FROM public.pos_orders
    WHERE id = p_order_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Pending order not found.';
    END IF;

    IF public.get_pos_member_role(v_order.store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_order.status <> 'pending' THEN
        RAISE EXCEPTION 'Only pending orders can be deleted. Use Void for completed orders.';
    END IF;

    DELETE FROM public.pos_orders WHERE id = p_order_id;

    RETURN jsonb_build_object('deleted', true, 'order_id', p_order_id);
END;
$$;

GRANT EXECUTE ON FUNCTION public.delete_pending_pos_order(UUID) TO authenticated;

-- 6D. Atomic Complete Checkout RPC (Idempotent on client_order_uuid + Auto Stock Deduct + Utang Auto-Log)
CREATE OR REPLACE FUNCTION public.complete_pos_order(
    p_store_id UUID,
    p_client_order_uuid TEXT DEFAULT NULL,
    p_pending_order_id UUID DEFAULT NULL,
    p_payment_method TEXT DEFAULT 'cash',
    p_amount_tendered NUMERIC DEFAULT 0,
    p_payment_reference TEXT DEFAULT NULL,
    p_customer_name TEXT DEFAULT NULL,
    p_customer_phone TEXT DEFAULT NULL,
    p_customer_user_id UUID DEFAULT NULL,
    p_is_suki BOOLEAN DEFAULT FALSE,
    p_items JSONB DEFAULT '[]'::jsonb,
    p_completed_at TIMESTAMPTZ DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_method TEXT := LOWER(TRIM(COALESCE(p_payment_method, 'cash')));
    v_client_uuid TEXT := NULLIF(TRIM(COALESCE(p_client_order_uuid, '')), '');
    v_cashier_name TEXT;
    v_existing RECORD;
    v_order_id UUID;
    v_order_number TEXT;
    v_total NUMERIC(12, 2) := 0;
    v_tendered NUMERIC(12, 2) := 0;
    v_change NUMERIC(12, 2) := 0;
    v_completed_ts TIMESTAMPTZ := COALESCE(p_completed_at, NOW());
    v_customer_clean TEXT := NULLIF(TRIM(COALESCE(p_customer_name, '')), '');
    v_phone_clean TEXT := NULLIF(TRIM(COALESCE(p_customer_phone, '')), '');
    v_ref_clean TEXT := NULLIF(TRIM(COALESCE(p_payment_reference, '')), '');
    v_utang_id UUID := NULL;
    v_item JSONB;
    v_line RECORD;
    v_qty INTEGER;
    v_price NUMERIC(12, 2);
    v_subtotal NUMERIC(12, 2);
    v_product_id UUID;
    v_has_input_items BOOLEAN := (p_items IS NOT NULL AND jsonb_typeof(p_items) = 'array' AND jsonb_array_length(p_items) > 0);
BEGIN
    IF public.get_pos_member_role(p_store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_method NOT IN ('cash', 'utang', 'gcash') THEN
        RAISE EXCEPTION 'Unsupported payment method: %', v_method;
    END IF;

    -- Idempotency check for weak-signal offline sync retries
    IF v_client_uuid IS NOT NULL THEN
        SELECT id, order_number, total_amount, amount_tendered, change_amount,
               payment_method, payment_reference, customer_name, cashier_name, status, completed_at
        INTO v_existing
        FROM public.pos_orders
        WHERE store_id = p_store_id
          AND client_order_uuid = v_client_uuid
        LIMIT 1;

        IF FOUND THEN
            RETURN jsonb_build_object(
                'order_id', v_existing.id,
                'order_number', v_existing.order_number,
                'client_order_uuid', v_client_uuid,
                'total_amount', v_existing.total_amount,
                'amount_tendered', v_existing.amount_tendered,
                'change_amount', v_existing.change_amount,
                'payment_method', v_existing.payment_method,
                'payment_reference', v_existing.payment_reference,
                'customer_name', v_existing.customer_name,
                'cashier_name', v_existing.cashier_name,
                'status', v_existing.status,
                'completed_at', v_existing.completed_at,
                'already_synced', true
            );
        END IF;
    END IF;

    IF v_method = 'utang' AND v_customer_clean IS NULL THEN
        RAISE EXCEPTION 'Customer name is required for Utang checkout.';
    END IF;

    SELECT COALESCE(NULLIF(TRIM(name), ''), email, 'Staff')
    INTO v_cashier_name
    FROM public.app_users
    WHERE id = v_uid;

    -- Either complete an existing pending order or create a fresh order
    IF p_pending_order_id IS NOT NULL THEN
        SELECT id, order_number, status
        INTO v_existing
        FROM public.pos_orders
        WHERE id = p_pending_order_id
          AND store_id = p_store_id
        FOR UPDATE;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'Pending order not found.';
        END IF;

        IF v_existing.status <> 'pending' THEN
            RAISE EXCEPTION 'Order % is already %.', v_existing.order_number, v_existing.status;
        END IF;

        v_order_id := v_existing.id;
        v_order_number := v_existing.order_number;

        -- Replace line items if updated items were sent
        IF v_has_input_items THEN
            DELETE FROM public.pos_order_items WHERE order_id = v_order_id;
        END IF;
    ELSE
        IF NOT v_has_input_items THEN
            RAISE EXCEPTION 'Order must contain at least one item.';
        END IF;

        v_order_number := public.generate_pos_order_number(p_store_id);

        INSERT INTO public.pos_orders (
            store_id,
            order_number,
            client_order_uuid,
            cashier_user_id,
            cashier_name,
            customer_name,
            customer_phone,
            customer_user_id,
            payment_method,
            payment_reference,
            status
        ) VALUES (
            p_store_id,
            v_order_number,
            v_client_uuid,
            v_uid,
            COALESCE(v_cashier_name, 'Staff'),
            v_customer_clean,
            v_phone_clean,
            p_customer_user_id,
            v_method,
            v_ref_clean,
            'pending'
        )
        RETURNING id INTO v_order_id;
    END IF;

    -- Insert line items if provided
    IF v_has_input_items THEN
        FOR v_item IN SELECT * FROM jsonb_array_elements(p_items)
        LOOP
            v_qty := GREATEST(COALESCE((v_item->>'quantity')::INTEGER, 1), 1);
            v_price := GREATEST(COALESCE((v_item->>'unit_price')::NUMERIC(12, 2), 0), 0);
            v_subtotal := ROUND(v_price * v_qty, 2);
            v_product_id := NULLIF(TRIM(COALESCE(v_item->>'product_id', '')), '')::UUID;

            INSERT INTO public.pos_order_items (
                order_id,
                product_id,
                product_name,
                unit,
                unit_price,
                quantity,
                subtotal
            ) VALUES (
                v_order_id,
                v_product_id,
                COALESCE(NULLIF(TRIM(v_item->>'product_name'), ''), 'Item'),
                COALESCE(v_item->>'unit', ''),
                v_price,
                v_qty,
                v_subtotal
            );
        END LOOP;
    END IF;

    -- Compute authoritative total and auto-deduct stock atomically
    SELECT COALESCE(SUM(subtotal), 0)
    INTO v_total
    FROM public.pos_order_items
    WHERE order_id = v_order_id;

    IF v_total <= 0 THEN
        RAISE EXCEPTION 'Order total must be greater than zero.';
    END IF;

    FOR v_line IN
        SELECT product_id, SUM(quantity)::INTEGER AS total_qty
        FROM public.pos_order_items
        WHERE order_id = v_order_id
          AND product_id IS NOT NULL
        GROUP BY product_id
    LOOP
        UPDATE public.products
        SET
            stock_quantity = GREATEST(COALESCE(stock_quantity, 0) - v_line.total_qty, 0),
            updated_at = NOW()
        WHERE id = v_line.product_id
          AND store_id = p_store_id;
    END LOOP;

    -- Compute tendered & change based on payment method
    IF v_method = 'cash' THEN
        v_tendered := GREATEST(COALESCE(p_amount_tendered, v_total), 0);
        IF v_tendered < v_total THEN
            v_tendered := v_total;
        END IF;
        v_change := ROUND(GREATEST(v_tendered - v_total, 0), 2);
    ELSIF v_method = 'gcash' THEN
        v_tendered := v_total;
        v_change := 0;
    ELSE
        -- utang
        v_tendered := 0;
        v_change := 0;
    END IF;

    UPDATE public.pos_orders
    SET
        client_order_uuid = COALESCE(client_order_uuid, v_client_uuid),
        cashier_user_id = COALESCE(cashier_user_id, v_uid),
        cashier_name = COALESCE(NULLIF(cashier_name, ''), v_cashier_name, 'Staff'),
        customer_name = COALESCE(v_customer_clean, customer_name),
        customer_phone = COALESCE(v_phone_clean, customer_phone),
        customer_user_id = COALESCE(p_customer_user_id, customer_user_id),
        total_amount = v_total,
        amount_tendered = v_tendered,
        change_amount = v_change,
        payment_method = v_method,
        payment_reference = v_ref_clean,
        status = 'completed',
        completed_at = v_completed_ts
    WHERE id = v_order_id;

    -- Create Lista Utang record when checked out on credit
    IF v_method = 'utang' THEN
        INSERT INTO public.lista_utang (
            store_id,
            order_id,
            customer_name,
            customer_phone,
            customer_user_id,
            is_suki,
            note,
            total_credit,
            amount_paid,
            remaining_balance,
            status,
            created_by,
            created_at,
            updated_at
        ) VALUES (
            p_store_id,
            v_order_id,
            v_customer_clean,
            v_phone_clean,
            p_customer_user_id,
            COALESCE(p_is_suki, p_customer_user_id IS NOT NULL),
            'POS Order ' || v_order_number,
            v_total,
            0,
            v_total,
            'unpaid',
            v_uid,
            v_completed_ts,
            v_completed_ts
        )
        RETURNING id INTO v_utang_id;
    END IF;

    RETURN jsonb_build_object(
        'order_id', v_order_id,
        'order_number', v_order_number,
        'client_order_uuid', v_client_uuid,
        'total_amount', v_total,
        'amount_tendered', v_tendered,
        'change_amount', v_change,
        'payment_method', v_method,
        'payment_reference', v_ref_clean,
        'customer_name', v_customer_clean,
        'cashier_name', COALESCE(v_cashier_name, 'Staff'),
        'status', 'completed',
        'completed_at', v_completed_ts,
        'utang_id', v_utang_id,
        'already_synced', false
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.complete_pos_order(UUID, TEXT, UUID, TEXT, NUMERIC, TEXT, TEXT, TEXT, UUID, BOOLEAN, JSONB, TIMESTAMPTZ) TO authenticated;

-- 6E. Void a Completed Order (Owner / Manager only; restores stock & cancels unpaid Utang)
CREATE OR REPLACE FUNCTION public.void_pos_order(
    p_order_id UUID,
    p_reason TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_order RECORD;
    v_role TEXT;
    v_line RECORD;
BEGIN
    SELECT id, store_id, order_number, status, notes
    INTO v_order
    FROM public.pos_orders
    WHERE id = p_order_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Order not found.';
    END IF;

    v_role := public.get_pos_member_role(v_order.store_id);
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can void completed orders.';
    END IF;

    IF v_order.status <> 'completed' THEN
        RAISE EXCEPTION 'Only completed orders can be voided.';
    END IF;

    -- Restore deducted stock quantities
    FOR v_line IN
        SELECT product_id, SUM(quantity)::INTEGER AS total_qty
        FROM public.pos_order_items
        WHERE order_id = p_order_id
          AND product_id IS NOT NULL
        GROUP BY product_id
    LOOP
        UPDATE public.products
        SET
            stock_quantity = COALESCE(stock_quantity, 0) + v_line.total_qty,
            updated_at = NOW()
        WHERE id = v_line.product_id
          AND store_id = v_order.store_id;
    END LOOP;

    -- Cancel any untouched Utang linked to this order
    UPDATE public.lista_utang
    SET
        status = 'cancelled',
        remaining_balance = 0,
        updated_at = NOW()
    WHERE order_id = p_order_id
      AND amount_paid = 0;

    UPDATE public.pos_orders
    SET
        status = 'cancelled',
        cancelled_at = NOW(),
        cancelled_by = v_uid,
        notes = CASE
            WHEN NULLIF(TRIM(COALESCE(p_reason, '')), '') IS NOT NULL
            THEN TRIM(COALESCE(notes || ' | ', '') || 'Voided: ' || TRIM(p_reason))
            ELSE notes
        END
    WHERE id = p_order_id;

    RETURN jsonb_build_object(
        'order_id', p_order_id,
        'order_number', v_order.order_number,
        'status', 'cancelled'
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.void_pos_order(UUID, TEXT) TO authenticated;

-- 6F. Fetch POS Orders with embedded Line Items (single round-trip)
CREATE OR REPLACE FUNCTION public.get_pos_orders_with_items(
    p_store_id UUID,
    p_status TEXT DEFAULT NULL,
    p_limit INTEGER DEFAULT 100
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_safe_limit INTEGER := LEAST(GREATEST(COALESCE(p_limit, 100), 1), 500);
    v_result JSONB;
BEGIN
    IF public.get_pos_member_role(p_store_id) IS NULL THEN
        RETURN '[]'::jsonb;
    END IF;

    SELECT COALESCE(
        jsonb_agg(order_obj ORDER BY sort_ts DESC),
        '[]'::jsonb
    )
    INTO v_result
    FROM (
        SELECT
            COALESCE(o.completed_at, o.created_at) AS sort_ts,
            jsonb_build_object(
                'id', o.id,
                'store_id', o.store_id,
                'order_number', o.order_number,
                'client_order_uuid', o.client_order_uuid,
                'cashier_name', o.cashier_name,
                'customer_name', o.customer_name,
                'customer_phone', o.customer_phone,
                'total_amount', o.total_amount,
                'amount_tendered', o.amount_tendered,
                'change_amount', o.change_amount,
                'payment_method', o.payment_method,
                'payment_reference', o.payment_reference,
                'status', o.status,
                'notes', o.notes,
                'created_at', o.created_at,
                'completed_at', o.completed_at,
                'cancelled_at', o.cancelled_at,
                'items', COALESCE((
                    SELECT jsonb_agg(
                        jsonb_build_object(
                            'id', oi.id,
                            'product_id', oi.product_id,
                            'product_name', oi.product_name,
                            'unit', oi.unit,
                            'unit_price', oi.unit_price,
                            'quantity', oi.quantity,
                            'subtotal', oi.subtotal
                        )
                        ORDER BY oi.id
                    )
                    FROM public.pos_order_items oi
                    WHERE oi.order_id = o.id
                ), '[]'::jsonb)
            ) AS order_obj
        FROM public.pos_orders o
        WHERE o.store_id = p_store_id
          AND (p_status IS NULL OR TRIM(p_status) = '' OR o.status = LOWER(TRIM(p_status)))
        ORDER BY COALESCE(o.completed_at, o.created_at) DESC
        LIMIT v_safe_limit
    ) sub;

    RETURN v_result;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_orders_with_items(UUID, TEXT, INTEGER) TO authenticated;

-- ============================================================================
-- 7. Lista Utang & Store Expenses RPCs
-- ============================================================================

-- 7A. Add Manual Utang Entry
CREATE OR REPLACE FUNCTION public.add_manual_utang(
    p_store_id UUID,
    p_customer_name TEXT,
    p_customer_phone TEXT DEFAULT NULL,
    p_customer_user_id UUID DEFAULT NULL,
    p_is_suki BOOLEAN DEFAULT FALSE,
    p_amount NUMERIC DEFAULT 0,
    p_note TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_name TEXT := NULLIF(TRIM(COALESCE(p_customer_name, '')), '');
    v_amount NUMERIC(12, 2) := ROUND(COALESCE(p_amount, 0), 2);
    v_row RECORD;
BEGIN
    IF public.get_pos_member_role(p_store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_name IS NULL THEN
        RAISE EXCEPTION 'Customer name is required.';
    END IF;

    IF v_amount <= 0 THEN
        RAISE EXCEPTION 'Utang amount must be greater than zero.';
    END IF;

    INSERT INTO public.lista_utang (
        store_id,
        customer_name,
        customer_phone,
        customer_user_id,
        is_suki,
        note,
        total_credit,
        amount_paid,
        remaining_balance,
        status,
        created_by
    ) VALUES (
        p_store_id,
        v_name,
        NULLIF(TRIM(COALESCE(p_customer_phone, '')), ''),
        p_customer_user_id,
        COALESCE(p_is_suki, p_customer_user_id IS NOT NULL),
        NULLIF(TRIM(COALESCE(p_note, '')), ''),
        v_amount,
        0,
        v_amount,
        'unpaid',
        v_uid
    )
    RETURNING * INTO v_row;

    RETURN to_jsonb(v_row);
END;
$$;

GRANT EXECUTE ON FUNCTION public.add_manual_utang(UUID, TEXT, TEXT, UUID, BOOLEAN, NUMERIC, TEXT) TO authenticated;

-- 7B. Settle Partial or Full Utang Payment (Atomic)
CREATE OR REPLACE FUNCTION public.settle_utang_payment(
    p_utang_id UUID,
    p_amount NUMERIC,
    p_payment_method TEXT DEFAULT 'cash',
    p_note TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_method TEXT := LOWER(TRIM(COALESCE(p_payment_method, 'cash')));
    v_pay NUMERIC(12, 2) := ROUND(COALESCE(p_amount, 0), 2);
    v_utang RECORD;
    v_new_paid NUMERIC(12, 2);
    v_new_balance NUMERIC(12, 2);
    v_new_status TEXT;
BEGIN
    IF v_method NOT IN ('cash', 'gcash') THEN
        v_method := 'cash';
    END IF;

    SELECT *
    INTO v_utang
    FROM public.lista_utang
    WHERE id = p_utang_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Utang record not found.';
    END IF;

    IF public.get_pos_member_role(v_utang.store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_utang.status IN ('settled', 'cancelled') OR v_utang.remaining_balance <= 0 THEN
        RAISE EXCEPTION 'This Utang account is already settled.';
    END IF;

    IF v_pay <= 0 THEN
        RAISE EXCEPTION 'Payment amount must be greater than zero.';
    END IF;

    IF v_pay > v_utang.remaining_balance THEN
        v_pay := v_utang.remaining_balance;
    END IF;

    INSERT INTO public.lista_utang_payments (
        utang_id,
        store_id,
        amount,
        payment_method,
        note,
        recorded_by
    ) VALUES (
        v_utang.id,
        v_utang.store_id,
        v_pay,
        v_method,
        NULLIF(TRIM(COALESCE(p_note, '')), ''),
        v_uid
    );

    v_new_paid := ROUND(v_utang.amount_paid + v_pay, 2);
    v_new_balance := ROUND(GREATEST(v_utang.total_credit - v_new_paid, 0), 2);
    v_new_status := CASE WHEN v_new_balance <= 0 THEN 'settled' ELSE 'partial' END;

    UPDATE public.lista_utang
    SET
        amount_paid = v_new_paid,
        remaining_balance = v_new_balance,
        status = v_new_status,
        updated_at = NOW()
    WHERE id = p_utang_id;

    RETURN jsonb_build_object(
        'utang_id', p_utang_id,
        'paid_now', v_pay,
        'amount_paid', v_new_paid,
        'remaining_balance', v_new_balance,
        'status', v_new_status
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.settle_utang_payment(UUID, NUMERIC, TEXT, TEXT) TO authenticated;

-- 7C. Record Store Expense (Owner / Manager only)
CREATE OR REPLACE FUNCTION public.add_store_expense(
    p_store_id UUID,
    p_category TEXT,
    p_amount NUMERIC,
    p_description TEXT DEFAULT '',
    p_expense_date TIMESTAMPTZ DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_amount NUMERIC(12, 2) := ROUND(COALESCE(p_amount, 0), 2);
    v_row RECORD;
BEGIN
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can record expenses.';
    END IF;

    IF v_amount <= 0 THEN
        RAISE EXCEPTION 'Expense amount must be greater than zero.';
    END IF;

    INSERT INTO public.lista_expenses (
        store_id,
        category,
        amount,
        description,
        logged_by_user_id,
        expense_date
    ) VALUES (
        p_store_id,
        COALESCE(NULLIF(TRIM(p_category), ''), 'Other'),
        v_amount,
        TRIM(COALESCE(p_description, '')),
        v_uid,
        COALESCE(p_expense_date, NOW())
    )
    RETURNING * INTO v_row;

    RETURN to_jsonb(v_row);
END;
$$;

GRANT EXECUTE ON FUNCTION public.add_store_expense(UUID, TEXT, NUMERIC, TEXT, TIMESTAMPTZ) TO authenticated;

-- 7D. Delete Store Expense (Owner / Manager only)
CREATE OR REPLACE FUNCTION public.delete_store_expense(p_expense_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_store_id UUID;
BEGIN
    SELECT store_id INTO v_store_id
    FROM public.lista_expenses
    WHERE id = p_expense_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Expense record not found.';
    END IF;

    IF public.get_pos_member_role(v_store_id) NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can delete expenses.';
    END IF;

    DELETE FROM public.lista_expenses WHERE id = p_expense_id;

    RETURN jsonb_build_object('deleted', true, 'expense_id', p_expense_id);
END;
$$;

GRANT EXECUTE ON FUNCTION public.delete_store_expense(UUID) TO authenticated;

-- ============================================================================
-- 8. POS Dashboard Summary RPC (Role-Aware Net Profit, Hourly Trend, Top Items)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_pos_dashboard_summary(
    p_store_id UUID,
    p_tz_offset_minutes INTEGER DEFAULT 480
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_can_view_financials BOOLEAN;
    v_offset INTERVAL := (COALESCE(p_tz_offset_minutes, 480)::TEXT || ' minutes')::INTERVAL;
    v_local_now TIMESTAMP := (NOW() AT TIME ZONE 'UTC') + v_offset;
    v_day_start TIMESTAMPTZ := (date_trunc('day', v_local_now) - v_offset) AT TIME ZONE 'UTC';
    v_day_end TIMESTAMPTZ := v_day_start + INTERVAL '1 day';
    v_month_start TIMESTAMPTZ := (date_trunc('month', v_local_now) - v_offset) AT TIME ZONE 'UTC';

    v_gross_sales NUMERIC(12, 2) := 0;
    v_cash_sales NUMERIC(12, 2) := 0;
    v_gcash_sales NUMERIC(12, 2) := 0;
    v_utang_sales NUMERIC(12, 2) := 0;
    v_order_count INTEGER := 0;
    v_pending_count INTEGER := 0;

    v_today_expenses NUMERIC(12, 2) := 0;
    v_month_expenses NUMERIC(12, 2) := 0;

    v_utang_total NUMERIC(12, 2) := 0;
    v_utang_accounts INTEGER := 0;

    v_low_stock_count INTEGER := 0;
    v_total_products INTEGER := 0;
    v_total_units BIGINT := 0;

    v_hourly JSONB := '[]'::jsonb;
    v_top_products JSONB := '[]'::jsonb;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_can_view_financials := v_role IN ('owner', 'manager');

    -- Today's completed sales breakdown
    SELECT
        COALESCE(SUM(total_amount), 0),
        COALESCE(SUM(CASE WHEN payment_method = 'cash' THEN total_amount ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN payment_method = 'gcash' THEN total_amount ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN payment_method = 'utang' THEN total_amount ELSE 0 END), 0),
        COUNT(*)::INTEGER
    INTO
        v_gross_sales,
        v_cash_sales,
        v_gcash_sales,
        v_utang_sales,
        v_order_count
    FROM public.pos_orders
    WHERE store_id = p_store_id
      AND status = 'completed'
      AND COALESCE(completed_at, created_at) >= v_day_start
      AND COALESCE(completed_at, created_at) < v_day_end;

    -- Pending orders queue count
    SELECT COUNT(*)::INTEGER
    INTO v_pending_count
    FROM public.pos_orders
    WHERE store_id = p_store_id
      AND status = 'pending';

    -- Active Utang collectibles
    SELECT
        COALESCE(SUM(remaining_balance), 0),
        COUNT(*)::INTEGER
    INTO v_utang_total, v_utang_accounts
    FROM public.lista_utang
    WHERE store_id = p_store_id
      AND status IN ('unpaid', 'partial')
      AND remaining_balance > 0;

    -- Inventory vitals
    SELECT
        COUNT(*)::INTEGER,
        COALESCE(SUM(GREATEST(stock_quantity, 0)), 0),
        COUNT(*) FILTER (WHERE COALESCE(stock_quantity, 0) <= COALESCE(low_stock_threshold, 10))::INTEGER
    INTO v_total_products, v_total_units, v_low_stock_count
    FROM public.products
    WHERE store_id = p_store_id;

    -- Hourly sales buckets for today
    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'hour', hr,
                'amount', hr_amount,
                'orders', hr_orders
            )
            ORDER BY hr
        ),
        '[]'::jsonb
    )
    INTO v_hourly
    FROM (
        SELECT
            EXTRACT(HOUR FROM ((COALESCE(completed_at, created_at) AT TIME ZONE 'UTC') + v_offset))::INTEGER AS hr,
            COALESCE(SUM(total_amount), 0) AS hr_amount,
            COUNT(*)::INTEGER AS hr_orders
        FROM public.pos_orders
        WHERE store_id = p_store_id
          AND status = 'completed'
          AND COALESCE(completed_at, created_at) >= v_day_start
          AND COALESCE(completed_at, created_at) < v_day_end
        GROUP BY hr
    ) h;

    -- Top 5 selling products today
    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'product_name', product_name,
                'unit', unit,
                'quantity_sold', qty_sold,
                'revenue', rev
            )
            ORDER BY qty_sold DESC, rev DESC
        ),
        '[]'::jsonb
    )
    INTO v_top_products
    FROM (
        SELECT
            oi.product_name,
            COALESCE(MAX(oi.unit), '') AS unit,
            SUM(oi.quantity)::INTEGER AS qty_sold,
            COALESCE(SUM(oi.subtotal), 0) AS rev
        FROM public.pos_order_items oi
        JOIN public.pos_orders o ON o.id = oi.order_id
        WHERE o.store_id = p_store_id
          AND o.status = 'completed'
          AND COALESCE(o.completed_at, o.created_at) >= v_day_start
          AND COALESCE(o.completed_at, o.created_at) < v_day_end
        GROUP BY oi.product_name
        ORDER BY qty_sold DESC, rev DESC
        LIMIT 5
    ) tp;

    -- Expenses & Net Profit strictly computed only for Owner / Manager
    IF v_can_view_financials THEN
        SELECT
            COALESCE(SUM(CASE WHEN expense_date >= v_day_start AND expense_date < v_day_end THEN amount ELSE 0 END), 0),
            COALESCE(SUM(amount), 0)
        INTO v_today_expenses, v_month_expenses
        FROM public.lista_expenses
        WHERE store_id = p_store_id
          AND expense_date >= v_month_start
          AND expense_date < v_day_end;
    END IF;

    RETURN jsonb_build_object(
        'user_role', v_role,
        'can_view_financials', v_can_view_financials,
        'today_gross_sales', v_gross_sales,
        'today_cash_sales', v_cash_sales,
        'today_gcash_sales', v_gcash_sales,
        'today_utang_sales', v_utang_sales,
        'today_order_count', v_order_count,
        'pending_order_count', v_pending_count,
        'today_expenses', CASE WHEN v_can_view_financials THEN v_today_expenses ELSE NULL END,
        'month_expenses', CASE WHEN v_can_view_financials THEN v_month_expenses ELSE NULL END,
        'today_net_profit', CASE WHEN v_can_view_financials THEN (v_gross_sales - v_today_expenses) ELSE NULL END,
        'active_utang_total', v_utang_total,
        'active_utang_accounts', v_utang_accounts,
        'total_product_count', v_total_products,
        'total_stock_units', v_total_units,
        'low_stock_count', v_low_stock_count,
        'hourly_sales', v_hourly,
        'top_products', v_top_products
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_dashboard_summary(UUID, INTEGER) TO authenticated;

COMMIT;
