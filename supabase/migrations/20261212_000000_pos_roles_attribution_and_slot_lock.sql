-- Migration: POS Roles Enforcement, Member Attribution, Daily 3-Hour Chart & Permanent POS Slot Lock
-- Date: December 12, 2026
-- Covers:
--   1. Schema additions: stores.default_low_stock_threshold, lista_utang.recorded_by_name & is_self_utang,
--      lista_utang_payments.recorded_by_name, lista_expenses.logged_by_name (plus safe backfill)
--   2. Strict role-enforced RLS policies on pos_orders, pos_order_items, lista_utang, lista_utang_payments, lista_expenses
--   3. Role-locked RPCs: update_product_stock, delete_pos_product, void_pos_order, delete_pending_pos_order,
--      add_manual_utang, complete_pos_order, settle_utang_payment, add_store_expense, delete_store_expense,
--      update_store_default_low_stock
--   4. Role-scoped Analytics RPCs: get_pos_dashboard_summary (with member_sales & 3-hour blocks),
--      get_pos_orders_with_items (with cashier_user_id & cashier_role), get_pos_daily_sales_chart
--   5. Anti-abuse permanent POS store slot lock in toggle_store_pos_upgrade + enriched get_owner_pos_slot_summary

BEGIN;

-- ============================================================================
-- 1. Schema Additions (Non-Breaking & Idempotent)
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'stores' AND column_name = 'default_low_stock_threshold'
    ) THEN
        ALTER TABLE public.stores ADD COLUMN default_low_stock_threshold INTEGER NOT NULL DEFAULT 10;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'lista_utang' AND column_name = 'recorded_by_name'
    ) THEN
        ALTER TABLE public.lista_utang ADD COLUMN recorded_by_name TEXT NOT NULL DEFAULT '';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'lista_utang' AND column_name = 'is_self_utang'
    ) THEN
        ALTER TABLE public.lista_utang ADD COLUMN is_self_utang BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'lista_utang_payments' AND column_name = 'recorded_by_name'
    ) THEN
        ALTER TABLE public.lista_utang_payments ADD COLUMN recorded_by_name TEXT NOT NULL DEFAULT '';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'lista_expenses' AND column_name = 'logged_by_name'
    ) THEN
        ALTER TABLE public.lista_expenses ADD COLUMN logged_by_name TEXT NOT NULL DEFAULT '';
    END IF;
END $$;

-- Backfill existing attribution names cleanly from app_users
UPDATE public.lista_utang u
SET recorded_by_name = COALESCE(NULLIF(TRIM(a.name), ''), a.email, 'Staff')
FROM public.app_users a
WHERE u.created_by = a.id
  AND TRIM(COALESCE(u.recorded_by_name, '')) = '';

UPDATE public.lista_utang_payments p
SET recorded_by_name = COALESCE(NULLIF(TRIM(a.name), ''), a.email, 'Staff')
FROM public.app_users a
WHERE p.recorded_by = a.id
  AND TRIM(COALESCE(p.recorded_by_name, '')) = '';

UPDATE public.lista_expenses e
SET logged_by_name = COALESCE(NULLIF(TRIM(a.name), ''), a.email, 'Staff')
FROM public.app_users a
WHERE e.logged_by_user_id = a.id
  AND TRIM(COALESCE(e.logged_by_name, '')) = '';

-- ============================================================================
-- 2. Helper: Tamper-Proof Display Name Lookup via auth.uid()
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_current_user_display_name()
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
STABLE
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_name TEXT;
BEGIN
    IF v_uid IS NULL THEN
        RETURN 'Staff';
    END IF;

    SELECT COALESCE(NULLIF(TRIM(name), ''), email, 'Staff')
    INTO v_name
    FROM public.app_users
    WHERE id = v_uid;

    RETURN COALESCE(NULLIF(TRIM(v_name), ''), 'Staff');
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_current_user_display_name() TO authenticated;

-- ============================================================================
-- 3. Strict Role-Enforced Row Level Security (RLS)
-- ============================================================================

-- pos_orders: Owner sees whole store; Manager & Sales Staff see own completed/cancelled + store pending orders
DROP POLICY IF EXISTS pos_orders_member_select ON public.pos_orders;
CREATE POLICY pos_orders_member_select ON public.pos_orders
    FOR SELECT TO authenticated
    USING (
        public.get_pos_member_role(store_id) = 'owner'
        OR (
            public.get_pos_member_role(store_id) IN ('manager', 'employee')
            AND (status = 'pending' OR cashier_user_id = auth.uid())
        )
    );

