/**
 * `virtual-card` Edge Function.
 *
 * Two entry points:
 *
 *   POST /functions/v1/virtual-card            (user JWT) — read the caller's
 *        card, or request issuance.
 *   POST /functions/v1/virtual-card/webhook    (issuer, HMAC) — card lifecycle
 *        events. Verified, replay-protected, and stored for audit.
 *
 * The product is gated OFF by the `virtual_card` and `virtual_card_funding`
 * flags in `wallet_feature_flags`. While they are false this function answers
 * 503 VIRTUAL_CARD_DISABLED and never contacts an issuer. That is deliberate:
 * the client must be able to render an honest "not available yet" state without
 * any chance of a half-issued card existing.
 *
 * No card data (PAN/CVV) is ever accepted, stored, logged, or returned. See
 * `card.mjs` for the guard rails and their tests.
 */

import {
  assertNoCardData,
  decideIssuance,
  parseEvent,
  toPublicCard,
  toStoredCard,
  verifySignature,
} from "./card.mjs";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const ANON = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const WEBHOOK_SECRET = Deno.env.get("VIRTUAL_CARD_WEBHOOK_SECRET") ?? "";
const ISSUER_API_URL = Deno.env.get("VIRTUAL_CARD_ISSUER_URL") ?? "";
const ISSUER_API_KEY = Deno.env.get("VIRTUAL_CARD_ISSUER_KEY") ?? "";

function json(payload: Record<string, unknown>, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Cache-Control": "private, no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

const serviceHeaders = () => ({
  apikey: SERVICE,
  Authorization: `Bearer ${SERVICE}`,
  "Content-Type": "application/json",
});

async function fetchTimed(path: string, init: RequestInit) {
  return fetch(path, { ...init, signal: AbortSignal.timeout(8500) });
}

/** Read both flags from the server-side table. Missing rows mean OFF. */
async function readFlags(): Promise<Record<string, boolean>> {
  const query = new URL(`${SUPABASE_URL}/rest/v1/wallet_feature_flags`);
  query.searchParams.set("select", "flag,enabled");
  query.searchParams.set("flag", "in.(virtual_card,virtual_card_funding)");
  const response = await fetchTimed(query.toString(), { headers: serviceHeaders() }).catch(() => null);
  if (!response?.ok) return {};
  const rows = (await response.json()) as Array<{ flag: string; enabled: boolean }>;
  const flags: Record<string, boolean> = {};
  for (const row of rows) flags[row.flag] = row.enabled === true;
  return flags;
}

async function verifyUser(authorization: string): Promise<string | null> {
  if (!authorization.startsWith("Bearer ") || authorization === `Bearer ${SERVICE}`) return null;
  const response = await fetchTimed(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: ANON, Authorization: authorization },
  }).catch(() => null);
  if (!response?.ok) return null;
  const user = await response.json();
  return typeof user?.id === "string" ? user.id : null;
}

// ---------------------------------------------------------------------------
// Issuer webhook
// ---------------------------------------------------------------------------
async function handleWebhook(req: Request): Promise<Response> {
  const rawBody = await req.text();
  const signature = verifySignature({
    rawBody,
    header: req.headers.get("X-GaGa-Signature") ?? "",
    secret: WEBHOOK_SECRET,
    nowSeconds: Math.floor(Date.now() / 1000),
  });
  if (!signature.ok) {
    // 401 without detail: never help an attacker distinguish a bad signature
    // from a stale timestamp beyond the reason code.
    return json({ error: signature.reason }, 401);
  }

  let payload: unknown;
  try {
    payload = JSON.parse(rawBody);
  } catch {
    return json({ error: "INVALID_JSON" }, 400);
  }

  try {
    assertNoCardData(payload);
  } catch {
    // A card-data payload is a contract violation by the issuer, not something
    // to store. Fail loudly and let the issuer retry with a reference only.
    return json({ error: "CARD_DATA_REJECTED" }, 422);
  }

  const parsed = parseEvent(payload);
  if (!parsed.ok) return json({ error: parsed.reason }, 400);
  const event = parsed.event;

  // Insert-first replay protection: the unique (issuer, provider_event_id)
  // constraint makes a duplicate a no-op at the database, not in application
  // logic that two concurrent deliveries could both pass.
  const insert = await fetchTimed(`${SUPABASE_URL}/rest/v1/virtual_card_events`, {
    method: "POST",
    headers: { ...serviceHeaders(), Prefer: "return=representation,resolution=ignore-duplicates" },
    body: JSON.stringify({
      issuer: "issuer",
      provider_event_id: event.providerEventId,
      event_type: event.type,
      payload,
    }),
  }).catch(() => null);

  if (!insert?.ok) return json({ error: "EVENT_STORE_UNAVAILABLE" }, 503);
  const inserted = (await insert.json()) as unknown[];
  if (inserted.length === 0) {
    // Already processed (or being processed) — acknowledge so the issuer stops
    // retrying, and do not apply the event twice.
    return json({ received: true, duplicate: true });
  }

  // Lifecycle application is issuer-specific and intentionally not implemented
  // here: it needs a contracted issuer. The event is durably stored so nothing
  // is lost when the integration lands.
  await fetchTimed(
    `${SUPABASE_URL}/rest/v1/virtual_card_events?id=eq.${encodeURIComponent((inserted[0] as { id: string }).id)}`,
    {
      method: "PATCH",
      headers: serviceHeaders(),
      body: JSON.stringify({ processed_at: new Date().toISOString() }),
    },
  ).catch(() => null);

  return json({ received: true });
}

