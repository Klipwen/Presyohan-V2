-- Migration: POS V2 Expansion - Store-Wide Mode Sync, Creator Eligibility, Bulk Fast Restock, Staff Avatars & Monthly Bar Chart
-- Date: December 13, 2026
-- Covers:
--   1. stores.active_store_mode ('pos' | 'standard') + Owner-only set_store_active_mode RPC (syncs ALL members)
--   2. get_store_upgrade_eligibility RPC + creator-only enforcement in toggle_store_pos_upgrade
--   3. bulk_restock_products atomic RPC (Owner & Manager only) for Fast Restock Mode
--   4. get_pos_utang_list RPC returning real staff avatar_url for self-utang (null for customer utang)
--   5. Enriched get_pos_dashboard_summary, get_pos_orders_with_items, get_pos_daily_sales_chart with avatar_url
--   6. New get_pos_monthly_sales_chart RPC returning daily vertical bars (Day 1..28/30/31), role-scoped

BEGIN;

-- ============================================================================
-- 1. Store-Wide Active Mode Column (Preserves Permanent is_pos_upgraded Slot Lock)
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'stores' AND column_name = 'active_store_mode'
    ) THEN
        ALTER TABLE public.stores
            ADD COLUMN active_store_mode TEXT NOT NULL DEFAULT 'pos'
            CHECK (active_store_mode IN ('pos', 'standard'));
    END IF;
END $$;

-- ============================================================================
-- 2. Auto-Expiry Guard & Effective Store Mode RPCs (Closes Creator-Offline Loophole)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.sync_store_pos_expiry(p_store_id UUID)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_billing_owner UUID;
    v_store_tier TEXT;
    v_store_expires TIMESTAMPTZ;
    v_is_upgraded BOOLEAN := FALSE;
    v_owner_tier TEXT;
    v_owner_expires TIMESTAMPTZ;
    v_max_pos INT := 0;
BEGIN
    SELECT
        billing_owner_id,
        LOWER(COALESCE(subscription_tier, 'free')),
        subscription_expires_at,
        COALESCE(is_pos_upgraded, FALSE)
    INTO v_billing_owner, v_store_tier, v_store_expires, v_is_upgraded
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_billing_owner IS NOT NULL THEN
        SELECT LOWER(COALESCE(subscription_tier, 'free')), subscription_expires_at
        INTO v_owner_tier, v_owner_expires
        FROM public.app_users
        WHERE id = v_billing_owner;

        -- If the store creator's monthly plan has expired, downgrade to Free & reconcile POS slots now
        IF v_owner_tier IS NOT NULL AND v_owner_tier <> 'free'
           AND v_owner_expires IS NOT NULL AND v_owner_expires <= NOW() THEN
            UPDATE public.app_users
            SET subscription_tier = 'free',
                subscription_expires_at = NULL,
                subscription_auto_renew = false,
                updated_at = NOW()
            WHERE id = v_billing_owner;

            PERFORM public.reconcile_user_pos_slots(v_billing_owner);
            RETURN TRUE;
        END IF;

        -- Also ensure stores still marked upgraded match the creator's current tier allowance
        IF v_is_upgraded THEN
            SELECT COALESCE(max_pos_stores, 0)
            INTO v_max_pos
            FROM public.subscription_tiers
            WHERE tier_id = COALESCE(v_owner_tier, 'free');

            IF COALESCE(v_max_pos, 0) <= 0 THEN
                PERFORM public.reconcile_user_pos_slots(v_billing_owner);
                RETURN TRUE;
            END IF;
        END IF;
    ELSIF v_store_tier <> 'free' AND v_store_expires IS NOT NULL AND v_store_expires <= NOW() THEN
        UPDATE public.stores
        SET subscription_tier = 'free',
            subscription_expires_at = NULL,
            subscription_auto_renew = false,
            is_pos_upgraded = false,
            updated_at = NOW()
        WHERE id = p_store_id;
        RETURN TRUE;
    END IF;

    RETURN FALSE;
END;
$$;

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
        LOWER(COALESCE(subscription_tier, 'free')),
        subscription_expires_at
    INTO v_is_upgraded, v_active_mode, v_tier, v_expires
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'is_pos_upgraded', v_is_upgraded,
        'active_store_mode', CASE WHEN v_is_upgraded THEN v_active_mode ELSE 'standard' END,
        'is_pos_expired', v_expired,
        'subscription_tier', v_tier,
        'subscription_expires_at', v_expires
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_store_effective_mode(UUID) TO authenticated;

