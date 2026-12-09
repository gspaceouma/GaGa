/**
 * `virtual-card` Edge Function.
 *
 * Three entry points:
 *
 *   POST /functions/v1/virtual-card            (user JWT) — read the caller's
 *        card, or request issuance.
 *   POST /functions/v1/virtual-card/interest   (user JWT) — join the waitlist.
 *   POST /functions/v1/virtual-card/webhook    (issuer, HMAC) — card lifecycle
 *        events. Verified, replay-protected, and stored for audit.
 *
 * The product is gated OFF by the `virtual_card` and `virtual_card_funding`
 * flags in `wallet_feature_flags`. While they are false this function answers
 * 503 VIRTUAL_CARD_DISABLED and never contacts an issuer. That is deliberate:
 * the client must be able to render an honest "not available yet" state without
 * any chance of a half-issued card existing.
 *
 * Every refusal carries a machine reason code *and* the sentence the user is
 * shown (`describeReason`), so the app cannot drift into inventing its own
 * explanation for a state the server chose.
 *
 * No card data (PAN/CVV) is ever accepted, stored, logged, or returned. See
 * `card.mjs` for the guard rails and their tests.
 */

import {
  assertNoCardData,
  decideIssuance,
  describeReason,
  normaliseInterestNote,
  parseEvent,
  toPublicCard,
  toPublicInterest,
  toStoredCard,
  verifySignature,
} from "./card.mjs";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const ANON = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const WEBHOOK_SECRET = Deno.env.get("VIRTUAL_CARD_WEBHOOK_SECRET") ?? "";
const ISSUER_API_URL = Deno.env.get("VIRTUAL_CARD_ISSUER_URL") ?? "";
const ISSUER_API_KEY = Deno.env.get("VIRTUAL_CARD_ISSUER_KEY") ?? "";
/**
 * Where KYC answers come from. Only `issuer` is understood today; anything else
 * (including unset) means there is no KYC integration, and the function says so
 * instead of reporting a generic "pending" check.
 */
const KYC_SOURCE = Deno.env.get("VIRTUAL_CARD_KYC_SOURCE") ?? "";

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

/**
 * Read the four client-visible flags from `wallet_client_flags()`.
 *
 * Using the RPC rather than selecting `wallet_feature_flags` keeps one
 * definition of "enabled" for the app, the function and any future SQL path.
 * A missing row or an unreachable database means OFF.
 */
async function readFlags(): Promise<Record<string, boolean>> {
  const response = await fetchTimed(`${SUPABASE_URL}/rest/v1/rpc/wallet_client_flags`, {
    method: "POST",
    headers: serviceHeaders(),
    body: "{}",
  }).catch(() => null);
  if (!response?.ok) return {};
  const rows = (await response.json().catch(() => null)) as
    | Array<Record<string, unknown>>
    | Record<string, unknown>
    | null;
  const row = Array.isArray(rows) ? rows[0] : rows;
  if (!row || typeof row !== "object") return {};
  return {
    virtual_card: row.virtual_card === true,
    virtual_card_funding: row.virtual_card_funding === true,
    coin_top_up: row.coin_top_up === true,
    real_money_p2p: row.real_money_p2p === true,
  };
}

/**
 * Ask the configured KYC source about a user.
 *
 * The returned `source` is what `decideIssuance` gates on, so a build with no
 * KYC integration can never reach the issuance branch by accident.
 */