// ---------------------------------------------------------------------------
// User endpoints
// ---------------------------------------------------------------------------
async function handleUser(req: Request): Promise<Response> {
  const userId = await verifyUser(req.headers.get("Authorization") ?? "");
  if (!userId) return json({ error: "AUTH_REQUIRED" }, 401);

  const flags = await readFlags();
  if (flags.virtual_card !== true) {
    return json({ error: "VIRTUAL_CARD_DISABLED", available: false }, 503);
  }

  const query = new URL(`${SUPABASE_URL}/rest/v1/virtual_cards`);
  query.searchParams.set("select", "id,brand,last4,exp_month,exp_year,status,currency,daily_limit,created_at");
  query.searchParams.set("user_id", `eq.${userId}`);
  query.searchParams.set("order", "created_at.desc");
  query.searchParams.set("limit", "1");
  const existing = await fetchTimed(query.toString(), { headers: serviceHeaders() }).catch(() => null);
  if (!existing?.ok) return json({ error: "CARD_UNAVAILABLE" }, 503);
  const rows = (await existing.json()) as Array<Record<string, unknown>>;
  if (rows.length > 0) return json({ available: true, card: toPublicCard(rows[0]) });

  const decision = decideIssuance({ flags, kycStatus: "unknown" });
  if (!decision.allowed) {
    return json({ available: false, card: null, reason: decision.reason }, 200);
  }

  if (!ISSUER_API_URL || !ISSUER_API_KEY) {
    // Flags on but no contracted issuer: refuse rather than fabricate a card.
    return json({ error: "ISSUER_NOT_CONFIGURED", available: false }, 503);
  }

  const issued = await fetchTimed(`${ISSUER_API_URL.replace(/\/$/, "")}/cards`, {
    method: "POST",
    headers: { Authorization: `Bearer ${ISSUER_API_KEY}`, "Content-Type": "application/json" },
    body: JSON.stringify({ external_user_id: userId, currency: "usd" }),
  }).catch(() => null);
  if (!issued?.ok) return json({ error: "ISSUER_UNAVAILABLE" }, 502);

  const card = (await issued.json()) as Record<string, unknown>;
  try {
    assertNoCardData(card);
  } catch {
    return json({ error: "ISSUER_CONTRACT_VIOLATION" }, 502);
  }

  const stored = await fetchTimed(`${SUPABASE_URL}/rest/v1/virtual_cards`, {
    method: "POST",
    headers: { ...serviceHeaders(), Prefer: "return=representation" },
    body: JSON.stringify({ user_id: userId, ...toStoredCard(card) }),
  }).catch(() => null);
  if (!stored?.ok) return json({ error: "CARD_STORE_UNAVAILABLE" }, 503);
  const saved = (await stored.json()) as Array<Record<string, unknown>>;
  return json({ available: true, card: toPublicCard(saved[0]) }, 201);
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  if (!SUPABASE_URL || !ANON || !SERVICE) return json({ error: "NOT_CONFIGURED" }, 503);

  const path = new URL(req.url).pathname.replace(/\/+$/, "");
  if (path.endsWith("/webhook")) return handleWebhook(req);
  return handleUser(req);
});
