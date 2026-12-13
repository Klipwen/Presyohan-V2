// Supabase Edge Function: sync-play-store-pricing
// Admin-only function triggered by Web Admin (SubscriptionManagement.jsx) to push
// updated Monthly and/or Yearly PHP prices directly to Google Play Console via
// Android Publisher API v3 (monetization.subscriptions.patch + optional migratePrices).

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import {
  corsHeaders,
  getGooglePlayAccessToken,
  getPlayPackageName,
  jsonResponse,
} from "../_shared/googlePlayAuth.ts";

interface MoneyObj {
  currencyCode: string;
  units: string;
  nanos?: number;
}

function toGoogleMoney(amountPhp: number, currencyCode = "PHP"): MoneyObj {
  const safe = Math.max(0, Number(amountPhp) || 0);
  const units = Math.floor(safe);
  const nanos = Math.round((safe - units) * 1_000_000_000);
  const money: MoneyObj = { currencyCode, units: String(units) };
  if (nanos > 0) {
    money.nanos = nanos;
  }
  return money;
}

interface ConvertedRegionResult {
  convertedRegionPrices: Record<string, { regionCode?: string; price?: MoneyObj }>;
  convertedOtherRegionsPrice?: { usdPrice?: MoneyObj; eurPrice?: MoneyObj };
  regionVersion?: string;
}

