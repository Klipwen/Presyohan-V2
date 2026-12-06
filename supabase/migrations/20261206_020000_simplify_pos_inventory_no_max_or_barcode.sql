-- Migration: Stage 2 Cleanup - Simplify POS Inventory (Remove stock_max & barcode)
-- Date: December 6, 2026
-- Keeps only stock_quantity (default 0) and low_stock_threshold (default 10) on public.products.

BEGIN;

-- 1. Drop unused barcode index and columns safely
DROP INDEX IF EXISTS public.idx_products_store_barcode;

ALTER TABLE public.products DROP COLUMN IF EXISTS stock_max;
ALTER TABLE public.products DROP COLUMN IF EXISTS barcode;

-- 2. Recreate get_pos_store_products without stock_max or barcode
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
    low_stock_threshold INTEGER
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
        GREATEST(COALESCE(p.low_stock_threshold, 10), 0) AS low_stock_threshold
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
      )
    ORDER BY p.name ASC;
END;
$$;

GRANT EXECUTE ON FUNCTION public.get_pos_store_products(UUID, TEXT, TEXT) TO authenticated;

-- 3. Replace update_product_stock with clean 3-argument signature (stock_quantity + low_stock_threshold)
DROP FUNCTION IF EXISTS public.update_product_stock(UUID, INTEGER, INTEGER, INTEGER, TEXT);
DROP FUNCTION IF EXISTS public.update_product_stock(UUID, INTEGER, INTEGER);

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

    IF public.get_pos_member_role(v_row.store_id) IS NULL THEN
        RAISE EXCEPTION 'Permission denied for this store.';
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

COMMIT;
