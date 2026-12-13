// Supabase Edge Function: google-play-rtdn-webhook
// Receives Google Cloud Pub/Sub HTTP Push Real-Time Developer Notifications (RTDN)
// for renewals, grace periods, account holds, cancellations, revocations, and tier switches.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import {
  acknowledgePlaySubscription,
  fetchPlaySubscriptionV2,
  getPlayPackageName,
  isUuid,
  jsonResponse,
  timingSafeEquals,
} from "../_shared/googlePlayAuth.ts";

const NOTIFICATION_TYPE_LABELS: Record<number, string> = {
  1: "SUBSCRIPTION_RECOVERED",
  2: "SUBSCRIPTION_RENEWED",
  3: "SUBSCRIPTION_CANCELED",
  4: "SUBSCRIPTION_PURCHASED",
  5: "SUBSCRIPTION_ON_HOLD",
  6: "SUBSCRIPTION_IN_GRACE_PERIOD",
  7: "SUBSCRIPTION_RESTARTED",
  8: "SUBSCRIPTION_PRICE_CHANGE_CONFIRMED",
  9: "SUBSCRIPTION_DEFERRED",
  10: "SUBSCRIPTION_PAUSED",
  11: "SUBSCRIPTION_PAUSE_SCHEDULE_CHANGED",
  12: "SUBSCRIPTION_REVOKED",
  13: "SUBSCRIPTION_EXPIRED",
  20: "SUBSCRIPTION_PENDING_PURCHASE_CANCELED",
};

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed." }, 405);
  }

  try {
    // Shared secret check (configure Pub/Sub push URL with ?secret=<GOOGLE_PLAY_RTDN_SECRET>)
    const expectedSecret = (Deno.env.get("GOOGLE_PLAY_RTDN_SECRET") || "").trim();
    if (expectedSecret) {
      const url = new URL(req.url);
      const querySecret = (url.searchParams.get("secret") || "").trim();
      const authHeader = (req.headers.get("Authorization") || "").replace(/^Bearer\s+/i, "").trim();
      const provided = querySecret || authHeader;
      if (!provided || !timingSafeEquals(provided, expectedSecret)) {
        return jsonResponse({ error: "Unauthorized webhook request." }, 401);
      }
    }

    const envelope = await req.json().catch(() => null);
    const dataB64 = envelope?.message?.data;
    if (!dataB64 || typeof dataB64 !== "string") {
      // Return 200 so malformed probes do not cause Pub/Sub retry loops
      return jsonResponse({ ok: true, ignored: "Missing Pub/Sub message.data" }, 200);
    }

    const decodedStr = atob(dataB64);
    const notification = JSON.parse(decodedStr);

    // Play Console "Send test notification" ping
    if (notification.testNotification) {
      console.log("Received Google Play RTDN testNotification:", notification.testNotification);
      return jsonResponse({ ok: true, test: true }, 200);
    }

    const subNotif = notification.subscriptionNotification;
    if (!subNotif?.purchaseToken) {
      return jsonResponse({ ok: true, ignored: "Not a subscriptionNotification" }, 200);
    }

    const purchaseToken = String(subNotif.purchaseToken).trim();
    const notifTypeCode = Number(subNotif.notificationType || 0);
    const notifTypeLabel = NOTIFICATION_TYPE_LABELS[notifTypeCode] || `TYPE_${notifTypeCode}`;
    const packageName = String(notification.packageName || getPlayPackageName()).trim();

    const playSub = await fetchPlaySubscriptionV2(packageName, purchaseToken);

    const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
    const serviceClient = createClient(supabaseUrl, supabaseServiceKey);

    // Resolve user ID via obfuscatedExternalAccountId OR existing google_play_purchase_token
    let targetUserId: string | null = isUuid(playSub.obfuscatedExternalAccountId)
      ? playSub.obfuscatedExternalAccountId
      : null;

    if (!targetUserId) {
      const { data: userRow } = await serviceClient
        .from("app_users")
        .select("id")
        .eq("google_play_purchase_token", purchaseToken)
        .maybeSingle();
      targetUserId = userRow?.id || null;
    }

    if (!targetUserId) {
      console.warn("RTDN received for unlinked purchaseToken (ignoring cleanly):", notifTypeLabel);
      return jsonResponse({ ok: true, ignored: "No matching user found for purchaseToken" }, 200);
    }

    // Acknowledge if still pending
    if (playSub.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING" && playSub.productId) {
      try {
        await acknowledgePlaySubscription(packageName, playSub.productId, purchaseToken);
      } catch (ackErr) {
        console.warn("Non-fatal RTDN acknowledge warning:", ackErr);
      }
    }

    const effectivePlayState =
      notifTypeCode === 12 ? "REVOKED" : playSub.subscriptionState;
    const billingPeriod =
      (playSub.basePlanId || "").toLowerCase().includes("year") ? "year" : "month";

    const { data: syncData, error: syncErr } = await serviceClient.rpc(
      "sync_google_play_subscription",
      {
        p_user_id: targetUserId,
        p_product_id: playSub.productId || String(subNotif.subscriptionId || ""),
        p_base_plan_id: playSub.basePlanId,
        p_purchase_token: purchaseToken,
        p_order_id: playSub.latestOrderId,
        p_play_state: effectivePlayState,
        p_expires_at: playSub.expiryTime,
        p_auto_renew: playSub.autoRenewEnabled,
        p_amount: null,
        p_currency: "PHP",
        p_billing_period: billingPeriod,
        p_event_source: `rtdn:${notifTypeLabel}`,
        p_metadata: {
          rtdn_notification_type: notifTypeCode,
          rtdn_label: notifTypeLabel,
          event_time_millis: notification.eventTimeMillis || null,
          offer_id: playSub.offerId,
        },
      }
    );

    if (syncErr) {
      console.error("RTDN sync_google_play_subscription failed:", syncErr);
      // Return 500 so Pub/Sub retries transient DB errors
      return jsonResponse({ error: syncErr.message }, 500);
    }

    return jsonResponse({ ok: true, notification_type: notifTypeLabel, result: syncData }, 200);
  } catch (err) {
    console.error("google-play-rtdn-webhook error:", err);
    const message = err instanceof Error ? err.message : "Webhook processing error.";
    return jsonResponse({ error: message }, 500);
  }
});