DROP POLICY IF EXISTS pos_orders_member_insert ON public.pos_orders;
CREATE POLICY pos_orders_member_insert ON public.pos_orders
    FOR INSERT TO authenticated
    WITH CHECK (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS pos_orders_member_update ON public.pos_orders;
CREATE POLICY pos_orders_member_update ON public.pos_orders
    FOR UPDATE TO authenticated
    USING (
        public.get_pos_member_role(store_id) = 'owner'
        OR (public.get_pos_member_role(store_id) IN ('manager', 'employee') AND status = 'pending')
    )
    WITH CHECK (
        public.get_pos_member_role(store_id) = 'owner'
        OR public.get_pos_member_role(store_id) IN ('manager', 'employee')
    );

DROP POLICY IF EXISTS pos_orders_member_delete ON public.pos_orders;
CREATE POLICY pos_orders_member_delete ON public.pos_orders
    FOR DELETE TO authenticated
    USING (
        public.get_pos_member_role(store_id) = 'owner'
        OR (public.get_pos_member_role(store_id) = 'manager' AND status = 'pending')
        OR (public.get_pos_member_role(store_id) = 'employee' AND status = 'pending' AND cashier_user_id = auth.uid())
    );

-- pos_order_items: mirrors pos_orders visibility
DROP POLICY IF EXISTS pos_order_items_member_all ON public.pos_order_items;
CREATE POLICY pos_order_items_member_all ON public.pos_order_items
    FOR ALL TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.pos_orders o
            WHERE o.id = pos_order_items.order_id
              AND (
                  public.get_pos_member_role(o.store_id) = 'owner'
                  OR (
                      public.get_pos_member_role(o.store_id) IN ('manager', 'employee')
                      AND (o.status = 'pending' OR o.cashier_user_id = auth.uid())
                  )
              )
        )
    )
    WITH CHECK (
        EXISTS (
            SELECT 1 FROM public.pos_orders o
            WHERE o.id = pos_order_items.order_id
              AND public.get_pos_member_role(o.store_id) IS NOT NULL
        )
    );

-- lista_utang: all members can view & add; Owner updates any; Manager updates customer utang only; Owner only deletes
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
    USING (
        public.get_pos_member_role(store_id) = 'owner'
        OR (public.get_pos_member_role(store_id) = 'manager' AND COALESCE(is_self_utang, FALSE) = FALSE)
    )
    WITH CHECK (
        public.get_pos_member_role(store_id) = 'owner'
        OR (public.get_pos_member_role(store_id) = 'manager' AND COALESCE(is_self_utang, FALSE) = FALSE)
    );

DROP POLICY IF EXISTS lista_utang_manager_delete ON public.lista_utang;
CREATE POLICY lista_utang_manager_delete ON public.lista_utang
    FOR DELETE TO authenticated
    USING (public.get_pos_member_role(store_id) = 'owner');

-- lista_utang_payments: all members can view; Owner inserts any; Manager inserts only on non-self utang
DROP POLICY IF EXISTS lista_utang_payments_member_select ON public.lista_utang_payments;
CREATE POLICY lista_utang_payments_member_select ON public.lista_utang_payments
    FOR SELECT TO authenticated
    USING (public.get_pos_member_role(store_id) IS NOT NULL);

DROP POLICY IF EXISTS lista_utang_payments_member_insert ON public.lista_utang_payments;
CREATE POLICY lista_utang_payments_member_insert ON public.lista_utang_payments
    FOR INSERT TO authenticated
    WITH CHECK (
        public.get_pos_member_role(store_id) = 'owner'
        OR (
            public.get_pos_member_role(store_id) = 'manager'
            AND EXISTS (
                SELECT 1 FROM public.lista_utang u
                WHERE u.id = utang_id
                  AND u.store_id = lista_utang_payments.store_id
                  AND COALESCE(u.is_self_utang, FALSE) = FALSE
            )
        )
    );

-- lista_expenses: STRICTLY Owner & Manager for SELECT/INSERT; Owner ONLY for UPDATE/DELETE (Sales Staff completely blocked)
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
    USING (public.get_pos_member_role(store_id) = 'owner')
    WITH CHECK (public.get_pos_member_role(store_id) = 'owner');

DROP POLICY IF EXISTS lista_expenses_manager_delete ON public.lista_expenses;
CREATE POLICY lista_expenses_manager_delete ON public.lista_expenses
    FOR DELETE TO authenticated
    USING (public.get_pos_member_role(store_id) = 'owner');

-- ============================================================================
-- 4. Store Default Low Stock & Inventory Role Lock RPCs
-- ============================================================================

