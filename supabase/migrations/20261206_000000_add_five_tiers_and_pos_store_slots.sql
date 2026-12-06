-- Migration: Stage 1 — 5-Tier VIP Architecture, Dynamic max_pos_stores & Per-Store POS Upgrade Slots
-- Date: December 6, 2026
-- Supports: free, pro, vip (Single), vip_multi (Admin-editable max_pos_stores), vip_chain (Unlimited POS)

BEGIN;

-- ============================================================================
-- 1. Add dynamic max_pos_stores & description columns to subscription_tiers
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'max_pos_stores'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN max_pos_stores INTEGER NOT NULL DEFAULT 0;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'subscription_tiers' AND column_name = 'description'
    ) THEN
        ALTER TABLE public.subscription_tiers ADD COLUMN description TEXT DEFAULT NULL;
    END IF;
END $$;

-- ============================================================================
-- 2. Add per-store POS upgrade columns to stores
-- ============================================================================
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'stores' AND column_name = 'is_pos_upgraded'
    ) THEN
        ALTER TABLE public.stores ADD COLUMN is_pos_upgraded BOOLEAN NOT NULL DEFAULT false;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'stores' AND column_name = 'pos_upgraded_at'
    ) THEN
        ALTER TABLE public.stores ADD COLUMN pos_upgraded_at TIMESTAMPTZ DEFAULT NULL;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_stores_billing_owner_pos
    ON public.stores (billing_owner_id, is_pos_upgraded);

-- ============================================================================
-- 3. Align existing tiers & seed vip_multi + vip_chain (without clobbering Admin edits)
-- ============================================================================
UPDATE public.subscription_tiers
SET
    display_order = 1,
    max_pos_stores = 0,
    description = COALESCE(description, 'Ideal for micro sari-sari stores & single vendors.')
WHERE tier_id = 'free';

UPDATE public.subscription_tiers
SET
    display_order = 2,
    max_pos_stores = 0,
    description = COALESCE(description, 'Ideal for growing single & multi-branch retail stores.')
WHERE tier_id = 'pro';

UPDATE public.subscription_tiers
SET
    display_order = 3,
    max_pos_stores = CASE WHEN COALESCE(max_pos_stores, 0) = 0 THEN 1 ELSE max_pos_stores END,
    description = COALESCE(description, 'Unlocks the full POS System (Checkout, Inventory, Utang & Reports) for 1 Upgraded Store.')
WHERE tier_id = 'vip';

INSERT INTO public.subscription_tiers (
    tier_id, name, price, discount_percent, promo_price, promo_badge, cta_button_text,
    billing_period, trial_days, display_order,
    max_stores, max_pos_stores, max_items_per_store, max_staff_per_store, max_categories_per_store,
    max_ai_parses_per_day, max_photo_scans_per_day, max_suki_partners, max_presyohan_stores, max_internet_searches_per_day,
    has_excel_export, has_pdf_export, has_notes_export, has_price_cloning, has_customer_pairing, has_priority_support,
    merchant_benefits, customer_benefits, description
) VALUES
(
    'vip_multi',
    'VIP Multi',
    499.00,
    0,
    NULL,
    'MULTI-BRANCH POS',
    'UPGRADE TO VIP MULTI (₱499/MO)',
    'month',
    0,
    4,
    999999,
    3,
    999999,
    999999,
    999999,
    50,
    50,
    999999,
    999999,
    999999,
    true,
    true,
    true,
    true,
    true,
    true,
    '["Up to 3 Upgraded POS Stores", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Store Expenses", "Unlimited Stores, Items & Staff", "50 AI Parses / day", "Unlimited PDF & Excel Exports", "24/7 VIP Priority Support"]'::jsonb,
    '["Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"]'::jsonb,
    'Full POS System for growing multi-branch owners with flexible upgraded store slots.'
),
(
    'vip_chain',
    'VIP Chain',
    899.00,
    0,
    NULL,
    'UNLIMITED POS',
    'UPGRADE TO VIP CHAIN (₱899/MO)',
    'month',
    0,
    5,
    999999,
    999999,
    999999,
    999999,
    999999,
    100,
    100,
    999999,
    999999,
    999999,
    true,
    true,
    true,
    true,
    true,
    true,
    '["Unlimited Upgraded POS Stores", "Auto-Unlock POS on Every New Branch", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Net Profit Reports", "100 AI Parses / day", "Unlimited PDF & Excel Exports", "24/7 VIP Priority Support"]'::jsonb,
    '["Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"]'::jsonb,
    'Unlimited Upgraded POS Stores for high-volume chains & enterprise store owners.'
)
ON CONFLICT (tier_id) DO NOTHING;