-- ============================================================================
-- 2B. Owner-Only RPC: Switch Active Mode for ALL Store Members (Any Owner)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.set_store_active_mode(
    p_store_id UUID,
    p_mode TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_mode TEXT := LOWER(TRIM(COALESCE(p_mode, '')));
    v_is_upgraded BOOLEAN := FALSE;
BEGIN
    IF COALESCE(v_role, '') <> 'owner' AND NOT public.is_admin() THEN
        RAISE EXCEPTION 'Only the store owner can switch the store mode.';
    END IF;

    IF v_mode NOT IN ('pos', 'standard') THEN
        RAISE EXCEPTION 'Invalid store mode: %', p_mode;
    END IF;

    -- Auto-reconcile expired VIP plans before allowing POS mode activation
    PERFORM public.sync_store_pos_expiry(p_store_id);

    SELECT COALESCE(is_pos_upgraded, FALSE)
    INTO v_is_upgraded
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    IF v_mode = 'pos' AND NOT v_is_upgraded THEN
        RAISE EXCEPTION 'This store must have an active VIP POS plan first.';
    END IF;

    UPDATE public.stores
    SET active_store_mode = v_mode,
        updated_at = NOW()
    WHERE id = p_store_id;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'is_pos_upgraded', v_is_upgraded,
        'active_store_mode', v_mode
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.set_store_active_mode(UUID, TEXT) TO authenticated;

-- ============================================================================
-- 3. Store Creator Eligibility Check & Creator-Only Upgrade Enforcement
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_store_upgrade_eligibility(p_store_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_is_admin BOOLEAN := public.is_admin();
    v_billing_owner UUID;
    v_is_upgraded BOOLEAN := FALSE;
    v_active_mode TEXT := 'pos';
    v_store_tier TEXT := 'free';
    v_store_expires TIMESTAMPTZ;
    v_creator_name TEXT := 'the store creator';
    v_creator_tier TEXT := NULL;
    v_creator_expires TIMESTAMPTZ := NULL;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Not authenticated.';
    END IF;

    -- Auto-reconcile expired VIP plans on lookup
    PERFORM public.sync_store_pos_expiry(p_store_id);

    SELECT
        billing_owner_id,
        COALESCE(is_pos_upgraded, FALSE),
        COALESCE(active_store_mode, 'pos'),
        LOWER(COALESCE(subscription_tier, 'free')),
        subscription_expires_at
    INTO v_billing_owner, v_is_upgraded, v_active_mode, v_store_tier, v_store_expires
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    -- Backfill fallback if a legacy store had NULL billing_owner_id
    IF v_billing_owner IS NULL THEN
        SELECT sm.user_id
        INTO v_billing_owner
        FROM public.store_members sm
        WHERE sm.store_id = p_store_id
          AND LOWER(TRIM(sm.role)) = 'owner'
        ORDER BY sm.joined_at ASC NULLS LAST
        LIMIT 1;
    END IF;

    IF v_billing_owner IS NOT NULL THEN
        SELECT
            COALESCE(NULLIF(TRIM(name), ''), email, 'the store creator'),
            LOWER(COALESCE(subscription_tier, 'free')),
            subscription_expires_at
        INTO v_creator_name, v_creator_tier, v_creator_expires
        FROM public.app_users
        WHERE id = v_billing_owner;
    END IF;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'is_store_creator', (v_is_admin OR v_billing_owner IS NULL OR v_billing_owner = v_uid),
        'creator_user_id', v_billing_owner,
        'creator_name', COALESCE(v_creator_name, 'the store creator'),
        'is_pos_upgraded', v_is_upgraded,
        'active_store_mode', CASE WHEN v_is_upgraded THEN v_active_mode ELSE 'standard' END,
        'subscription_tier', COALESCE(v_creator_tier, v_store_tier, 'free'),
        'subscription_expires_at', COALESCE(v_creator_expires, v_store_expires)
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_store_upgrade_eligibility(UUID) TO authenticated;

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
    v_billing_owner_id UUID;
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

    SELECT billing_owner_id, COALESCE(is_pos_upgraded, FALSE)
    INTO v_billing_owner_id, v_already_upgraded
    FROM public.stores
    WHERE id = p_store_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Store not found.';
    END IF;

    -- Creator-only check for upgrading a store
    IF NOT v_is_admin AND v_billing_owner_id IS NOT NULL AND v_billing_owner_id <> v_user_id THEN
        RAISE EXCEPTION 'Only the owner who created this store can upgrade it to POS.';
    END IF;

    v_owner_id := COALESCE(v_billing_owner_id, v_user_id);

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
                active_store_mode = 'pos',
                pos_upgraded_at = COALESCE(pos_upgraded_at, NOW()),
                billing_owner_id = v_owner_id,
                updated_at = NOW()
            WHERE id = p_store_id;
        ELSE
            UPDATE public.stores
            SET active_store_mode = 'pos',
                updated_at = NOW()
            WHERE id = p_store_id;
        END IF;
    ELSE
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
        'active_store_mode', CASE WHEN p_enable THEN 'pos' ELSE 'standard' END,
        'tier_id', v_effective_tier,
        'max_pos_stores', v_max_pos,
        'upgraded_count', v_final_upgraded,
        'remaining_slots', CASE WHEN v_max_pos >= 999999 THEN 999999 ELSE GREATEST(v_max_pos - v_final_upgraded, 0) END,
        'is_unlimited', (v_max_pos >= 999999)
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.toggle_store_pos_upgrade(UUID, BOOLEAN) TO authenticated;

-- ============================================================================
-- 4. Atomic Batch Fast Restock RPC (Owner & Manager Only)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.bulk_restock_products(
    p_store_id UUID,
    p_updates JSONB
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_item JSONB;
    v_product_id UUID;
    v_new_stock INTEGER;
    v_low_threshold INTEGER;
    v_updated_count INTEGER := 0;
    v_row_count INTEGER := 0;
BEGIN
    IF v_role NOT IN ('owner', 'manager') THEN
        RAISE EXCEPTION 'Only store owners or managers can restock inventory.';
    END IF;

    IF p_updates IS NULL OR jsonb_typeof(p_updates) <> 'array' OR jsonb_array_length(p_updates) = 0 THEN
        RETURN jsonb_build_object('store_id', p_store_id, 'updated_count', 0);
    END IF;

    FOR v_item IN SELECT * FROM jsonb_array_elements(p_updates)
    LOOP
        v_product_id := NULLIF(TRIM(COALESCE(v_item->>'product_id', '')), '')::UUID;
        IF v_product_id IS NULL THEN
            CONTINUE;
        END IF;

        v_new_stock := GREATEST(COALESCE((v_item->>'new_stock')::INTEGER, 0), 0);
        v_low_threshold := CASE
            WHEN (v_item ? 'low_stock_threshold') AND NULLIF(TRIM(COALESCE(v_item->>'low_stock_threshold', '')), '') IS NOT NULL
            THEN GREATEST((v_item->>'low_stock_threshold')::INTEGER, 0)
            ELSE NULL
        END;

        UPDATE public.products
        SET stock_quantity = v_new_stock,
            low_stock_threshold = COALESCE(v_low_threshold, low_stock_threshold),
            updated_at = NOW()
        WHERE id = v_product_id
          AND store_id = p_store_id;

        GET DIAGNOSTICS v_row_count = ROW_COUNT;
        v_updated_count := v_updated_count + v_row_count;
    END LOOP;

    RETURN jsonb_build_object(
        'store_id', p_store_id,
        'updated_count', v_updated_count
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.bulk_restock_products(UUID, JSONB) TO authenticated;

-- ============================================================================
-- 5. Utang List RPC with Staff Real Profile Avatars (Customer Utangs Keep Initials)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_pos_utang_list(
    p_store_id UUID,
    p_include_settled BOOLEAN DEFAULT TRUE
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_role TEXT := public.get_pos_member_role(p_store_id);
    v_result JSONB;
BEGIN
    IF v_role IS NULL THEN
        RETURN '[]'::jsonb;
    END IF;

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'id', u.id,
                'store_id', u.store_id,
                'order_id', u.order_id,
                'customer_name', u.customer_name,
                'customer_phone', COALESCE(u.customer_phone, ''),
                'customer_user_id', u.customer_user_id,
                'is_suki', COALESCE(u.is_suki, FALSE),
                'is_self_utang', COALESCE(u.is_self_utang, FALSE),
                'note', u.note,
                'total_credit', u.total_credit,
                'amount_paid', u.amount_paid,
                'remaining_balance', u.remaining_balance,
                'status', u.status,
                'created_by', u.created_by,
                'recorded_by_name', COALESCE(NULLIF(TRIM(u.recorded_by_name), ''), NULLIF(TRIM(rec.name), ''), 'Staff'),
                'staff_avatar_url', CASE
                    WHEN COALESCE(u.is_self_utang, FALSE) = TRUE THEN COALESCE(borr.avatar_url, rec.avatar_url)
                    ELSE NULL
                END,
                'recorded_by_avatar_url', rec.avatar_url,
                'created_at', u.created_at,
                'updated_at', u.updated_at
            )
            ORDER BY u.updated_at DESC
        ),
        '[]'::jsonb
    )
    INTO v_result
    FROM public.lista_utang u
    LEFT JOIN public.app_users borr ON borr.id = u.customer_user_id
    LEFT JOIN public.app_users rec ON rec.id = u.created_by
    WHERE u.store_id = p_store_id
      AND u.status <> 'cancelled'
      AND (
          COALESCE(p_include_settled, TRUE) = TRUE
          OR u.status IN ('unpaid', 'partial')
      );

    RETURN v_result;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_utang_list(UUID, BOOLEAN) TO authenticated;

-- ============================================================================
-- 6. Enrich Orders, Dashboard Summary & Daily Chart with Staff Avatar URLs
-- ============================================================================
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
                'cashier_avatar_url', cu.avatar_url,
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
        LEFT JOIN public.app_users cu ON cu.id = o.cashier_user_id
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
        COALESCE(active_store_mode, 'pos')
    INTO v_default_low_stock, v_is_pos_upgraded, v_active_store_mode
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

    IF v_is_owner THEN
        SELECT COALESCE(
            jsonb_agg(
                jsonb_build_object(
                    'user_id', m.user_id,
                    'name', m.member_name,
                    'role', m.member_role,
                    'avatar_url', m.avatar_url,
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
                u.avatar_url,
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
-- 7. Monthly Daily-Bar Chart RPC (Day 1..28/30/31, Role-Scoped)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.get_pos_monthly_sales_chart(
    p_store_id UUID,
    p_year INTEGER DEFAULT NULL,
    p_month INTEGER DEFAULT NULL,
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
    v_local_now DATE := ((NOW() AT TIME ZONE 'UTC') + v_offset)::DATE;
    v_year INTEGER := COALESCE(p_year, EXTRACT(YEAR FROM v_local_now)::INTEGER);
    v_month INTEGER := LEAST(GREATEST(COALESCE(p_month, EXTRACT(MONTH FROM v_local_now)::INTEGER), 1), 12);
    v_first_day DATE := make_date(v_year, v_month, 1);
    v_next_month DATE := (v_first_day + INTERVAL '1 month')::DATE;
    v_days_in_month INTEGER := EXTRACT(DAY FROM (v_next_month - INTERVAL '1 day'))::INTEGER;
    v_month_start TIMESTAMPTZ := ((v_first_day::TIMESTAMP) - v_offset) AT TIME ZONE 'UTC';
    v_month_end TIMESTAMPTZ := ((v_next_month::TIMESTAMP) - v_offset) AT TIME ZONE 'UTC';

    v_total_sales NUMERIC(12, 2) := 0;
    v_order_count INTEGER := 0;
    v_days JSONB := '[]'::jsonb;
    v_members JSONB := '[]'::jsonb;
BEGIN
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
    END IF;

    v_is_owner := (v_role = 'owner');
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
      AND COALESCE(completed_at, created_at) >= v_month_start
      AND COALESCE(completed_at, created_at) < v_month_end
      AND (v_filter_uid IS NULL OR cashier_user_id = v_filter_uid);

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'day', gs.dy,
                'date', TO_CHAR(make_date(v_year, v_month, gs.dy), 'YYYY-MM-DD'),
                'amount', COALESCE(agg.dy_amount, 0),
                'orders', COALESCE(agg.dy_orders, 0)
            )
            ORDER BY gs.dy
        ),
        '[]'::jsonb
    )
    INTO v_days
    FROM generate_series(1, v_days_in_month) AS gs(dy)
    LEFT JOIN (
        SELECT
            EXTRACT(DAY FROM ((COALESCE(completed_at, created_at) AT TIME ZONE 'UTC') + v_offset))::INTEGER AS dy,
            COALESCE(SUM(total_amount), 0) AS dy_amount,
            COUNT(*)::INTEGER AS dy_orders
        FROM public.pos_orders
        WHERE store_id = p_store_id
          AND status = 'completed'
          AND COALESCE(completed_at, created_at) >= v_month_start
          AND COALESCE(completed_at, created_at) < v_month_end
          AND (v_filter_uid IS NULL OR cashier_user_id = v_filter_uid)
        GROUP BY dy
    ) agg ON agg.dy = gs.dy;

    IF v_is_owner THEN
        SELECT COALESCE(
            jsonb_agg(
                jsonb_build_object(
                    'user_id', m.user_id,
                    'name', m.member_name,
                    'role', m.member_role,
                    'avatar_url', m.avatar_url,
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
                u.avatar_url,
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
                  AND COALESCE(completed_at, created_at) >= v_month_start
                  AND COALESCE(completed_at, created_at) < v_month_end
                GROUP BY cashier_user_id
            ) ord ON ord.cashier_user_id = sm.user_id
            WHERE sm.store_id = p_store_id
        ) m;
    END IF;

    RETURN jsonb_build_object(
        'year', v_year,
        'month', v_month,
        'days_in_month', v_days_in_month,
        'total_sales', v_total_sales,
        'order_count', v_order_count,
        'days', v_days,
        'members', v_members
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_monthly_sales_chart(UUID, INTEGER, INTEGER, INTEGER, UUID) TO authenticated;

COMMIT;
