// Shared Google Play Android Publisher API v3 helper for Supabase Edge Functions (Deno)
// Uses native Web Crypto API (RS256) with zero external JWT dependencies.

export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
};

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json",
    },
  });
}

export function getPlayPackageName(): string {
  return (Deno.env.get("GOOGLE_PLAY_PACKAGE_NAME") || "com.presyohan.app").trim();
}

interface ServiceAccountKey {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

let cachedAccessToken: string | null = null;
let cachedAccessTokenExpiresAtMs = 0;

function base64UrlEncodeBytes(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlEncodeString(input: string): string {
  return base64UrlEncodeBytes(new TextEncoder().encode(input));
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const cleaned = pem
    .replace(/\\n/g, "\n")
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(cleaned);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

function loadServiceAccount(): ServiceAccountKey {
  const raw = Deno.env.get("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON");
  if (!raw || !raw.trim()) {
    throw new Error("Missing GOOGLE_PLAY_SERVICE_ACCOUNT_JSON secret in Supabase Edge Functions.");
  }
  let parsed: ServiceAccountKey;
  try {
    parsed = JSON.parse(raw);
  } catch {
    // Allow base64-encoded JSON secret as a convenient fallback
    parsed = JSON.parse(atob(raw.trim()));
  }
  if (!parsed.client_email || !parsed.private_key) {
    throw new Error("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON is missing client_email or private_key.");
  }
  return parsed;
}

export async function getGooglePlayAccessToken(): Promise<string> {
  const nowMs = Date.now();
  if (cachedAccessToken && nowMs < cachedAccessTokenExpiresAtMs - 120_000) {
    return cachedAccessToken;
  }

  const sa = loadServiceAccount();
  const tokenUri = sa.token_uri || "https://oauth2.googleapis.com/token";
  const iat = Math.floor(nowMs / 1000);
  const exp = iat + 3600;

  const headerB64 = base64UrlEncodeString(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claimB64 = base64UrlEncodeString(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/androidpublisher",
      aud: tokenUri,
      iat,
      exp,
    })
  );

  const signingInput = `${headerB64}.${claimB64}`;
  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );

  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(signingInput)
  );

  const assertion = `${signingInput}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;
  const form = new URLSearchParams({
    grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
    assertion,
  });

  const resp = await fetch(tokenUri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: form.toString(),
  });

  const payload = await resp.json().catch(() => ({}));
  if (!resp.ok || !payload.access_token) {
    throw new Error(`Google OAuth token exchange failed (${resp.status}): ${JSON.stringify(payload)}`);
  }

  cachedAccessToken = payload.access_token;
  cachedAccessTokenExpiresAtMs = nowMs + Number(payload.expires_in || 3600) * 1000;
  return cachedAccessToken;
}

export interface ParsedPlaySubscription {
  productId: string;
  basePlanId: string | null;
  offerId: string | null;
  expiryTime: string | null;
  autoRenewEnabled: boolean;
  latestOrderId: string | null;
  subscriptionState: string;
  acknowledgementState: string;
  obfuscatedExternalAccountId: string | null;
  raw: Record<string, unknown>;
}

export async function fetchPlaySubscriptionV2(
  packageName: string,
  purchaseToken: string
): Promise<ParsedPlaySubscription> {
  const accessToken = await getGooglePlayAccessToken();
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
    `${encodeURIComponent(packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;

  const resp = await fetch(url, {
    method: "GET",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      Accept: "application/json",
    },
  });

  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    const errMsg = data?.error?.message || JSON.stringify(data);
    throw new Error(`Google Play subscriptionsv2.get failed (${resp.status}): ${errMsg}`);
  }

  const lineItems = Array.isArray(data.lineItems) ? data.lineItems : [];
  if (lineItems.length === 0) {
    throw new Error("Google Play subscription response contained no lineItems.");
  }

  // Pick the most recent / active line item (latest expiryTime)
  const sortedItems = [...lineItems].sort((a, b) => {
    const aMs = a?.expiryTime ? Date.parse(a.expiryTime) : 0;
    const bMs = b?.expiryTime ? Date.parse(b.expiryTime) : 0;
    return bMs - aMs;
  });
  const primary = sortedItems[0];

  const productId = String(primary?.productId || "").trim();
  const basePlanId = primary?.offerDetails?.basePlanId ? String(primary.offerDetails.basePlanId) : null;
  const offerId = primary?.offerDetails?.offerId ? String(primary.offerDetails.offerId) : null;
  const expiryTime = primary?.expiryTime ? String(primary.expiryTime) : null;
  const autoRenewEnabled = Boolean(primary?.autoRenewingPlan?.autoRenewEnabled ?? false);
  const latestOrderId = data?.latestOrderId ? String(data.latestOrderId) : null;
  const subscriptionState = String(data?.subscriptionState || "SUBSCRIPTION_STATE_UNSPECIFIED");
  const acknowledgementState = String(data?.acknowledgementState || "ACKNOWLEDGEMENT_STATE_UNSPECIFIED");
  const obfuscatedExternalAccountId = data?.externalAccountIdentifiers?.obfuscatedExternalAccountId
    ? String(data.externalAccountIdentifiers.obfuscatedExternalAccountId).trim()
    : null;

  return {
    productId,
    basePlanId,
    offerId,
    expiryTime,
    autoRenewEnabled,
    latestOrderId,
    subscriptionState,
    acknowledgementState,
    obfuscatedExternalAccountId,
    raw: data,
  };
}

export async function acknowledgePlaySubscription(
  packageName: string,
  productId: string,
  purchaseToken: string
): Promise<boolean> {
  const accessToken = await getGooglePlayAccessToken();
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
    `${encodeURIComponent(packageName)}/purchases/subscriptions/${encodeURIComponent(productId)}/tokens/` +
    `${encodeURIComponent(purchaseToken)}:acknowledge`;

  const resp = await fetch(url, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({}),
  });

  if (resp.ok || resp.status === 204) {
    return true;
  }

  const errText = await resp.text().catch(() => "");
  // Treat already-acknowledged conflict as non-fatal
  if (resp.status === 400 && errText.toLowerCase().includes("already acknowledged")) {
    return true;
  }
  throw new Error(`Google Play acknowledge failed (${resp.status}): ${errText}`);
}

export function isUuid(value: string | null | undefined): boolean {
  if (!value) return false;
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value.trim());
}

export function timingSafeEquals(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}
