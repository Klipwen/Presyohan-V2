-- Migration: VIP Chain Manual Store Upgrade & Creator-Scoped POS Slots
-- Date: December 14, 2026
-- Covers:
--   1. Backfill any legacy stores missing billing_owner_id from their earliest owner
--   2. Update reconcile_user_pos_slots() so VIP Chain (unlimited POS) no longer
--      auto-upgrades all existing stores (owners choose which stores to upgrade)
--   3. Update create_store() so newly created stores start in Standard mode even on VIP Chain
--   4. Scope POS slot counting, slot picker, and store tier syncing strictly to
--      creator-owned stores (billing_owner_id) so co-owners never affect another owner's store

BEGIN;

-- ============================================================================
-- 1. Backfill NULL billing_owner_id on legacy stores (idempotent)
-- ============================================================================
UPDATE public.stores s
SET billing_owner_id = earliest_owner.user_id
FROM (
    SELECT DISTINCT ON (sm.store_id)
        sm.store_id,
        sm.user_id
    FROM public.store_members sm
    WHERE LOWER(TRIM(sm.role)) = 'owner'
    ORDER BY sm.store_id, sm.joined_at ASC NULLS LAST
) earliest_owner
WHERE s.id = earliest_owner.store_id
  AND s.billing_owner_id IS NULL;

-- ============================================================================
-- 2. Reconcile POS Store Slots (No VIP Chain Auto-Upgrade + Creator-Scoped)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.reconcile_user_pos_slots(p_user_id UUID)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_tier TEXT;
    v_expires TIMESTAMPTZ;
    v_effective_tier TEXT;
    v_max_pos INT;
BEGIN
    SELECT LOWER(COALESCE(subscription_tier, 'free')), subscription_expires_at
    INTO v_tier, v_expires
    FROM public.app_users
    WHERE id = p_user_id;

    IF NOT FOUND THEN
        RETURN;
    END IF;

    -- Treat expired paid subscriptions as free
    IF v_tier <> 'free' AND v_expires IS NOT NULL AND v_expires <= NOW() THEN
        v_effective_tier := 'free';
    ELSE
        v_effective_tier := v_tier;
    END IF;

    SELECT COALESCE(max_pos_stores, 0)
    INTO v_max_pos
    FROM public.subscription_tiers
    WHERE tier_id = v_effective_tier;

    v_max_pos := COALESCE(v_max_pos, 0);

    IF v_max_pos <= 0 THEN
        -- Standard tiers (Free / PRO): disable POS mode on creator-owned stores without deleting POS records
        UPDATE public.stores
        SET is_pos_upgraded = false,
            updated_at = NOW()
        WHERE (
            billing_owner_id = p_user_id
            OR (
                billing_owner_id IS NULL
                AND id IN (
                    SELECT store_id FROM public.store_members
                    WHERE user_id = p_user_id AND LOWER(TRIM(role)) = 'owner'
                )
            )
        )
          AND is_pos_upgraded = true;

    ELSIF v_max_pos >= 999999 THEN
        -- VIP Chain (Unlimited POS): do NOT auto-upgrade existing stores.
        -- Keep already-upgraded stores active; owners choose which additional stores to upgrade.
        NULL;

    ELSE
        -- Finite POS slots (e.g., VIP Single = 1 or VIP Multi = N):
        -- Keep the oldest N upgraded creator-owned stores and turn off any excess slots safely.
        WITH ranked_upgraded AS (
            SELECT id,
                   ROW_NUMBER() OVER (ORDER BY COALESCE(pos_upgraded_at, created_at) ASC, id ASC) AS rn
            FROM public.stores
            WHERE (
                billing_owner_id = p_user_id
                OR (
                    billing_owner_id IS NULL
                    AND id IN (
                        SELECT store_id FROM public.store_members
                        WHERE user_id = p_user_id AND LOWER(TRIM(role)) = 'owner'
                    )
                )
            )
              AND is_pos_upgraded = true
        )
        UPDATE public.stores s
        SET is_pos_upgraded = false,
            updated_at = NOW()
        FROM ranked_upgraded r
        WHERE s.id = r.id
          AND r.rn > v_max_pos;
    END IF;
