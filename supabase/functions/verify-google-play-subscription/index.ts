// Supabase Edge Function: verify-google-play-subscription
// Called by Presyohan Mobile right after Google Play Billing purchase or Restore Purchases.
// 1. Authenticates caller's Supabase JWT
// 2. Queries Google Play SubscriptionsV2 API for authoritative state
// 3. Verifies obfuscatedExternalAccountId (anti-replay)
// 4. Acknowledges subscription immediately if pending (prevents 3-day auto-refund)
// 5. Calls atomic server-only RPC sync_google_play_subscription

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import {
  acknowledgePlaySubscription,
  corsHeaders,
  fetchPlaySubscriptionV2,
  getPlayPackageName,
  jsonResponse,
} from "../_shared/googlePlayAuth.ts";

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

    if (!supabaseUrl || !supabaseAnonKey || !supabaseServiceKey) {
      return jsonResponse({ error: "Supabase environment variables not configured." }, 500);
    }

    const authHeader = req.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return jsonResponse({ error: "Missing authorization token." }, 401);
    }

    const userClient = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });
    const { data: userData, error: userErr } = await userClient.auth.getUser();
    if (userErr || !userData?.user) {
      return jsonResponse({ error: "Invalid or expired user session." }, 401);
    }
    const userId = userData.user.id;

    const body = await req.json().catch(() => ({}));
    const purchaseToken = String(body.purchaseToken || body.purchase_token || "").trim();
    const expectedAmount = body.amount != null ? Number(body.amount) : null;
    const currency = String(body.currency || "PHP").trim();

    if (!purchaseToken) {
      return jsonResponse({ error: "purchaseToken is required." }, 400);
    }

    const packageName = getPlayPackageName();
    const playSub = await fetchPlaySubscriptionV2(packageName, purchaseToken);

    if (!playSub.productId) {
      return jsonResponse({ error: "Could not resolve Google Play product ID from purchase." }, 400);
    }

    // Prevent token replay across different Presyohan accounts
    if (
      playSub.obfuscatedExternalAccountId &&
      playSub.obfuscatedExternalAccountId.toLowerCase() !== userId.toLowerCase()
    ) {
      return jsonResponse(
        { error: "This Google Play subscription is already linked to another Presyohan account." },
        403
      );
    }

    // Acknowledge immediately if pending so Google Play never auto-refunds after 3 days
    let acknowledged = playSub.acknowledgementState === "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
    if (playSub.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING") {
      acknowledged = await acknowledgePlaySubscription(packageName, playSub.productId, purchaseToken);
    }

    const serviceClient = createClient(supabaseUrl, supabaseServiceKey);
    const billingPeriod =
      (playSub.basePlanId || "").toLowerCase().includes("year") ? "year" : "month";

    const { data: syncData, error: syncErr } = await serviceClient.rpc(
      "sync_google_play_subscription",
      {
        p_user_id: userId,
        p_product_id: playSub.productId,
        p_base_plan_id: playSub.basePlanId,
        p_purchase_token: purchaseToken,
        p_order_id: playSub.latestOrderId,
        p_play_state: playSub.subscriptionState,
        p_expires_at: playSub.expiryTime,
        p_auto_renew: playSub.autoRenewEnabled,
        p_amount: Number.isFinite(expectedAmount) ? expectedAmount : null,
        p_currency: currency,
        p_billing_period: billingPeriod,
        p_event_source: "verify_api",
        p_metadata: {
          offer_id: playSub.offerId,
          acknowledgement_state: playSub.acknowledgementState,
          acknowledged_by_server: acknowledged,
        },
      }
    );

    if (syncErr) {
      console.error("sync_google_play_subscription failed:", syncErr);
      return jsonResponse({ error: syncErr.message || "Could not sync subscription." }, 500);
    }

    return jsonResponse({
      ...(syncData || {}),
      product_id: playSub.productId,
      base_plan_id: playSub.basePlanId,
      play_state: playSub.subscriptionState,
      acknowledged,
    });
  } catch (err) {
    console.error("verify-google-play-subscription error:", err);
    const message = err instanceof Error ? err.message : "Unexpected verification error.";
    return jsonResponse({ error: message }, 500);
  }
});