async function fetchConvertedRegionPrices(
  packageName: string,
  accessToken: string,
  price: MoneyObj
): Promise<ConvertedRegionResult> {
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
    `${encodeURIComponent(packageName)}/pricing:convertRegionPrices`;

  const resp = await fetch(url, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ price }),
  });

  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    const msg = data?.error?.message || JSON.stringify(data);
    throw new Error(`Google Play convertRegionPrices failed (${resp.status}): ${msg}`);
  }

  return {
    convertedRegionPrices: (data?.convertedRegionPrices || {}) as Record<
      string,
      { regionCode?: string; price?: MoneyObj }
    >,
    convertedOtherRegionsPrice: data?.convertedOtherRegionsPrice,
    regionVersion: data?.regionVersion?.version || data?.regionsVersion?.version,
  };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed." }, 405);
  }

  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") || "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";

    const authHeader = req.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return jsonResponse({ error: "Missing authorization token." }, 401);
    }

    // 1. Verify caller is an authenticated Admin
    const userClient = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });
    const { data: userData, error: userErr } = await userClient.auth.getUser();
    if (userErr || !userData?.user) {
      return jsonResponse({ error: "Invalid session." }, 401);
    }

    const serviceClient = createClient(supabaseUrl, supabaseServiceKey);
    const { data: adminRow } = await serviceClient
      .from("app_users")
      .select("role")
      .eq("id", userData.user.id)
      .maybeSingle();

    if (adminRow?.role !== "admin") {
      return jsonResponse({ error: "Admin privileges required." }, 403);
    }

    // 2. Read tier config & request parameters
    const body = await req.json().catch(() => ({}));
    const tierId = String(body.tierId || body.tier_id || "").trim().toLowerCase();
    const regionCode = String(body.regionCode || "PH").trim().toUpperCase();
    const currencyCode = String(body.currencyCode || "PHP").trim().toUpperCase();
    const migrateExisting = Boolean(body.migrateExisting ?? false);

    if (!tierId || tierId === "free") {
      return jsonResponse({ error: "A paid tierId (pro, vip, vip_multi, vip_chain) is required." }, 400);
    }

    const { data: tierRow, error: tierErr } = await serviceClient
      .from("subscription_tiers")
      .select("tier_id, price, yearly_price, google_play_product_id, play_monthly_plan_id, play_yearly_plan_id")
      .eq("tier_id", tierId)
      .maybeSingle();

    if (tierErr || !tierRow) {
      return jsonResponse({ error: `Subscription tier '${tierId}' not found.` }, 404);
    }

    const productId = String(body.productId || tierRow.google_play_product_id || "").trim();
    const monthlyPlanId = String(body.monthlyPlanId || tierRow.play_monthly_plan_id || "").trim();
    const yearlyPlanId = String(body.yearlyPlanId || tierRow.play_yearly_plan_id || "").trim();
    const monthlyPrice = body.monthlyPrice != null ? Number(body.monthlyPrice) : Number(tierRow.price);
    const yearlyPrice =
      body.yearlyPrice != null
        ? Number(body.yearlyPrice)
        : tierRow.yearly_price != null
        ? Number(tierRow.yearly_price)
        : null;

    if (!productId) {
      return jsonResponse({ error: "google_play_product_id is not configured for this tier." }, 400);
    }

    const packageName = getPlayPackageName();
    const accessToken = await getGooglePlayAccessToken();
    const subUrl =
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
      `${encodeURIComponent(packageName)}/subscriptions/${encodeURIComponent(productId)}`;

    // 3. Fetch live subscription object from Play Console
    const getResp = await fetch(subUrl, {
      method: "GET",
      headers: {
        Authorization: `Bearer ${accessToken}`,
        Accept: "application/json",
      },
    });
    const subscription = await getResp.json().catch(() => ({}));
    if (!getResp.ok) {
      const msg = subscription?.error?.message || JSON.stringify(subscription);
      return jsonResponse(
        { error: `Could not fetch Play subscription '${productId}' (${getResp.status}): ${msg}` },
        502
      );
    }

    const basePlans = Array.isArray(subscription.basePlans) ? subscription.basePlans : [];
    const updatedPlans: Array<{ planId: string; price: number }> = [];
    let liveRegionsVersion: string =
      subscription?.regionsVersion?.version || "";

    for (const plan of basePlans) {
      const pid = String(plan.basePlanId || "");
      let newPrice: number | null = null;
      if (monthlyPlanId && pid === monthlyPlanId && Number.isFinite(monthlyPrice) && monthlyPrice > 0) {
        newPrice = monthlyPrice;
      } else if (yearlyPlanId && pid === yearlyPlanId && yearlyPrice != null && Number.isFinite(yearlyPrice) && yearlyPrice > 0) {
        newPrice = yearlyPrice;
      }

      if (newPrice == null) continue;

      const targetMoney = toGoogleMoney(newPrice, currencyCode);
      const converted = await fetchConvertedRegionPrices(packageName, accessToken, targetMoney);
      if (converted.regionVersion) {
        liveRegionsVersion = converted.regionVersion;
      }

      const existingConfigs = Array.isArray(plan.regionalConfigs) ? plan.regionalConfigs : [];
      const existingAvail = new Map<string, boolean>();
      let anyEnabled = false;
      for (const cfg of existingConfigs) {
        const rc = String((cfg as Record<string, unknown>).regionCode || "").toUpperCase();
        if (!rc) continue;
        const avail = Boolean((cfg as Record<string, unknown>).newSubscriberAvailability ?? true);
        existingAvail.set(rc, avail);
        if (avail) anyEnabled = true;
      }
      const defaultAvail = existingAvail.size > 0 ? anyEnabled : true;

      const nextConfigs: Array<Record<string, unknown>> = [];
      let hasPrimaryRegion = false;

      for (const [rcKey, entry] of Object.entries(converted.convertedRegionPrices)) {
        const code = String(entry?.regionCode || rcKey || "").toUpperCase();
        if (!code) continue;
        const priceObj = code === regionCode ? targetMoney : entry?.price;
        if (!priceObj) continue;
        if (code === regionCode) hasPrimaryRegion = true;
        nextConfigs.push({
          regionCode: code,
          newSubscriberAvailability:
            code === regionCode
              ? true
              : existingAvail.has(code)
              ? existingAvail.get(code)
              : defaultAvail,
          price: priceObj,
        });
      }

      if (!hasPrimaryRegion) {
        nextConfigs.push({
          regionCode,
          newSubscriberAvailability: true,
          price: targetMoney,
        });
      }

      plan.regionalConfigs = nextConfigs;

      if (
        converted.convertedOtherRegionsPrice?.usdPrice &&
        converted.convertedOtherRegionsPrice?.eurPrice
      ) {
        plan.otherRegionsConfig = {
          usdPrice: converted.convertedOtherRegionsPrice.usdPrice,
          eurPrice: converted.convertedOtherRegionsPrice.eurPrice,
          newSubscriberAvailability: Boolean(
            plan.otherRegionsConfig?.newSubscriberAvailability ?? defaultAvail
          ),
        };
      }

      updatedPlans.push({ planId: pid, price: newPrice });
    }

    if (updatedPlans.length === 0) {
      return jsonResponse(
        {
          error: `No matching base plans (${monthlyPlanId || "-"} / ${yearlyPlanId || "-"}) found on Play product '${productId}'.`,
        },
        400
      );
    }

    // 4. Patch subscription basePlans in Play Console using Google's live regionVersion
    const regionsVersion = liveRegionsVersion || "2022/02";
    const patchUrl =
      `${subUrl}?updateMask=basePlans&regionsVersion.version=${encodeURIComponent(regionsVersion)}`;

    const patchResp = await fetch(patchUrl, {
      method: "PATCH",
      headers: {
        Authorization: `Bearer ${accessToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        packageName,
        productId,
        basePlans,
      }),
    });

    const patchData = await patchResp.json().catch(() => ({}));
    if (!patchResp.ok) {
      const msg = patchData?.error?.message || JSON.stringify(patchData);
      return jsonResponse(
        { error: `Google Play price update failed (${patchResp.status}): ${msg}` },
        502
      );
    }

    // 5. Optional: trigger existing subscriber migration for updated base plans
    const migrationResults: Array<{ planId: string; ok: boolean; note?: string }> = [];
    if (migrateExisting) {
      for (const up of updatedPlans) {
        const migrateUrl =
          `${subUrl}/basePlans/${encodeURIComponent(up.planId)}:migratePrices`;
        const migResp = await fetch(migrateUrl, {
          method: "POST",
          headers: {
            Authorization: `Bearer ${accessToken}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            regionalPriceMigrations: [
              {
                regionCode,
                oldestAllowedPriceVersionTime: new Date().toISOString(),
                priceIncreaseType: "PRICE_INCREASE_TYPE_OPT_OUT",
              },
            ],
            regionsVersion: { version: regionsVersion },
          }),
        });
        if (migResp.ok) {
          migrationResults.push({ planId: up.planId, ok: true });
        } else {
          const migErr = await migResp.text().catch(() => "");
          migrationResults.push({ planId: up.planId, ok: false, note: migErr.slice(0, 200) });
        }
      }
    }

    // 6. Stamp audit timestamp in subscription_tiers
    const syncedAt = new Date().toISOString();
    await serviceClient
      .from("subscription_tiers")
      .update({ last_play_sync_at: syncedAt, updated_at: syncedAt })
      .eq("tier_id", tierId);

    return jsonResponse({
      success: true,
      tier_id: tierId,
      product_id: productId,
      region_code: regionCode,
      regions_version: regionsVersion,
      updated_plans: updatedPlans,
      migrations: migrationResults,
      synced_at: syncedAt,
    });
  } catch (err) {
    console.error("sync-play-store-pricing error:", err);
    const message = err instanceof Error ? err.message : "Unexpected Play pricing sync error.";
    return jsonResponse({ error: message }, 500);
  }
});