END;
$$;

-- ============================================================================
-- 3. Update create_store RPC (New stores always start in Standard mode)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.create_store(p_name TEXT, p_branch TEXT, p_type TEXT)
RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER SET search_path = public
AS $$
DECLARE
    v_store_id UUID;
    v_user_id UUID;
    v_user_tier TEXT;
    v_user_expires TIMESTAMPTZ;
    v_effective_tier TEXT;
    v_max_stores INT;
    v_current_owned_count INT;
    has_auth_uid BOOLEAN;
BEGIN
    IF p_name IS NULL OR length(trim(p_name)) = 0 THEN
        RAISE EXCEPTION 'Store name is required';
    END IF;

    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'auth_uid'
    ) INTO has_auth_uid;

    IF has_auth_uid THEN
        INSERT INTO public.app_users (auth_uid, email, created_at)
        VALUES (auth.uid(), NULL, NOW())
        ON CONFLICT (auth_uid) DO NOTHING;
        SELECT id INTO v_user_id FROM public.app_users WHERE auth_uid = auth.uid();
    ELSE
        INSERT INTO public.app_users (id, email, created_at)
        VALUES (auth.uid(), NULL, NOW())
        ON CONFLICT (id) DO NOTHING;
        SELECT id INTO v_user_id FROM public.app_users WHERE id = auth.uid();
    END IF;

    SELECT LOWER(COALESCE(subscription_tier, 'free')), subscription_expires_at
    INTO v_user_tier, v_user_expires
    FROM public.app_users
    WHERE id = v_user_id;

    IF v_user_tier <> 'free' AND v_user_expires IS NOT NULL AND v_user_expires <= NOW() THEN
        v_effective_tier := 'free';
    ELSE
        v_effective_tier := COALESCE(v_user_tier, 'free');
    END IF;

    SELECT COALESCE(max_stores, 1)
    INTO v_max_stores
    FROM public.subscription_tiers
    WHERE tier_id = v_effective_tier;

    v_max_stores := COALESCE(v_max_stores, 1);

    SELECT COUNT(DISTINCT store_id) INTO v_current_owned_count
    FROM public.store_members
    WHERE user_id = v_user_id AND LOWER(TRIM(role)) = 'owner';

    IF v_current_owned_count >= v_max_stores THEN
        RAISE EXCEPTION 'Store limit reached. Your current plan allows up to % store(s). Please upgrade to create more stores.', v_max_stores;
    END IF;

    -- All new stores start in Standard mode; owners manually upgrade any branch they want to POS.
    INSERT INTO public.stores (
        name, branch, type, billing_owner_id, subscription_tier, subscription_expires_at,
        is_pos_upgraded, pos_upgraded_at
    )
    VALUES (
        trim(p_name),
        NULLIF(trim(p_branch), ''),
        NULLIF(trim(p_type), ''),
        v_user_id,
        v_effective_tier,
        CASE WHEN v_effective_tier = 'free' THEN NULL ELSE v_user_expires END,
        false,
        NULL
    )
    RETURNING id INTO v_store_id;

    INSERT INTO public.store_members (store_id, user_id, role)
    VALUES (v_store_id, v_user_id, 'owner');

    RETURN v_store_id;
END;
$$;

GRANT EXECUTE ON FUNCTION public.create_store(TEXT, TEXT, TEXT) TO authenticated;

-- ============================================================================
-- 4. Update get_owner_pos_slot_summary RPC (Creator-Scoped Only)
-- ============================================================================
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
    WHERE (
        s.billing_owner_id = v_user_id
        OR (
            s.billing_owner_id IS NULL
            AND s.id IN (
                SELECT store_id FROM public.store_members
                WHERE user_id = v_user_id AND LOWER(TRIM(role)) = 'owner'
            )
        )
    )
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

