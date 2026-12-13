-- Migration: Stage 3 — Google Play Billing 9.0+ Schema, Sync RPC, Admin Override Protection & Safe RLS Lock
-- Date: December 13, 2026
-- Idempotent & zero-downtime safe for live Phase 1 PROMO_CLAIM_FREE users until billing_runtime_config.lock_client_tier_updates = true

BEGIN;

-- ============================================================================
-- 1. Extend app_users with Google Play billing source, status & token columns
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'subscription_source'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN subscription_source VARCHAR NOT NULL DEFAULT 'free';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'subscription_status'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN subscription_status VARCHAR NOT NULL DEFAULT 'inactive';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'google_play_product_id'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN google_play_product_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'google_play_base_plan_id'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN google_play_base_plan_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'google_play_purchase_token'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN google_play_purchase_token TEXT DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'app_users' AND column_name = 'google_play_order_id'
    ) THEN
        ALTER TABLE public.app_users ADD COLUMN google_play_order_id VARCHAR DEFAULT NULL;
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS idx_app_users_play_purchase_token_unique
    ON public.app_users (google_play_purchase_token)
    WHERE google_play_purchase_token IS NOT NULL;

-- Safe one-time backfill for existing users already on a non-free tier
UPDATE public.app_users
SET
    subscription_source = CASE
        WHEN subscription_expires_at IS NULL THEN 'admin_override'
        ELSE 'promo_claim'
    END,
    subscription_status = CASE
        WHEN subscription_expires_at IS NOT NULL AND subscription_expires_at <= NOW() THEN 'expired'
        ELSE 'active'
    END
WHERE LOWER(COALESCE(subscription_tier, 'free')) <> 'free'
  AND subscription_source = 'free';

-- ============================================================================
-- 2. Extend subscription_tiers with Yearly Price & Google Play SKU Mapping
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'yearly_price'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN yearly_price NUMERIC DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'google_play_product_id'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN google_play_product_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'play_monthly_plan_id'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN play_monthly_plan_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'play_yearly_plan_id'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN play_yearly_plan_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'active_play_offer_id'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN active_play_offer_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'last_play_sync_at'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN last_play_sync_at TIMESTAMPTZ DEFAULT NULL;
    END IF;
END $$;

-- Seed default Google Play SKU & Base Plan IDs without overwriting custom Admin edits
UPDATE public.subscription_tiers
SET
    yearly_price = COALESCE(yearly_price, 999.00),
    google_play_product_id = COALESCE(google_play_product_id, 'presyohan_pro'),
    play_monthly_plan_id = COALESCE(play_monthly_plan_id, 'pro-monthly'),
    play_yearly_plan_id = COALESCE(play_yearly_plan_id, 'pro-yearly')
WHERE tier_id = 'pro';

UPDATE public.subscription_tiers
SET
    yearly_price = COALESCE(yearly_price, 2990.00),
    google_play_product_id = COALESCE(google_play_product_id, 'presyohan_vip'),
    play_monthly_plan_id = COALESCE(play_monthly_plan_id, 'vip-monthly'),
    play_yearly_plan_id = COALESCE(play_yearly_plan_id, 'vip-yearly')
WHERE tier_id = 'vip';

UPDATE public.subscription_tiers
SET
    yearly_price = COALESCE(yearly_price, 4990.00),
    google_play_product_id = COALESCE(google_play_product_id, 'presyohan_vip_multi'),
    play_monthly_plan_id = COALESCE(play_monthly_plan_id, 'vip-multi-monthly'),
    play_yearly_plan_id = COALESCE(play_yearly_plan_id, 'vip-multi-yearly')
WHERE tier_id = 'vip_multi';

UPDATE public.subscription_tiers
SET
    yearly_price = COALESCE(yearly_price, 8990.00),
    google_play_product_id = COALESCE(google_play_product_id, 'presyohan_vip_chain'),
    play_monthly_plan_id = COALESCE(play_monthly_plan_id, 'vip-chain-monthly'),
    play_yearly_plan_id = COALESCE(play_yearly_plan_id, 'vip-chain-yearly')
WHERE tier_id = 'vip_chain';

-- ============================================================================
-- 3. Extend subscription_payments with Idempotent Google Play Order Tracking
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_payments' AND column_name = 'google_play_order_id'
    ) THEN
        ALTER TABLE public.subscription_payments ADD COLUMN google_play_order_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_payments' AND column_name = 'google_play_purchase_token'
    ) THEN
        ALTER TABLE public.subscription_payments ADD COLUMN google_play_purchase_token TEXT DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_payments' AND column_name = 'google_play_product_id'
    ) THEN
        ALTER TABLE public.subscription_payments ADD COLUMN google_play_product_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_payments' AND column_name = 'google_play_base_plan_id'
    ) THEN
        ALTER TABLE public.subscription_payments ADD COLUMN google_play_base_plan_id VARCHAR DEFAULT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_payments' AND column_name = 'subscription_source'
    ) THEN
        ALTER TABLE public.subscription_payments ADD COLUMN subscription_source VARCHAR DEFAULT 'google_play';
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS idx_subscription_payments_play_order_unique
    ON public.subscription_payments (google_play_order_id)
    WHERE google_play_order_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_subscription_payments_play_token
    ON public.subscription_payments (google_play_purchase_token)
    WHERE google_play_purchase_token IS NOT NULL;

