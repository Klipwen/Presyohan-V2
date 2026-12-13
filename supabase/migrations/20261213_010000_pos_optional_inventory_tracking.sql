-- Migration: POS Optional Inventory Management Toggle (OFF by default for newly upgraded POS stores)
-- Date: December 13, 2026
-- Covers:
--   1. stores.inventory_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE
--      (Existing upgraded stores with any product having stock_quantity > 0 stay ON automatically)
--   2. Owner-only RPC set_store_inventory_tracking(p_store_id, p_enabled)
--   3. Updated get_store_effective_mode & get_pos_dashboard_summary returning inventory_tracking_enabled
--   4. Updated complete_pos_order & void_pos_order to skip stock deduction/restoration when OFF

BEGIN;

-- ============================================================================
-- 1. Add stores.inventory_tracking_enabled + One-Time Backfill for Existing POS Stores
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'stores'
          AND column_name = 'inventory_tracking_enabled'
    ) THEN
        ALTER TABLE public.stores
            ADD COLUMN inventory_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE;

        -- Existing upgraded stores that already have tracked stock stay ON automatically
        UPDATE public.stores s
        SET inventory_tracking_enabled = TRUE
        WHERE COALESCE(s.is_pos_upgraded, FALSE) = TRUE
          AND EXISTS (
              SELECT 1 FROM public.products p
              WHERE p.store_id = s.id
                AND COALESCE(p.stock_quantity, 0) > 0
          );
    END IF;
END $$;