async function readKyc(userId: string): Promise<{ status: string; source: string }> {
  if (KYC_SOURCE !== "issuer") return { status: "unknown", source: "none" };
  if (!ISSUER_API_URL || !ISSUER_API_KEY) return { status: "unknown", source: "none" };
  const response = await fetchTimed(
    `${ISSUER_API_URL.replace(/\/$/, "")}/kyc/${encodeURIComponent(userId)}`,
    { headers: { Authorization: `Bearer ${ISSUER_API_KEY}` } },
  ).catch(() => null);
  // A failed KYC lookup is not an approval. It is also not a reason to claim
  // the user failed verification, so the status stays "unknown" and the reason
  // code stays KYC_REQUIRED.
  if (!response?.ok) return { status: "unknown", source: "issuer" };
  const body = (await response.json().catch(() => null)) as { status?: unknown } | null;
  const status = typeof body?.status === "string" ? body.status : "unknown";
  return { status, source: "issuer" };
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
// Waitlist
// ---------------------------------------------------------------------------
/**
 * Record that this user wants a card when the programme opens.
 *
 * The response only says `recorded: true` when a row is actually in the
 * database. A duplicate press is answered with `already_registered: true`
 * rather than a second row or an error, because the user's intent is the same
 * either way.
 */
async function handleInterest(req: Request, userId: string): Promise<Response> {
  const flags = await readFlags();
  if (flags.virtual_card === true) {
    // A waitlist for something that is already available is a dead end.
    return json(
      { recorded: false, error: "VIRTUAL_CARD_AVAILABLE", message: "Virtual cards are available now." },
      409,
    );
  }

  let body: unknown = null;
  try {
    body = await req.json();
  } catch {
    body = null;
  }
  const rawNote = (body as { note?: unknown } | null)?.note;
  const note = normaliseInterestNote(rawNote);
  if (!note.ok) {
    return json({ recorded: false, error: note.reason }, 422);
  }

  const insert = await fetchTimed(`${SUPABASE_URL}/rest/v1/virtual_card_interest`, {
    method: "POST",
    headers: { ...serviceHeaders(), Prefer: "return=representation,resolution=ignore-duplicates" },
    body: JSON.stringify({ user_id: userId, note: note.note, status: "waiting" }),
  }).catch(() => null);

  if (!insert?.ok) {
    // Never claim the request was saved when the write failed.
    return json({ recorded: false, error: "INTEREST_STORE_UNAVAILABLE" }, 503);
  }
  const rows = (await insert.json().catch(() => [])) as Array<Record<string, unknown>>;
  if (rows.length === 0) {
    return json({ recorded: true, already_registered: true });
  }
  return json({ recorded: true, interest: toPublicInterest(rows[0]) }, 201);
}

// ---------------------------------------------------------------------------
// User endpoints
// ---------------------------------------------------------------------------
async function handleUser(req: Request, userId: string, authorization: string): Promise<Response> {
  const flags = await readFlags();
  if (flags.virtual_card !== true) {
    const reason = "VIRTUAL_CARD_DISABLED";
    return json(
      { error: reason, available: false, reason, message: describeReason(reason) },
      503,
    );
  }

  // Read through the fixed-projection RPC with the *user's* JWT, so
  // `auth.uid()` is the caller and the projection cannot widen.
  const existing = await fetchTimed(`${SUPABASE_URL}/rest/v1/rpc/virtual_cards_for_me`, {
    method: "POST",
    headers: { apikey: ANON, Authorization: authorization, "Content-Type": "application/json" },
    body: "{}",
  }).catch(() => null);
  if (!existing?.ok) return json({ error: "CARD_UNAVAILABLE" }, 503);
  const rows = (await existing.json()) as Array<Record<string, unknown>>;
  if (rows.length > 0) return json({ available: true, card: toPublicCard(rows[0]) });

  const kyc = await readKyc(userId);
  const decision = decideIssuance({ flags, kycStatus: kyc.status, kycSource: kyc.source });
  if (!decision.allowed) {
    return json(
      {
        available: false,
        card: null,
        reason: decision.reason,
        message: describeReason(decision.reason),
        kyc_source: kyc.source,
      },
      200,
    );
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

  const authorization = req.headers.get("Authorization") ?? "";
  const userId = await verifyUser(authorization);
  if (!userId) return json({ error: "AUTH_REQUIRED" }, 401);

  if (path.endsWith("/interest")) return handleInterest(req, userId);
  return handleUser(req, userId, authorization);
});