-- ============================================================================
-- 5. Update toggle_store_pos_upgrade RPC (Creator-Scoped Slot Counts)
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
        WHERE store_id = p_store_id AND user_id = v_user_id AND LOWER(TRIM(role)) = 'owner'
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
            WHERE (
                billing_owner_id = v_owner_id
                OR (
                    billing_owner_id IS NULL
                    AND id IN (
                        SELECT store_id FROM public.store_members
                        WHERE user_id = v_owner_id AND LOWER(TRIM(role)) = 'owner'
                    )
                )
            )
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
    WHERE (
        billing_owner_id = v_owner_id
        OR (
            billing_owner_id IS NULL
            AND id IN (
                SELECT store_id FROM public.store_members
                WHERE user_id = v_owner_id AND LOWER(TRIM(role)) = 'owner'
            )
        )
    )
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
-- 6. Scope Store Tier Syncing Strictly to Creator-Owned Stores
-- ============================================================================
CREATE OR REPLACE FUNCTION public.sync_user_stores_tier()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_allow_customer_pairing BOOLEAN;
BEGIN
    IF (OLD.subscription_tier IS DISTINCT FROM NEW.subscription_tier) OR
       (OLD.subscription_expires_at IS DISTINCT FROM NEW.subscription_expires_at) THEN

        SELECT COALESCE(has_customer_pairing, false) INTO v_allow_customer_pairing
        FROM public.subscription_tiers
        WHERE tier_id = LOWER(COALESCE(NEW.subscription_tier, 'free'));

        UPDATE public.stores
        SET
            subscription_tier = LOWER(COALESCE(NEW.subscription_tier, 'free')),
            subscription_expires_at = NEW.subscription_expires_at,
            billing_owner_id = COALESCE(billing_owner_id, NEW.id),
            is_public = CASE
                WHEN v_allow_customer_pairing = false THEN false
                ELSE is_public_preference
            END,
            updated_at = NOW()
        WHERE billing_owner_id = NEW.id
           OR (
               billing_owner_id IS NULL
               AND id IN (
                   SELECT store_id FROM public.store_members
                   WHERE user_id = NEW.id AND LOWER(TRIM(role)) = 'owner'
               )
           );

        PERFORM public.reconcile_user_pos_slots(NEW.id);
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.override_subscription_tier(
    target_user_id UUID,
    new_tier VARCHAR,
    expires_at TIMESTAMPTZ DEFAULT NULL
)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_clean_tier TEXT;
BEGIN
    IF NOT public.is_admin() THEN
        RAISE EXCEPTION 'Access denied. Administrative privileges required.';
    END IF;

    v_clean_tier := LOWER(TRIM(COALESCE(new_tier, 'free')));
    IF v_clean_tier NOT IN ('free', 'pro', 'vip', 'vip_multi', 'vip_chain') THEN
        RAISE EXCEPTION 'Invalid subscription tier: %', new_tier;
    END IF;

    UPDATE public.app_users
    SET
        subscription_tier = v_clean_tier,
        subscription_expires_at = CASE WHEN v_clean_tier = 'free' THEN NULL ELSE expires_at END,
        subscription_auto_renew = FALSE,
        subscription_source = CASE WHEN v_clean_tier = 'free' THEN 'free' ELSE 'admin_override' END,
        subscription_status = CASE WHEN v_clean_tier = 'free' THEN 'inactive' ELSE 'active' END,
        updated_at = NOW()
    WHERE id = target_user_id;

    UPDATE public.stores
    SET
        subscription_tier = v_clean_tier,
        subscription_expires_at = CASE WHEN v_clean_tier = 'free' THEN NULL ELSE expires_at END,
        subscription_auto_renew = FALSE,
        updated_at = NOW()
    WHERE billing_owner_id = target_user_id
       OR (
           billing_owner_id IS NULL
           AND id IN (
               SELECT store_id FROM public.store_members
               WHERE user_id = target_user_id AND LOWER(TRIM(role)) = 'owner'
           )
       );

    PERFORM public.reconcile_user_pos_slots(target_user_id);

    RETURN TRUE;
END;
$$;

GRANT EXECUTE ON FUNCTION public.override_subscription_tier(UUID, VARCHAR, TIMESTAMPTZ) TO authenticated;