-- ============================================================================
-- 4. Helper function: enforce a user's POS upgraded store slot ceiling safely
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
        -- Standard tiers (Free / PRO): disable POS mode without deleting any POS records
        UPDATE public.stores
        SET is_pos_upgraded = false,
            updated_at = NOW()
        WHERE (billing_owner_id = p_user_id
               OR id IN (SELECT store_id FROM public.store_members WHERE user_id = p_user_id AND role = 'owner'))
          AND is_pos_upgraded = true;

    ELSIF v_max_pos >= 999999 THEN
        -- VIP Chain (Unlimited POS): automatically unlock all owned stores
        UPDATE public.stores
        SET is_pos_upgraded = true,
            pos_upgraded_at = COALESCE(pos_upgraded_at, NOW()),
            updated_at = NOW()
        WHERE (billing_owner_id = p_user_id
               OR id IN (SELECT store_id FROM public.store_members WHERE user_id = p_user_id AND role = 'owner'))
          AND is_standard_store = false
          AND is_pos_upgraded = false;

    ELSE
        -- Finite POS slots (e.g., VIP Single = 1 or VIP Multi = N):
        -- Keep the oldest N upgraded stores and turn off any excess slots safely.
        WITH ranked_upgraded AS (
            SELECT id,
                   ROW_NUMBER() OVER (ORDER BY COALESCE(pos_upgraded_at, created_at) ASC, id ASC) AS rn
            FROM public.stores
            WHERE (billing_owner_id = p_user_id
                   OR id IN (SELECT store_id FROM public.store_members WHERE user_id = p_user_id AND role = 'owner'))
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
-- 5. Update sync_user_stores_tier trigger to also reconcile POS slots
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
           OR id IN (
               SELECT store_id FROM public.store_members
               WHERE user_id = NEW.id AND role = 'owner'
           );

        PERFORM public.reconcile_user_pos_slots(NEW.id);
    END IF;
    RETURN NEW;
END;
$$;

-- ============================================================================
-- 6. Trigger when Admin changes max_pos_stores on a tier (live dynamic reconciliation!)
-- ============================================================================
CREATE OR REPLACE FUNCTION public.sync_tier_pos_limit_changes()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    u RECORD;
BEGIN
    IF OLD.max_pos_stores IS DISTINCT FROM NEW.max_pos_stores THEN
        FOR u IN
            SELECT id FROM public.app_users
            WHERE LOWER(COALESCE(subscription_tier, 'free')) = LOWER(NEW.tier_id)
        LOOP
            PERFORM public.reconcile_user_pos_slots(u.id);
        END LOOP;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trigger_sync_tier_pos_limit_changes ON public.subscription_tiers;
CREATE TRIGGER trigger_sync_tier_pos_limit_changes
AFTER UPDATE OF max_pos_stores ON public.subscription_tiers
FOR EACH ROW
EXECUTE FUNCTION public.sync_tier_pos_limit_changes();

-- ============================================================================
-- 7. Update override_subscription_tier RPC to support all 5 tiers cleanly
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
        subscription_auto_renew = false,
        updated_at = NOW()
    WHERE id = target_user_id;

    UPDATE public.stores
    SET
        subscription_tier = v_clean_tier,
        subscription_expires_at = CASE WHEN v_clean_tier = 'free' THEN NULL ELSE expires_at END,
        subscription_auto_renew = false,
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
-- 8. Update process_subscription_payment_success RPC to allow all 5 tiers
-- ============================================================================
CREATE OR REPLACE FUNCTION public.process_subscription_payment_success(
    p_user_id UUID,
    p_tier_id VARCHAR,
    p_amount NUMERIC,
    p_payment_method VARCHAR DEFAULT 'paymongo',
    p_checkout_id VARCHAR DEFAULT NULL,
    p_payment_id VARCHAR DEFAULT NULL,
    p_customer_email VARCHAR DEFAULT NULL,
    p_metadata JSONB DEFAULT '{}'::jsonb
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_target_tier VARCHAR;
    v_current_expires_at TIMESTAMPTZ;
    v_new_expires_at TIMESTAMPTZ;
    v_tier_name TEXT;
    v_result JSONB;
BEGIN
    v_target_tier := LOWER(TRIM(COALESCE(p_tier_id, 'pro')));
    IF v_target_tier NOT IN ('free', 'pro', 'vip', 'vip_multi', 'vip_chain') THEN
        v_target_tier := 'pro';
    END IF;

    SELECT subscription_expires_at
    INTO v_current_expires_at
    FROM public.app_users
    WHERE id = p_user_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'User with ID % not found.', p_user_id;
    END IF;

    IF v_current_expires_at IS NOT NULL AND v_current_expires_at > NOW() THEN
        v_new_expires_at := v_current_expires_at + INTERVAL '30 days';
    ELSE
        v_new_expires_at := NOW() + INTERVAL '30 days';
    END IF;

    UPDATE public.app_users
    SET
        subscription_tier = v_target_tier,
        subscription_expires_at = v_new_expires_at,
        updated_at = NOW()
    WHERE id = p_user_id;

    UPDATE public.stores
    SET
        subscription_tier = v_target_tier,
        subscription_expires_at = v_new_expires_at,
        updated_at = NOW()
    WHERE billing_owner_id = p_user_id
       OR id IN (SELECT store_id FROM public.store_members WHERE user_id = p_user_id AND role = 'owner');

    PERFORM public.reconcile_user_pos_slots(p_user_id);

    IF p_checkout_id IS NOT NULL THEN
        UPDATE public.subscription_payments
        SET
            status = 'paid',
            paymongo_payment_id = COALESCE(p_payment_id, paymongo_payment_id),
            updated_at = NOW(),
            metadata = metadata || p_metadata
        WHERE paymongo_checkout_id = p_checkout_id;

        IF NOT FOUND THEN
            INSERT INTO public.subscription_payments (
                user_id, tier_id, amount, payment_method,
                paymongo_checkout_id, paymongo_payment_id, status,
                customer_email, metadata
            ) VALUES (
                p_user_id, v_target_tier, p_amount, p_payment_method,
                p_checkout_id, p_payment_id, 'paid',
                p_customer_email, p_metadata
            );
        END IF;
    ELSE
        INSERT INTO public.subscription_payments (
            user_id, tier_id, amount, payment_method,
            paymongo_checkout_id, paymongo_payment_id, status,
            customer_email, metadata
        ) VALUES (
            p_user_id, v_target_tier, p_amount, p_payment_method,
            p_checkout_id, p_payment_id, 'paid',
            p_customer_email, p_metadata
        );
    END IF;

    SELECT COALESCE(name, UPPER(v_target_tier)) INTO v_tier_name
    FROM public.subscription_tiers
    WHERE tier_id = v_target_tier;

    v_result := jsonb_build_object(
        'success', true,
        'user_id', p_user_id,
        'subscription_tier', v_target_tier,
        'subscription_expires_at', v_new_expires_at,
        'amount', p_amount,
        'tier_name', COALESCE(v_tier_name, UPPER(v_target_tier))
    );

    RETURN v_result;
END;
$$;

-- ============================================================================
-- 9. Update create_store RPC to auto-upgrade new stores for VIP Chain owners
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
  v_max_pos_stores INT;
  v_current_owned_count INT;
  v_auto_pos BOOLEAN := false;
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

  SELECT COALESCE(max_stores, 1), COALESCE(max_pos_stores, 0)
  INTO v_max_stores, v_max_pos_stores
  FROM public.subscription_tiers
  WHERE tier_id = v_effective_tier;

  v_max_stores := COALESCE(v_max_stores, 1);
  v_max_pos_stores := COALESCE(v_max_pos_stores, 0);

  SELECT COUNT(DISTINCT store_id) INTO v_current_owned_count
  FROM public.store_members
  WHERE user_id = v_user_id AND role = 'owner';

  IF v_current_owned_count >= v_max_stores THEN
    RAISE EXCEPTION 'Store limit reached. Your current plan allows up to % store(s). Please upgrade to create more stores.', v_max_stores;
  END IF;

  -- VIP Chain (Unlimited POS) auto-unlocks every newly created store
  IF v_max_pos_stores >= 999999 THEN
    v_auto_pos := true;
  END IF;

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
    v_auto_pos,
    CASE WHEN v_auto_pos THEN NOW() ELSE NULL END
  )
  RETURNING id INTO v_store_id;

  INSERT INTO public.store_members (store_id, user_id, role)
  VALUES (v_store_id, v_user_id, 'owner');

  RETURN v_store_id;
END;
$$;

GRANT EXECUTE ON FUNCTION public.create_store(TEXT, TEXT, TEXT) TO authenticated;

-- ============================================================================
-- 10. Per-Store POS Slot Management RPCs (Owner chooses which stores upgrade!)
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

    SELECT EXISTS (
        SELECT 1 FROM public.store_members
        WHERE store_id = p_store_id AND user_id = v_user_id AND role = 'owner'
    ) INTO v_is_owner;

    IF NOT v_is_owner AND NOT v_is_admin THEN
        RAISE EXCEPTION 'Only store owners can manage POS store upgrades.';
    END IF;

    SELECT COALESCE(billing_owner_id, v_user_id) INTO v_owner_id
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

        SELECT COUNT(*) INTO v_other_upgraded
        FROM public.stores
        WHERE (billing_owner_id = v_owner_id
               OR id IN (SELECT store_id FROM public.store_members WHERE user_id = v_owner_id AND role = 'owner'))
          AND is_pos_upgraded = true
          AND id <> p_store_id;

        IF v_max_pos < 999999 AND v_other_upgraded >= v_max_pos THEN
            RAISE EXCEPTION 'POS store slot limit reached (%/%). Upgrade your VIP plan or switch a slot from another store.', v_other_upgraded, v_max_pos;
        END IF;

        UPDATE public.stores
        SET is_pos_upgraded = true,
            pos_upgraded_at = COALESCE(pos_upgraded_at, NOW()),
            billing_owner_id = v_owner_id,
            updated_at = NOW()
        WHERE id = p_store_id;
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
        'tier_id', v_effective_tier,
        'max_pos_stores', v_max_pos,
        'upgraded_count', v_final_upgraded,
        'remaining_slots', CASE WHEN v_max_pos >= 999999 THEN 999999 ELSE GREATEST(v_max_pos - v_final_upgraded, 0) END,
        'is_unlimited', (v_max_pos >= 999999)
    );
END;
$$;

GRANT EXECUTE ON FUNCTION public.toggle_store_pos_upgrade(UUID, BOOLEAN) TO authenticated;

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
                'is_pos_upgraded', s.is_pos_upgraded,
                'pos_upgraded_at', s.pos_upgraded_at
            ) ORDER BY s.created_at ASC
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