-- ============================================================================
-- 4. Runtime Billing Cutover Switch (Zero-Downtime Client Write Protection)
-- ============================================================================
CREATE TABLE IF NOT EXISTS public.billing_runtime_config (
    id TEXT PRIMARY KEY DEFAULT 'default' CHECK (id = 'default'),
    lock_client_tier_updates BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.billing_runtime_config (id, lock_client_tier_updates)
VALUES ('default', FALSE)
ON CONFLICT (id) DO NOTHING;

ALTER TABLE public.billing_runtime_config ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Allow authenticated read billing config" ON public.billing_runtime_config;
CREATE POLICY "Allow authenticated read billing config"
ON public.billing_runtime_config FOR SELECT
TO authenticated
USING (true);

DROP POLICY IF EXISTS "Allow admin write billing config" ON public.billing_runtime_config;
CREATE POLICY "Allow admin write billing config"
ON public.billing_runtime_config FOR ALL
TO authenticated
USING (public.is_admin())
WITH CHECK (public.is_admin());

-- Trigger: Always block clients from forging Google Play / Admin Override fields;
-- once lock_client_tier_updates = TRUE, also block direct client edits to tier/expiry.
CREATE OR REPLACE FUNCTION public.protect_app_users_billing_columns()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_lock_all BOOLEAN := FALSE;
    v_jwt_role TEXT := COALESCE(auth.role(), '');
BEGIN
    -- Always allow Edge Functions (service_role), DB superuser/migrations, and verified Admins
    IF v_jwt_role = 'service_role'
       OR current_user IN ('postgres', 'supabase_admin')
       OR public.is_admin() THEN
        RETURN NEW;
    END IF;

    -- Immediately block any client from forging google_play/admin_override or modifying Play tokens
    IF NEW.subscription_source IS DISTINCT FROM OLD.subscription_source
       AND LOWER(COALESCE(NEW.subscription_source, '')) IN ('google_play', 'admin_override') THEN
        RAISE EXCEPTION 'Unauthorized subscription source modification.';
    END IF;

    IF NEW.google_play_product_id IS DISTINCT FROM OLD.google_play_product_id
       OR NEW.google_play_base_plan_id IS DISTINCT FROM OLD.google_play_base_plan_id
       OR NEW.google_play_purchase_token IS DISTINCT FROM OLD.google_play_purchase_token
       OR NEW.google_play_order_id IS DISTINCT FROM OLD.google_play_order_id THEN
        RAISE EXCEPTION 'Google Play billing fields can only be updated by server verification.';
    END IF;

    -- Once Play Billing is live in Production (lock_client_tier_updates = true),
    -- block all direct client edits to subscription tier, expiry, status, and auto_renew.
    SELECT COALESCE(lock_client_tier_updates, FALSE)
    INTO v_lock_all
    FROM public.billing_runtime_config
    WHERE id = 'default';

    IF v_lock_all THEN
        IF NEW.subscription_tier IS DISTINCT FROM OLD.subscription_tier
           OR NEW.subscription_expires_at IS DISTINCT FROM OLD.subscription_expires_at
           OR NEW.subscription_auto_renew IS DISTINCT FROM OLD.subscription_auto_renew
           OR NEW.subscription_source IS DISTINCT FROM OLD.subscription_source
           OR NEW.subscription_status IS DISTINCT FROM OLD.subscription_status THEN
            RAISE EXCEPTION 'Subscription updates must be verified through Google Play Billing.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trigger_protect_app_users_billing_columns ON public.app_users;
CREATE TRIGGER trigger_protect_app_users_billing_columns
BEFORE UPDATE ON public.app_users
FOR EACH ROW
EXECUTE FUNCTION public.protect_app_users_billing_columns();

-- ============================================================================
-- 5. Update override_subscription_tier RPC to stamp subscription_source = 'admin_override'
-- ============================================================================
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
    WHERE id IN (
        SELECT store_id FROM public.store_members
        WHERE user_id = target_user_id AND role = 'owner'
    )
    OR billing_owner_id = target_user_id;

    PERFORM public.reconcile_user_pos_slots(target_user_id);

    RETURN TRUE;
END;
$$;

-- ============================================================================
-- 6. Atomic Server-Only RPC: sync_google_play_subscription(...)
-- Called by Edge Functions (verify-google-play-subscription & google-play-rtdn-webhook)
-- ============================================================================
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

    -- Idempotently log payment audit record when an order ID is present and subscription is active/renewed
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
        subscription_expires_at = CASE WHEN v_effective_tier = 'free' THEN p_expires_at ELSE p_expires_at END,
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

    -- Sync all owned stores (trigger sync_user_stores_tier also runs reconcile_user_pos_slots)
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
       OR id IN (
           SELECT store_id FROM public.store_members
           WHERE user_id = p_user_id AND role = 'owner'
       );

    PERFORM public.reconcile_user_pos_slots(p_user_id);

    -- Send clean in-app notification on meaningful state changes (uses real notifications columns)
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