CREATE OR REPLACE FUNCTION public.sync_google_play_subscription(
    p_user_id UUID,
    p_product_id TEXT,
    p_base_plan_id TEXT DEFAULT NULL,
    p_purchase_token TEXT DEFAULT NULL,
    p_order_id TEXT DEFAULT NULL,
    p_play_state TEXT DEFAULT 'SUBSCRIPTION_STATE_ACTIVE',
    p_expires_at TIMESTAMPTZ DEFAULT NULL,
    p_auto_renew BOOLEAN DEFAULT TRUE,
    p_amount NUMERIC DEFAULT NULL,
    p_currency TEXT DEFAULT 'PHP',
    p_billing_period TEXT DEFAULT 'month',
    p_event_source TEXT DEFAULT 'verify_api',
    p_metadata JSONB DEFAULT '{}'::jsonb
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_jwt_role TEXT := COALESCE(auth.role(), '');
    v_prev_tier TEXT;
    v_prev_source TEXT;
    v_prev_expires TIMESTAMPTZ;
    v_user_email TEXT;
    v_user_name TEXT;
    v_mapped_tier TEXT;
    v_tier_name TEXT;
    v_tier_price NUMERIC;
    v_tier_yearly_price NUMERIC;
    v_effective_tier TEXT;
    v_internal_status TEXT;
    v_clean_state TEXT := UPPER(TRIM(COALESCE(p_play_state, 'SUBSCRIPTION_STATE_ACTIVE')));
    v_clean_period TEXT := CASE
        WHEN LOWER(COALESCE(p_base_plan_id, p_billing_period, '')) LIKE '%year%' THEN 'year'
        ELSE 'month'
    END;
    v_recorded_amount NUMERIC;
    v_admin_override_active BOOLEAN := FALSE;
    v_notify_title TEXT := NULL;
    v_notify_message TEXT := NULL;
BEGIN
    IF v_jwt_role <> 'service_role'
       AND current_user NOT IN ('postgres', 'supabase_admin')
       AND NOT public.is_admin() THEN
        RAISE EXCEPTION 'Access denied. Server verification role required.';
    END IF;

    SELECT
        LOWER(COALESCE(subscription_tier, 'free')),
        LOWER(COALESCE(subscription_source, 'free')),
        subscription_expires_at,
        email,
        name
    INTO v_prev_tier, v_prev_source, v_prev_expires, v_user_email, v_user_name
    FROM public.app_users
    WHERE id = p_user_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'User % not found.', p_user_id;
    END IF;

    -- Resolve tier dynamically from subscription_tiers.google_play_product_id
    SELECT tier_id, name, price, yearly_price
    INTO v_mapped_tier, v_tier_name, v_tier_price, v_tier_yearly_price
    FROM public.subscription_tiers
    WHERE LOWER(COALESCE(google_play_product_id, '')) = LOWER(TRIM(COALESCE(p_product_id, '')))
    LIMIT 1;

    -- Fallback SKU map if Play product ID was not yet entered in Admin
    IF v_mapped_tier IS NULL THEN
        v_mapped_tier := CASE LOWER(TRIM(COALESCE(p_product_id, '')))
            WHEN 'presyohan_pro' THEN 'pro'
            WHEN 'presyohan_vip' THEN 'vip'
            WHEN 'presyohan_vip_multi' THEN 'vip_multi'
            WHEN 'presyohan_vip_chain' THEN 'vip_chain'
            ELSE NULL
        END;

        IF v_mapped_tier IS NOT NULL THEN
            SELECT name, price, yearly_price
            INTO v_tier_name, v_tier_price, v_tier_yearly_price
            FROM public.subscription_tiers
            WHERE tier_id = v_mapped_tier;
        END IF;
    END IF;

    IF v_mapped_tier IS NULL THEN
        RAISE EXCEPTION 'Unknown Google Play product ID: %', p_product_id;
    END IF;

    v_tier_name := COALESCE(v_tier_name, UPPER(v_mapped_tier));
    v_recorded_amount := COALESCE(
        p_amount,
        CASE WHEN v_clean_period = 'year' THEN COALESCE(v_tier_yearly_price, v_tier_price, 0) ELSE COALESCE(v_tier_price, 0) END
    );

    -- Check if an active Admin Override exists (NEVER overwrite an active manual Admin Override!)
    v_admin_override_active := (
        v_prev_source = 'admin_override'
        AND v_prev_tier <> 'free'
        AND (v_prev_expires IS NULL OR v_prev_expires > NOW())
    );

    -- Determine effective tier & status from Google Play SubscriptionsV2 state
    IF v_clean_state = 'SUBSCRIPTION_STATE_ACTIVE' THEN
        IF p_expires_at IS NOT NULL AND p_expires_at <= NOW() THEN
            v_effective_tier := 'free';
            v_internal_status := 'expired';
        ELSE
            v_effective_tier := v_mapped_tier;
            v_internal_status := 'active';
        END IF;
    ELSIF v_clean_state = 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD' THEN
        v_effective_tier := v_mapped_tier;
        v_internal_status := 'grace_period';
    ELSIF v_clean_state = 'SUBSCRIPTION_STATE_CANCELED' THEN
        IF p_expires_at IS NOT NULL AND p_expires_at > NOW() THEN
            v_effective_tier := v_mapped_tier;
            v_internal_status := 'canceled';
        ELSE
            v_effective_tier := 'free';
            v_internal_status := 'expired';
        END IF;
    ELSIF v_clean_state = 'SUBSCRIPTION_STATE_ON_HOLD' THEN
        v_effective_tier := 'free';
        v_internal_status := 'on_hold';
    ELSIF v_clean_state = 'SUBSCRIPTION_STATE_PAUSED' THEN
        v_effective_tier := 'free';
        v_internal_status := 'paused';
    ELSE
        -- SUBSCRIPTION_STATE_EXPIRED, SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED, REVOKED, etc.
        v_effective_tier := 'free';
        v_internal_status := 'expired';
    END IF;

    -- Idempotently log payment audit record when an order ID is present
    IF p_order_id IS NOT NULL AND length(trim(p_order_id)) > 0 THEN
        INSERT INTO public.subscription_payments (
            user_id,
            tier_id,
            amount,
            currency,
            payment_method,
            status,
            billing_period,
            customer_name,
            customer_email,
            google_play_order_id,
            google_play_purchase_token,
            google_play_product_id,
            google_play_base_plan_id,
            subscription_source,
            metadata,
            updated_at
        ) VALUES (
            p_user_id,
            v_mapped_tier,
            COALESCE(v_recorded_amount, 0),
            COALESCE(NULLIF(TRIM(p_currency), ''), 'PHP'),
            'google_play',
            CASE WHEN v_internal_status IN ('active', 'grace_period', 'canceled') THEN 'paid' ELSE v_internal_status END,
            v_clean_period,
            v_user_name,
            v_user_email,
            trim(p_order_id),
            p_purchase_token,
            p_product_id,
            p_base_plan_id,
            'google_play',
            COALESCE(p_metadata, '{}'::jsonb) || jsonb_build_object(
                'play_state', v_clean_state,
                'event_source', p_event_source,
                'auto_renew', COALESCE(p_auto_renew, FALSE)
            ),
            NOW()
        )
        ON CONFLICT (google_play_order_id) WHERE google_play_order_id IS NOT NULL
        DO UPDATE SET
            tier_id = EXCLUDED.tier_id,
            status = EXCLUDED.status,
            billing_period = EXCLUDED.billing_period,
            google_play_base_plan_id = COALESCE(EXCLUDED.google_play_base_plan_id, public.subscription_payments.google_play_base_plan_id),
            metadata = public.subscription_payments.metadata || EXCLUDED.metadata,
            updated_at = NOW();
    END IF;

    IF v_admin_override_active THEN
        RETURN jsonb_build_object(
            'success', true,
            'skipped_due_to_admin_override', true,
            'user_id', p_user_id,
            'subscription_tier', v_prev_tier,
            'subscription_source', v_prev_source,
            'subscription_expires_at', v_prev_expires
        );
    END IF;

    -- Update app_users with authoritative Google Play state
    UPDATE public.app_users
    SET
        subscription_tier = v_effective_tier,
        subscription_expires_at = p_expires_at,
        subscription_auto_renew = CASE
            WHEN v_internal_status IN ('active', 'grace_period') THEN COALESCE(p_auto_renew, FALSE)
            ELSE FALSE
        END,
        subscription_source = 'google_play',
        subscription_status = v_internal_status,
        google_play_product_id = COALESCE(NULLIF(TRIM(p_product_id), ''), google_play_product_id),
        google_play_base_plan_id = COALESCE(NULLIF(TRIM(p_base_plan_id), ''), google_play_base_plan_id),
        google_play_purchase_token = COALESCE(NULLIF(TRIM(p_purchase_token), ''), google_play_purchase_token),
        google_play_order_id = COALESCE(NULLIF(TRIM(p_order_id), ''), google_play_order_id),
        updated_at = NOW()
    WHERE id = p_user_id;

    -- Sync ONLY creator-owned stores (never overwrite another owner's store via co-owner membership)
    UPDATE public.stores
    SET
        subscription_tier = v_effective_tier,
        subscription_expires_at = p_expires_at,
        subscription_auto_renew = CASE
            WHEN v_internal_status IN ('active', 'grace_period') THEN COALESCE(p_auto_renew, FALSE)
            ELSE FALSE
        END,
        updated_at = NOW()
    WHERE billing_owner_id = p_user_id
       OR (
           billing_owner_id IS NULL
           AND id IN (
               SELECT store_id FROM public.store_members
               WHERE user_id = p_user_id AND LOWER(TRIM(role)) = 'owner'
           )
       );

    PERFORM public.reconcile_user_pos_slots(p_user_id);

    -- Send clean in-app notification on meaningful state changes
    IF v_effective_tier <> 'free' AND v_effective_tier <> v_prev_tier THEN
        v_notify_title := v_tier_name || ' Activated';
        v_notify_message := 'Your Google Play subscription to ' || v_tier_name || ' is now active' ||
            CASE WHEN p_expires_at IS NOT NULL THEN ' until ' || TO_CHAR(p_expires_at, 'Mon DD, YYYY') || '.' ELSE '.' END;
    ELSIF v_internal_status = 'grace_period' AND v_prev_tier <> 'free' THEN
        v_notify_title := 'Payment Retry Needed';
        v_notify_message := 'Google Play could not renew your ' || v_tier_name || ' plan. Please update your payment method in Google Play to avoid interruption.';
    ELSIF v_effective_tier = 'free' AND v_prev_tier <> 'free' THEN
        v_notify_title := 'Subscription Ended';
        v_notify_message := 'Your subscription has ended and your account returned to Free Tier. All store items and POS history remain safely saved.';
    END IF;

    IF v_notify_title IS NOT NULL THEN
        BEGIN
            INSERT INTO public.notifications (
                receiver_user_id,
                type,
                title,
                message,
                read,
                created_at
            ) VALUES (
                p_user_id,
                'subscription_update',
                v_notify_title,
                v_notify_message,
                FALSE,
                NOW()
            );
        EXCEPTION WHEN OTHERS THEN
            NULL;
        END;
    END IF;

    RETURN jsonb_build_object(
        'success', true,
        'skipped_due_to_admin_override', false,
        'user_id', p_user_id,
        'subscription_tier', v_effective_tier,
        'tier_name', v_tier_name,
        'subscription_source', 'google_play',
        'subscription_status', v_internal_status,
        'subscription_expires_at', p_expires_at,
        'subscription_auto_renew', CASE WHEN v_internal_status IN ('active', 'grace_period') THEN COALESCE(p_auto_renew, FALSE) ELSE FALSE END
    );
END;
$$;

REVOKE ALL ON FUNCTION public.sync_google_play_subscription(
    UUID, TEXT, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ, BOOLEAN, NUMERIC, TEXT, TEXT, TEXT, JSONB
) FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION public.sync_google_play_subscription(
    UUID, TEXT, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ, BOOLEAN, NUMERIC, TEXT, TEXT, TEXT, JSONB
) TO service_role;

COMMIT;