-- 4A. Owner-only default low stock alert setting (with optional apply-to-existing products)
CREATE OR REPLACE FUNCTION public.update_store_default_low_stock(
    p_store_id UUID,
    p_threshold INTEGER,
    p_apply_to_existing BOOLEAN DEFAULT FALSE
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_safe_threshold INTEGER := GREATEST(COALESCE(p_threshold, 10), 0);
    v_updated_count INTEGER := 0;
BEGIN
    IF v_role <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can update store POS settings.';
    END IF;

    UPDATE public.stores
    SET default_low_stock_threshold = v_safe_threshold,
        updated_at = NOW()
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    IF COALESCE(p_apply_to_existing, FALSE) THEN
        UPDATE public.products
        SET low_stock_threshold = v_safe_threshold,
            updated_at = NOW()
        WHERE store_id = p_store_id;

        GET DIAGNOSTICS v_updated_count = ROW_COUNT;
    END IF;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'default_low_stock_threshold', v_safe_threshold,
        'applied_to_existing', COALESCE(p_apply_to_existing, FALSE),
        'updated_products', v_updated_count
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.update_store_default_low_stock(UUID, INTEGER, BOOLEAN) TO authenticated;

-- 4B. Update product stock: strictly Owner & Manager only (blocks Sales Staff)
CREATE OR REPLACE FUNCTION public.update_product_stock(
    p_product_id UUID,
    p_new_stock INTEGER,
    p_low_threshold INTEGER DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_row RECORD;
    v_role TEXT;
    v_safe_stock INTEGER;
    v_safe_low INTEGER;
BEGIN
    SELECT store_id, low_stock_threshold
    INTO v_row
    FROM public.products
    WHERE id = p_product_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Product not found.';
    END IF;

    v_role := public.get_pos_member_role(v_row.store_id);
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can update inventory.';
    END IF;

    v_safe_stock := GREATEST(COALESCE(p_new_stock, 0), 0);
    v_safe_low := GREATEST(COALESCE(p_low_threshold, v_row.low_stock_threshold, 10), 0);

    UPDATE public.products
    SET
        stock_quantity = v_safe_stock,
        low_stock_threshold = v_safe_low,
        updated_at = NOW()
    WHERE id = p_product_id;

    RETURN jsonb_build_object(
        'product_id', p_product_id,
        'stock_quantity', v_safe_stock,
        'low_stock_threshold', v_safe_low
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.update_product_stock(UUID, INTEGER, INTEGER) TO authenticated;

-- 4C. Owner-only POS product delete helper
CREATE OR REPLACE FUNCTION public.delete_pos_product(p_product_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_store_id UUID;
    v_role TEXT;
BEGIN
    SELECT store_id INTO v_store_id
    FROM public.products
    WHERE id = p_product_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Product not found.';
    END IF;

    v_role := public.get_pos_member_role(v_store_id);
    IF v_role <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can delete products.';
    END IF;

    DELETE FROM public.products WHERE id = p_product_id;

    RETURN jsonb_build_object('deleted', true, 'product_id', p_product_id);
END;
$$;

GRANT EXECUTE ON FUNCTION public.delete_pos_product(UUID) TO authenticated;

-- ============================================================================
-- 5. Orders, Pending Queue & Void RPCs (Strict Role Enforcement + Attribution)
-- ============================================================================

-- 5A. Delete Pending Order: Owner/Manager can delete any pending; Sales Staff can delete OWN pending only
CREATE OR REPLACE FUNCTION public.delete_pending_pos_order(p_order_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_order RECORD;
    v_role TEXT;
BEGIN
    SELECT id, store_id, status, cashier_user_id
    INTO v_order
    FROM public.pos_orders
    WHERE id = p_order_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Pending order not found.';
    END IF;

    v_role := public.get_pos_member_role(v_order.store_id);
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_order.status <> 'pending' THEN
        RAISE EXCEPTION 'Only pending orders can be deleted.';
    END IF;

    IF v_role = 'employee' AND v_order.cashier_user_id IS DISTINCT FROM v_uid THEN
        RAISE EXCEPTION 'You can only delete your own pending orders.';
    END IF;

    DELETE FROM public.pos_orders WHERE id = p_order_id;

    RETURN jsonb_build_object('deleted', true, 'order_id', p_order_id);
END;
$$;

GRANT EXECUTE ON FUNCTION public.delete_pending_pos_order(UUID) TO authenticated;

-- 5B. Complete Checkout RPC: stamps recorded_by_name & is_self_utang=false on auto-created Utang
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

    v_cashier_name := public.get_current_user_display_name();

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
            v_cashier_name,
            v_customer_clean,
            v_phone_clean,
            p_customer_user_id,
            v_method,
            v_ref_clean,
            'pending'
        )
        RETURNING id INTO v_order_id;
    END IF;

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
        v_tendered := 0;
        v_change := 0;
    END IF;

    UPDATE public.pos_orders
    SET
        client_order_uuid = COALESCE(client_order_uuid, v_client_uuid),
        cashier_user_id = v_uid,
        cashier_name = v_cashier_name,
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

    IF v_method = 'utang' THEN
        INSERT INTO public.lista_utang (
            store_id,
            order_id,
            customer_name,
            customer_phone,
            customer_user_id,
            is_suki,
            is_self_utang,
            note,
            total_credit,
            amount_paid,
            remaining_balance,
            status,
            created_by,
            recorded_by_name,
            created_at,
            updated_at
        ) VALUES (
            p_store_id,
            v_order_id,
            v_customer_clean,
            v_phone_clean,
            p_customer_user_id,
            COALESCE(p_is_suki, p_customer_user_id IS NOT NULL),
            FALSE,
            'POS Order ' || v_order_number,
            v_total,
            0,
            v_total,
            'unpaid',
            v_uid,
            v_cashier_name,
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
        'cashier_name', v_cashier_name,
        'status', 'completed',
        'completed_at', v_completed_ts,
        'utang_id', v_utang_id,
        'already_synced', false
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.complete_pos_order(UUID, TEXT, UUID, TEXT, NUMERIC, TEXT, TEXT, TEXT, UUID, BOOLEAN, JSONB, TIMESTAMPTZ) TO authenticated;

-- 5C. Void Completed Order: strictly OWNER ONLY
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
    IF v_role <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can void completed orders.';
    END IF;

    IF v_order.status <> 'completed' THEN
        RAISE EXCEPTION 'Only completed orders can be voided.';
    END IF;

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

-- 5D. Fetch POS Orders with Items (Role-scoped + includes cashier_user_id & cashier_role)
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
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_safe_limit INTEGER := LEAST(GREATEST(COALESCE(p_limit, 100), 1), 500);
    v_status_clean TEXT := NULLIF(LOWER(TRIM(COALESCE(p_status, ''))), '');
    v_result JSONB;
BEGIN
    IF v_role IS NULL THEN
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
                'cashier_user_id', o.cashier_user_id,
                'cashier_name', o.cashier_name,
                'cashier_role', COALESCE(
                    LOWER(TRIM(sm.role)),
                    CASE WHEN o.cashier_user_id IS NOT NULL AND o.cashier_user_id = s.billing_owner_id THEN 'owner' ELSE 'employee' END
                ),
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
        LEFT JOIN public.stores s ON s.id = o.store_id
        LEFT JOIN public.store_members sm
            ON sm.store_id = o.store_id
           AND sm.user_id = o.cashier_user_id
        WHERE o.store_id = p_store_id
          AND (v_status_clean IS NULL OR o.status = v_status_clean)
          AND (
              v_role = 'owner'
              OR o.status = 'pending'
              OR o.cashier_user_id = v_uid
          )
        ORDER BY COALESCE(o.completed_at, o.created_at) DESC
        LIMIT v_safe_limit
    ) sub;

    RETURN v_result;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_orders_with_items(UUID, TEXT, INTEGER) TO authenticated;

-- ============================================================================
-- 6. Lista Utang & Expenses RPCs (Strict Role Rules + Anti-Collusion + Attribution)
-- ============================================================================

-- 6A. Add Manual Utang (supports Customer Utang & Staff/Manager/Owner Own Self-Utang)
DROP FUNCTION IF EXISTS public.add_manual_utang(UUID, TEXT, TEXT, UUID, BOOLEAN, NUMERIC, TEXT);
DROP FUNCTION IF EXISTS public.add_manual_utang(UUID, TEXT, TEXT, UUID, BOOLEAN, NUMERIC, TEXT, BOOLEAN);

CREATE OR REPLACE FUNCTION public.add_manual_utang(
    p_store_id UUID,
    p_customer_name TEXT DEFAULT NULL,
    p_customer_phone TEXT DEFAULT NULL,
    p_customer_user_id UUID DEFAULT NULL,
    p_is_suki BOOLEAN DEFAULT FALSE,
    p_amount NUMERIC DEFAULT 0,
    p_note TEXT DEFAULT NULL,
    p_is_self_utang BOOLEAN DEFAULT FALSE
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_recorder_name TEXT;
    v_self BOOLEAN := COALESCE(p_is_self_utang, FALSE);
    v_borrower_name TEXT;
    v_borrower_uid UUID;
    v_is_suki BOOLEAN;
    v_amount NUMERIC(12, 2) := ROUND(COALESCE(p_amount, 0), 2);
    v_row RECORD;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    IF v_amount <= 0 THEN
        RAISE EXCEPTION 'Utang amount must be greater than zero.';
    END IF;

    v_recorder_name := public.get_current_user_display_name();

    IF v_self THEN
        v_borrower_name := v_recorder_name;
        v_borrower_uid := v_uid;
        v_is_suki := FALSE;
    ELSE
        v_borrower_name := NULLIF(TRIM(COALESCE(p_customer_name, '')), '');
        IF v_borrower_name IS NULL THEN
            RAISE EXCEPTION 'Customer name is required.';
        END IF;
        v_borrower_uid := p_customer_user_id;
        v_is_suki := COALESCE(p_is_suki, p_customer_user_id IS NOT NULL);
    END IF;

    INSERT INTO public.lista_utang (
        store_id,
        customer_name,
        customer_phone,
        customer_user_id,
        is_suki,
        is_self_utang,
        note,
        total_credit,
        amount_paid,
        remaining_balance,
        status,
        created_by,
        recorded_by_name
    ) VALUES (
        p_store_id,
        v_borrower_name,
        NULLIF(TRIM(COALESCE(p_customer_phone, '')), ''),
        v_borrower_uid,
        v_is_suki,
        v_self,
        NULLIF(TRIM(COALESCE(p_note, '')), ''),
        v_amount,
        0,
        v_amount,
        'unpaid',
        v_uid,
        v_recorder_name
    )
    RETURNING * INTO v_row;

    RETURN to_jsonb(v_row);
END;
$$;

GRANT EXECUTE ON FUNCTION public.add_manual_utang(UUID, TEXT, TEXT, UUID, BOOLEAN, NUMERIC, TEXT, BOOLEAN) TO authenticated;

-- 6B. Settle Utang Payment: Owner settles any; Manager settles Customer Utang only (Self-Utang is Owner-only); Sales Staff blocked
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
    v_role TEXT;
    v_recorder_name TEXT;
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

    v_role := public.get_pos_member_role(v_utang.store_id);
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can mark utang as paid.';
    END IF;

    IF COALESCE(v_utang.is_self_utang, FALSE) = TRUE AND v_role <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can mark staff or manager utang as paid.';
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

    v_recorder_name := public.get_current_user_display_name();

    INSERT INTO public.lista_utang_payments (
        utang_id,
        store_id,
        amount,
        payment_method,
        note,
        recorded_by,
        recorded_by_name
    ) VALUES (
        v_utang.id,
        v_utang.store_id,
        v_pay,
        v_method,
        NULLIF(TRIM(COALESCE(p_note, '')), ''),
        v_uid,
        v_recorder_name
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

-- 6C. Add Store Expense: strictly Owner & Manager only (auto-stamps logged_by_name; blocks Sales Staff)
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
    v_logger_name TEXT;
    v_row RECORD;
BEGIN
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can record expenses.';
    END IF;

    IF v_amount <= 0 THEN
        RAISE EXCEPTION 'Expense amount must be greater than zero.';
    END IF;

    v_logger_name := public.get_current_user_display_name();

    INSERT INTO public.lista_expenses (
        store_id,
        category,
        amount,
        description,
        logged_by_user_id,
        logged_by_name,
        expense_date
    ) VALUES (
        p_store_id,
        COALESCE(NULLIF(TRIM(p_category), ''), 'Other'),
        v_amount,
        TRIM(COALESCE(p_description, '')),
        v_uid,
        v_logger_name,
        COALESCE(p_expense_date, NOW())
    )
    RETURNING * INTO v_row;

    RETURN to_jsonb(v_row);
END;
$$;

GRANT EXECUTE ON FUNCTION public.add_store_expense(UUID, TEXT, NUMERIC, TEXT, TIMESTAMPTZ) TO authenticated;

-- 6D. Delete Store Expense: strictly OWNER ONLY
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

    IF public.get_pos_member_role(v_store_id) <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can delete store expenses.';
    END IF;

    DELETE FROM public.lista_expenses WHERE id = p_expense_id;

    RETURN jsonb_build_object('deleted', true, 'expense_id', p_expense_id);
END;
$$;

GRANT EXECUTE ON FUNCTION public.delete_store_expense(UUID) TO authenticated;

-- ============================================================================
-- 7. Role-Scoped Dashboard Summary & Daily 3-Hour Bar Chart RPCs
-- ============================================================================

-- 7A. Dashboard Summary: Owner sees whole store + Net Profit + Member Sales; Manager & Sales Staff see OWN sales only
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
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_is_owner BOOLEAN;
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
    v_default_low_stock INTEGER := 10;

    v_hourly JSONB := '[]'::jsonb;
    v_three_hour JSONB := '[]'::jsonb;
    v_top_products JSONB := '[]'::jsonb;
    v_member_sales JSONB := '[]'::jsonb;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_is_owner := (v_role = 'owner');

    SELECT COALESCE(default_low_stock_threshold, 10)
    INTO v_default_low_stock
    FROM public.stores
    WHERE id = p_store_id;

    -- Today's completed sales (Owner = whole store; Manager & Sales Staff = own sales only)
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
      AND COALESCE(completed_at, created_at) < v_day_end
      AND (v_is_owner OR cashier_user_id = v_uid);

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

    -- Store inventory summary
    SELECT
        COUNT(*)::INTEGER,
        COALESCE(SUM(GREATEST(stock_quantity, 0)), 0),
        COUNT(*) FILTER (WHERE COALESCE(stock_quantity, 0) <= COALESCE(low_stock_threshold, 10))::INTEGER
    INTO v_total_products, v_total_units, v_low_stock_count
    FROM public.products
    WHERE store_id = p_store_id;

    -- Hourly sales buckets (role-scoped)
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
          AND (v_is_owner OR cashier_user_id = v_uid)
        GROUP BY hr
    ) h;

    -- 8 Three-Hour Blocks (0..7, role-scoped)
    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'block_index', gs.blk,
                'start_hour', gs.blk * 3,
                'end_hour', (gs.blk + 1) * 3,
                'amount', COALESCE(agg.blk_amount, 0),
                'orders', COALESCE(agg.blk_orders, 0)
            )
            ORDER BY gs.blk
        ),
        '[]'::jsonb
    )
    INTO v_three_hour
    FROM generate_series(0, 7) AS gs(blk)
    LEFT JOIN (
        SELECT
            FLOOR(EXTRACT(HOUR FROM ((COALESCE(completed_at, created_at) AT TIME ZONE 'UTC') + v_offset)) / 3.0)::INTEGER AS blk,
            COALESCE(SUM(total_amount), 0) AS blk_amount,
            COUNT(*)::INTEGER AS blk_orders
        FROM public.pos_orders
        WHERE store_id = p_store_id
          AND status = 'completed'
          AND COALESCE(completed_at, created_at) >= v_day_start
          AND COALESCE(completed_at, created_at) < v_day_end
          AND (v_is_owner OR cashier_user_id = v_uid)
        GROUP BY blk
    ) agg ON agg.blk = gs.blk;

    -- Top 5 selling products today (role-scoped)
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
          AND (v_is_owner OR o.cashier_user_id = v_uid)
        GROUP BY oi.product_name
        ORDER BY qty_sold DESC, rev DESC
        LIMIT 5
    ) tp;

    -- Expenses, Net Profit & Sales by Member: strictly OWNER ONLY
    IF v_is_owner THEN
        SELECT
            COALESCE(SUM(CASE WHEN expense_date >= v_day_start AND expense_date < v_day_end THEN amount ELSE 0 END), 0),
            COALESCE(SUM(amount), 0)
        INTO v_today_expenses, v_month_expenses
        FROM public.lista_expenses
        WHERE store_id = p_store_id
          AND expense_date >= v_month_start
          AND expense_date < v_day_end;

        SELECT COALESCE(
            jsonb_agg(
                jsonb_build_object(
                    'user_id', ms.uid,
                    'name', ms.member_name,
                    'role', ms.member_role,
                    'order_count', ms.ord_count,
                    'total_sales', ms.tot_sales
                )
                ORDER BY ms.tot_sales DESC, ms.member_name ASC
            ),
            '[]'::jsonb
        )
        INTO v_member_sales
        FROM (
            SELECT
                o.cashier_user_id AS uid,
                COALESCE(NULLIF(TRIM(MAX(o.cashier_name)), ''), NULLIF(TRIM(MAX(u.name)), ''), 'Staff') AS member_name,
                COALESCE(
                    LOWER(TRIM(MAX(sm.role))),
                    CASE WHEN BOOL_OR(o.cashier_user_id = s.billing_owner_id) THEN 'owner' ELSE 'employee' END
                ) AS member_role,
                COUNT(*)::INTEGER AS ord_count,
                COALESCE(SUM(o.total_amount), 0) AS tot_sales
            FROM public.pos_orders o
            LEFT JOIN public.stores s ON s.id = o.store_id
            LEFT JOIN public.app_users u ON u.id = o.cashier_user_id
            LEFT JOIN public.store_members sm
                ON sm.store_id = o.store_id
               AND sm.user_id = o.cashier_user_id
            WHERE o.store_id = p_store_id
              AND o.status = 'completed'
              AND COALESCE(o.completed_at, o.created_at) >= v_day_start
              AND COALESCE(o.completed_at, o.created_at) < v_day_end
            GROUP BY o.cashier_user_id
        ) ms;
    END IF;

    RETURN jsonb_build_object(
        'user_role', v_role,
        'can_view_financials', v_is_owner,
        'today_gross_sales', v_gross_sales,
        'today_cash_sales', v_cash_sales,
        'today_gcash_sales', v_gcash_sales,
        'today_utang_sales', v_utang_sales,
        'today_order_count', v_order_count,
        'pending_order_count', v_pending_count,
        'today_expenses', CASE WHEN v_is_owner THEN v_today_expenses ELSE NULL END,
        'month_expenses', CASE WHEN v_is_owner THEN v_month_expenses ELSE NULL END,
        'today_net_profit', CASE WHEN v_is_owner THEN (v_gross_sales - v_today_expenses) ELSE NULL END,
        'active_utang_total', v_utang_total,
        'active_utang_accounts', v_utang_accounts,
        'total_product_count', v_total_products,
        'total_stock_units', v_total_units,
        'low_stock_count', v_low_stock_count,
        'default_low_stock_threshold', v_default_low_stock,
        'hourly_sales', v_hourly,
        'three_hour_sales', v_three_hour,
        'top_products', v_top_products,
        'member_sales', v_member_sales
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_dashboard_summary(UUID, INTEGER) TO authenticated;

-- 7B. Daily 3-Hour Bar Chart RPC for any specific date (Role-scoped + Owner Member Filter)
CREATE OR REPLACE FUNCTION public.get_pos_daily_sales_chart(
    p_store_id UUID,
    p_target_date DATE DEFAULT NULL,
    p_tz_offset_minutes INTEGER DEFAULT 480,
    p_member_user_id UUID DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_is_owner BOOLEAN;
    v_filter_uid UUID;
    v_offset INTERVAL := (COALESCE(p_tz_offset_minutes, 480)::TEXT || ' minutes')::INTERVAL;
    v_local_today DATE := ((NOW() AT TIME ZONE 'UTC') + v_offset)::DATE;
    v_target_date DATE := COALESCE(p_target_date, v_local_today);
    v_day_start TIMESTAMPTZ := ((v_target_date::TIMESTAMP) - v_offset) AT TIME ZONE 'UTC';
    v_day_end TIMESTAMPTZ := v_day_start + INTERVAL '1 day';

    v_total_sales NUMERIC(12, 2) := 0;
    v_order_count INTEGER := 0;
    v_buckets JSONB := '[]'::jsonb;
    v_members JSONB := '[]'::jsonb;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_is_owner := (v_role = 'owner');
    -- Non-owners are strictly locked to their own user ID regardless of p_member_user_id
    IF v_is_owner THEN
        v_filter_uid := p_member_user_id;
    ELSE
        v_filter_uid := v_uid;
    END IF;

    SELECT
        COALESCE(SUM(total_amount), 0),
        COUNT(*)::INTEGER
    INTO v_total_sales, v_order_count
    FROM public.pos_orders
    WHERE store_id = p_store_id
      AND status = 'completed'
      AND COALESCE(completed_at, created_at) >= v_day_start
      AND COALESCE(completed_at, created_at) < v_day_end
      AND (v_filter_uid IS NULL OR cashier_user_id = v_filter_uid);

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'block_index', gs.blk,
                'start_hour', gs.blk * 3,
                'end_hour', (gs.blk + 1) * 3,
                'amount', COALESCE(agg.blk_amount, 0),
                'orders', COALESCE(agg.blk_orders, 0)
            )
            ORDER BY gs.blk
        ),
        '[]'::jsonb
    )
    INTO v_buckets
    FROM generate_series(0, 7) AS gs(blk)
    LEFT JOIN (
        SELECT
            FLOOR(EXTRACT(HOUR FROM ((COALESCE(completed_at, created_at) AT TIME ZONE 'UTC') + v_offset)) / 3.0)::INTEGER AS blk,
            COALESCE(SUM(total_amount), 0) AS blk_amount,
            COUNT(*)::INTEGER AS blk_orders
        FROM public.pos_orders
        WHERE store_id = p_store_id
          AND status = 'completed'
          AND COALESCE(completed_at, created_at) >= v_day_start
          AND COALESCE(completed_at, created_at) < v_day_end
          AND (v_filter_uid IS NULL OR cashier_user_id = v_filter_uid)
        GROUP BY blk
    ) agg ON agg.blk = gs.blk;

    -- Owner gets list of store members with their sales on this day for filter chips
    IF v_is_owner THEN
        SELECT COALESCE(
            jsonb_agg(
                jsonb_build_object(
                    'user_id', m.user_id,
                    'name', m.member_name,
                    'role', m.member_role,
                    'order_count', m.ord_count,
                    'total_sales', m.tot_sales
                )
                ORDER BY m.tot_sales DESC, m.member_name ASC
            ),
            '[]'::jsonb
        )
        INTO v_members
        FROM (
            SELECT
                sm.user_id,
                COALESCE(NULLIF(TRIM(u.name), ''), u.email, 'Staff') AS member_name,
                LOWER(TRIM(sm.role)) AS member_role,
                COALESCE(ord.ord_count, 0)::INTEGER AS ord_count,
                COALESCE(ord.tot_sales, 0) AS tot_sales
            FROM public.store_members sm
            LEFT JOIN public.app_users u ON u.id = sm.user_id
            LEFT JOIN (
                SELECT
                    cashier_user_id,
                    COUNT(*)::INTEGER AS ord_count,
                    COALESCE(SUM(total_amount), 0) AS tot_sales
                FROM public.pos_orders
                WHERE store_id = p_store_id
                  AND status = 'completed'
                  AND COALESCE(completed_at, created_at) >= v_day_start
                  AND COALESCE(completed_at, created_at) < v_day_end
                GROUP BY cashier_user_id
            ) ord ON ord.cashier_user_id = sm.user_id
            WHERE sm.store_id = p_store_id
        ) m;
    END IF;

    RETURN jsonb_build_object(
        'target_date', TO_CHAR(v_target_date, 'YYYY-MM-DD'),
        'total_sales', v_total_sales,
        'order_count', v_order_count,
        'buckets', v_buckets,
        'members', v_members
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_daily_sales_chart(UUID, DATE, INTEGER, UUID) TO authenticated;

-- ============================================================================
-- 8. Anti-Abuse Permanent POS Store Slot Lock
-- ============================================================================
CREATE OR REPLACE FUNCTION public.toggle_store_pos_upgrade(
    p_store_id UUID,
    p_enable BOOLEAN
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_user_id UUID := auth.uid();
    v_is_admin BOOLEAN := public.is_admin();
    v_is_owner BOOLEAN;
    v_owner_id UUID;
    v_already_upgraded BOOLEAN := FALSE;
    v_tier TEXT;
    v_expires TIMESTAMPTZ;
    v_effective_tier TEXT;
    v_max_pos INT;
    v_other_upgraded INT;
    v_final_upgraded INT;
BEGIN
    IF v_user_id IS NULL THEN
        RAISE EXCEPTION 'Not authenticated.';
    END IF;

    -- Permanent anti-abuse slot lock: owners cannot downgrade or unassign an upgraded store
    IF NOT COALESCE(p_enable, FALSE) AND NOT v_is_admin THEN
        RAISE EXCEPTION 'Upgraded POS stores cannot be downgraded or moved to another store.';
    END IF;

    SELECT EXISTS (
        SELECT 1 FROM public.store_members
        WHERE store_id = p_store_id AND user_id = v_user_id AND role = 'owner'
    ) INTO v_is_owner;

    IF NOT v_is_owner AND NOT v_is_admin THEN
        RAISE EXCEPTION 'Only store owners can manage POS store upgrades.';
    END IF;

    SELECT COALESCE(billing_owner_id, v_user_id), COALESCE(is_pos_upgraded, FALSE)
    INTO v_owner_id, v_already_upgraded
    FROM public.stores
    WHERE id = p_store_id;

    IF v_owner_id IS NULL THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    SELECT LOWER(COALESCE(subscription_tier, 'free')), subscription_expires_at
    INTO v_tier, v_expires
    FROM public.app_users
    WHERE id = v_owner_id;

    IF v_tier <> 'free' AND v_expires IS NOT NULL AND v_expires <= NOW() THEN
        v_effective_tier := 'free';
    ELSE
        v_effective_tier := COALESCE(v_tier, 'free');
    END IF;

    SELECT COALESCE(max_pos_stores, 0) INTO v_max_pos
    FROM public.subscription_tiers
    WHERE tier_id = v_effective_tier;

    v_max_pos := COALESCE(v_max_pos, 0);

    IF p_enable THEN
        IF v_max_pos <= 0 THEN
            RAISE EXCEPTION 'Your current plan (%) does not include Upgraded POS Store slots. Upgrade to a VIP plan first.', UPPER(v_effective_tier);
        END IF;

        IF NOT v_already_upgraded THEN
            SELECT COUNT(*) INTO v_other_upgraded
            FROM public.stores
            WHERE (billing_owner_id = v_owner_id
                   OR id IN (SELECT store_id FROM public.store_members WHERE user_id = v_owner_id AND role = 'owner'))
              AND is_pos_upgraded = true
              AND id <> p_store_id;

            IF v_max_pos < 999999 AND v_other_upgraded >= v_max_pos THEN
                RAISE EXCEPTION 'All POS store slots are used (%/%). Upgrade your VIP plan to add more branches.', v_other_upgraded, v_max_pos;
            END IF;

            UPDATE public.stores
            SET is_pos_upgraded = true,
                pos_upgraded_at = COALESCE(pos_upgraded_at, NOW()),
                billing_owner_id = v_owner_id,
                updated_at = NOW()
            WHERE id = p_store_id;
        END IF;
    ELSE
        -- Admin-only downgrade path
        UPDATE public.stores
        SET is_pos_upgraded = false,
            updated_at = NOW()
        WHERE id = p_store_id;
    END IF;

    SELECT COUNT(*) INTO v_final_upgraded
    FROM public.stores
    WHERE (billing_owner_id = v_owner_id
           OR id IN (SELECT store_id FROM public.store_members WHERE user_id = v_owner_id AND role = 'owner'))
      AND is_pos_upgraded = true;

    RETURN jsonb_build_object(
        'success', true,
        'store_id', p_store_id,
        'is_pos_upgraded', p_enable,
        'tier_id', v_effective_tier,
        'max_pos_stores', v_max_pos,
        'upgraded_count', v_final_upgraded,
        'remaining_slots', CASE WHEN v_max_pos >= 999999 THEN 999999 ELSE GREATEST(v_max_pos - v_final_upgraded, 0) END,
        'is_unlimited', (v_max_pos >= 999999)
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.toggle_store_pos_upgrade(UUID, BOOLEAN) TO authenticated;

-- Enrich get_owner_pos_slot_summary with store type for the 2-Step Guided Upgrade confirmation card
CREATE OR REPLACE FUNCTION public.get_owner_pos_slot_summary()
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_user_id UUID := auth.uid();
    v_tier TEXT;
    v_expires TIMESTAMPTZ;
    v_effective_tier TEXT;
    v_max_pos INT;
    v_upgraded_count INT;
    v_stores JSONB;
BEGIN
    IF v_user_id IS NULL THEN
        RAISE EXCEPTION 'Not authenticated.';
    END IF;

    SELECT LOWER(COALESCE(subscription_tier, 'free')), subscription_expires_at
    INTO v_tier, v_expires
    FROM public.app_users
    WHERE id = v_user_id;

    IF v_tier <> 'free' AND v_expires IS NOT NULL AND v_expires <= NOW() THEN
        v_effective_tier := 'free';
    ELSE
        v_effective_tier := COALESCE(v_tier, 'free');
    END IF;

    SELECT COALESCE(max_pos_stores, 0) INTO v_max_pos
    FROM public.subscription_tiers
    WHERE tier_id = v_effective_tier;

    v_max_pos := COALESCE(v_max_pos, 0);

    SELECT
        COUNT(*) FILTER (WHERE s.is_pos_upgraded = true),
        COALESCE(jsonb_agg(
            jsonb_build_object(
                'id', s.id,
                'name', s.name,
                'branch', s.branch,
                'type', s.type,
                'is_pos_upgraded', s.is_pos_upgraded,
                'pos_upgraded_at', s.pos_upgraded_at
            ) ORDER BY s.is_pos_upgraded DESC, s.created_at ASC
        ), '[]'::jsonb)
    INTO v_upgraded_count, v_stores
    FROM public.stores s
    WHERE (s.billing_owner_id = v_user_id
           OR s.id IN (SELECT store_id FROM public.store_members WHERE user_id = v_user_id AND role = 'owner'))
      AND COALESCE(s.is_standard_store, false) = false;

    RETURN jsonb_build_object(
        'tier_id', v_effective_tier,
        'max_pos_stores', v_max_pos,
        'upgraded_count', COALESCE(v_upgraded_count, 0),
        'remaining_slots', CASE WHEN v_max_pos >= 999999 THEN 999999 ELSE GREATEST(v_max_pos - COALESCE(v_upgraded_count, 0), 0) END,
        'is_unlimited', (v_max_pos >= 999999),
        'stores', v_stores
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_owner_pos_slot_summary() TO authenticated;

COMMIT;