-- ============================================================================
-- 2. Owner-Only RPC: Toggle Store-Wide Inventory Management ON or OFF
-- ============================================================================
CREATE OR REPLACE FUNCTION public.set_store_inventory_tracking(
    p_store_id UUID,
    p_enabled BOOLEAN
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_enabled BOOLEAN := COALESCE(p_enabled, FALSE);
BEGIN
    IF COALESCE(v_role, '') <> 'owner' AND NOT public.is_admin() THEN
        RAISE EXCEPTION 'Only the store owner can change inventory settings.';
    END IF;

    UPDATE public.stores
    SET inventory_tracking_enabled = v_enabled,
        updated_at = NOW()
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'inventory_tracking_enabled', v_enabled
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.set_store_inventory_tracking(UUID, BOOLEAN) TO authenticated;

-- ============================================================================
-- 3. Update get_store_effective_mode to also return inventory_tracking_enabled
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_store_effective_mode(p_store_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_expired BOOLEAN := FALSE;
    v_is_upgraded BOOLEAN := FALSE;
    v_active_mode TEXT := 'pos';
    v_inventory_enabled BOOLEAN := FALSE;
    v_tier TEXT := 'free';
    v_expires TIMESTAMPTZ;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Not authenticated.';
    END IF;

    IF v_role IS NULL AND NOT public.is_admin() THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_expired := public.sync_store_pos_expiry(p_store_id);

    SELECT
        COALESCE(is_pos_upgraded, FALSE),
        COALESCE(active_store_mode, 'pos'),
        COALESCE(inventory_tracking_enabled, FALSE),
        LOWER(COALESCE(subscription_tier, 'free')),
        subscription_expires_at
    INTO v_is_upgraded, v_active_mode, v_inventory_enabled, v_tier, v_expires
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'is_pos_upgraded', v_is_upgraded,
        'active_store_mode', CASE WHEN v_is_upgraded THEN v_active_mode ELSE 'standard' END,
        'inventory_tracking_enabled', v_inventory_enabled,
        'is_pos_expired', v_expired,
        'subscription_tier', v_tier,
        'subscription_expires_at', v_expires
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_store_effective_mode(UUID) TO authenticated;

-- ============================================================================
-- 4. Update get_pos_dashboard_summary to return inventory_tracking_enabled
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
    v_is_pos_upgraded BOOLEAN := FALSE;
    v_active_store_mode TEXT := 'pos';
    v_inventory_enabled BOOLEAN := FALSE;

    v_hourly JSONB := '[]'::jsonb;
    v_three_hour JSONB := '[]'::jsonb;
    v_top_products JSONB := '[]'::jsonb;
    v_member_sales JSONB := '[]'::jsonb;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_is_owner := (v_role = 'owner');

    -- Auto-reconcile expired VIP plans even if creator has not opened the app
    PERFORM public.sync_store_pos_expiry(p_store_id);

    SELECT
        COALESCE(default_low_stock_threshold, 10),
        COALESCE(is_pos_upgraded, FALSE),
        COALESCE(active_store_mode, 'pos'),
        COALESCE(inventory_tracking_enabled, FALSE)
    INTO v_default_low_stock, v_is_pos_upgraded, v_active_store_mode, v_inventory_enabled
    FROM public.stores
    WHERE id = p_store_id;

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

    SELECT COUNT(*)::INTEGER
    INTO v_pending_count
    FROM public.pos_orders
    WHERE store_id = p_store_id
      AND status = 'pending';

    SELECT
        COALESCE(SUM(remaining_balance), 0),
        COUNT(*)::INTEGER
    INTO v_utang_total, v_utang_accounts
    FROM public.lista_utang
    WHERE store_id = p_store_id
      AND status IN ('unpaid', 'partial')
      AND remaining_balance > 0;

    SELECT
        COUNT(*)::INTEGER,
        COALESCE(SUM(GREATEST(stock_quantity, 0)), 0),
        COUNT(*) FILTER (WHERE COALESCE(stock_quantity, 0) <= COALESCE(low_stock_threshold, 10))::INTEGER
    INTO v_total_products, v_total_units, v_low_stock_count
    FROM public.products
    WHERE store_id = p_store_id;

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object('hour', hr, 'amount', hr_amount, 'orders', hr_orders)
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
                    'avatar_url', ms.avatar_url,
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
                MAX(u.avatar_url) AS avatar_url,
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
        'is_pos_upgraded', v_is_pos_upgraded,
        'active_store_mode', CASE WHEN v_is_pos_upgraded THEN v_active_store_mode ELSE 'standard' END,
        'inventory_tracking_enabled', v_inventory_enabled,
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
        'total_stock_units', CASE WHEN v_inventory_enabled THEN v_total_units ELSE 0 END,
        'low_stock_count', CASE WHEN v_inventory_enabled THEN v_low_stock_count ELSE 0 END,
        'default_low_stock_threshold', v_default_low_stock,
        'hourly_sales', v_hourly,
        'three_hour_sales', v_three_hour,
        'top_products', v_top_products,
        'member_sales', v_member_sales
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_dashboard_summary(UUID, INTEGER) TO authenticated;

-- ============================================================================
-- 5. Update complete_pos_order: Deduct Stock ONLY When inventory_tracking_enabled = TRUE
-- ============================================================================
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
    v_inventory_enabled BOOLEAN := FALSE;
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

    SELECT COALESCE(inventory_tracking_enabled, FALSE)
    INTO v_inventory_enabled
    FROM public.stores
    WHERE id = p_store_id;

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

    -- Deduct product stock ONLY when inventory tracking is turned ON for this store
    IF v_inventory_enabled THEN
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
    END IF;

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

-- ============================================================================
-- 6. Update void_pos_order: Restore Stock ONLY When inventory_tracking_enabled = TRUE
-- ============================================================================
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
    v_inventory_enabled BOOLEAN := FALSE;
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
    IF COALESCE(v_role, '') <> 'owner' THEN
        RAISE EXCEPTION 'Only the store owner can void completed orders.';
    END IF;

    IF v_order.status <> 'completed' THEN
        RAISE EXCEPTION 'Only completed orders can be voided.';
    END IF;

    SELECT COALESCE(inventory_tracking_enabled, FALSE)
    INTO v_inventory_enabled
    FROM public.stores
    WHERE id = v_order.store_id;

    -- Restore stock ONLY when inventory tracking is turned ON for this store
    IF v_inventory_enabled THEN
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
    END IF;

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

COMMIT;
