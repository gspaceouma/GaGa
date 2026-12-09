/**
 * Pure logic for the `virtual-card` Edge Function.
 *
 * Everything here is deliberately free of Deno, fetch and Supabase so it can be
 * unit tested with plain Node (`node --test`). The Deno entry point in
 * `index.ts` is a thin shell around these decisions.
 *
 * The card product is gated off (`virtual_card` / `virtual_card_funding` flags
 * are inserted disabled). These helpers exist so that when an issuer
 * relationship lands, the security-critical parts are already specified and
 * tested rather than improvised under launch pressure.
 */

import { createHmac, timingSafeEqual } from "node:crypto";

/** Webhook signatures older or newer than this are rejected (replay window). */
export const SIGNATURE_TOLERANCE_SECONDS = 300;

/** Fields that must never be persisted, logged, or returned to a client. */
const FORBIDDEN_CARD_FIELDS = [
  "pan",
  "card_number",
  "cardnumber",
  "number",
  "cvv",
  "cvc",
  "cvv2",
  "security_code",
  "track1",
  "track2",
  "pin",
];

/**
 * Verify an HMAC-SHA256 webhook signature.
 *
 * Header format: `t=<unix seconds>,v1=<hex hmac of "<t>.<raw body>">`
 * (the same shape Stripe uses, which issuers and payment processors already
 * understand). We verify the timestamp inside the signed payload rather than a
 * separate header so the timestamp itself cannot be rewritten.
 *
 * @returns {{ ok: true } | { ok: false, reason: string }}
 */
export function verifySignature({ rawBody, header, secret, nowSeconds }) {
  if (typeof secret !== "string" || secret.length < 16) {
    return { ok: false, reason: "SECRET_NOT_CONFIGURED" };
  }
  if (typeof header !== "string" || header.length === 0) {
    return { ok: false, reason: "SIGNATURE_MISSING" };
  }

  const parts = new Map();
  for (const chunk of header.split(",")) {
    const index = chunk.indexOf("=");
    if (index <= 0) continue;
    const key = chunk.slice(0, index).trim();
    const value = chunk.slice(index + 1).trim();
    // Keep the first occurrence; a duplicated key is ambiguous, so treat a
    // second, different value as an attack rather than guessing.
    if (parts.has(key) && parts.get(key) !== value) {
      return { ok: false, reason: "SIGNATURE_MALFORMED" };
    }
    parts.set(key, value);
  }

  const timestamp = parts.get("t");
  const provided = parts.get("v1");
  if (!timestamp || !provided) return { ok: false, reason: "SIGNATURE_MALFORMED" };
  if (!/^\d{1,12}$/.test(timestamp)) return { ok: false, reason: "SIGNATURE_MALFORMED" };
  if (!/^[0-9a-f]{64}$/i.test(provided)) return { ok: false, reason: "SIGNATURE_MALFORMED" };

  const age = Math.abs(nowSeconds - Number(timestamp));
  if (age > SIGNATURE_TOLERANCE_SECONDS) {
    return { ok: false, reason: "SIGNATURE_EXPIRED" };
  }

  const expected = createHmac("sha256", secret)
    .update(`${timestamp}.${rawBody}`, "utf8")
    .digest();
  const given = Buffer.from(provided, "hex");
  if (given.length !== expected.length) return { ok: false, reason: "SIGNATURE_INVALID" };
  if (!timingSafeEqual(given, expected)) return { ok: false, reason: "SIGNATURE_INVALID" };

  return { ok: true };
}

/**
 * Normalise an issuer event. Returns an error instead of throwing so the
 * caller can answer with a 4xx and log the raw body for dispute resolution.
 */
export function parseEvent(payload) {
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    return { ok: false, reason: "INVALID_EVENT" };
  }
  const id = payload.id ?? payload.event_id;
  const type = payload.type ?? payload.event_type;
  if (typeof id !== "string" || id.length < 4 || id.length > 200) {
    return { ok: false, reason: "INVALID_EVENT_ID" };
  }
  if (typeof type !== "string" || !/^[a-z0-9_.]{3,80}$/i.test(type)) {
    return { ok: false, reason: "INVALID_EVENT_TYPE" };
  }
  const card = payload.data?.object ?? payload.data ?? {};
  const cardRef = card.id ?? card.card_id ?? null;
  if (cardRef !== null && (typeof cardRef !== "string" || cardRef.length > 200)) {
    return { ok: false, reason: "INVALID_CARD_REFERENCE" };
  }
  return { ok: true, event: { providerEventId: id, type, cardRef } };
}

/**
 * Reject any payload that carries card data. This is a guard rail, not a
 * formatter: if an issuer ever sends a PAN we want a loud failure and a
 * support ticket, not a silent write into Postgres.
 */
export function assertNoCardData(value, path = "payload") {
  if (value === null || value === undefined) return;
  if (Array.isArray(value)) {
    value.forEach((item, index) => assertNoCardData(item, `${path}[${index}]`));
    return;
  }
  if (typeof value !== "object") return;
  for (const [key, child] of Object.entries(value)) {
    const normalised = key.toLowerCase().replace(/[^a-z0-9_]/g, "");
    if (FORBIDDEN_CARD_FIELDS.includes(normalised)) {
      throw new Error(`card_data_rejected:${path}.${key}`);
    }
    assertNoCardData(child, `${path}.${key}`);
  }
}

/** The only card fields GaGa is allowed to keep. */
export function toStoredCard(card) {
  const last4 = typeof card.last4 === "string" && /^\d{4}$/.test(card.last4) ? card.last4 : null;
  return {
    issuer_card_id: String(card.id ?? card.card_id ?? ""),
    issuer: String(card.issuer ?? "unknown"),
    brand: typeof card.brand === "string" ? card.brand.slice(0, 40) : null,
    last4,
    exp_month: Number.isInteger(card.exp_month) ? card.exp_month : null,
    exp_year: Number.isInteger(card.exp_year) ? card.exp_year : null,
    status: ["pending", "active", "frozen", "cancelled", "failed"].includes(card.status)
      ? card.status
      : "pending",
    currency: typeof card.currency === "string" ? card.currency.toLowerCase().slice(0, 8) : "usd",
    daily_limit: Number.isFinite(card.daily_limit) && card.daily_limit >= 0 ? card.daily_limit : null,
  };
}

/**
 * Decide whether a user may be shown an issuance flow.
 *
 * Fails closed on every axis. `kycStatus` is the issuer's answer, never a
 * client claim, and `flags` comes from the server-side flag table.
 *
 * `kycSource` names *where* the KYC answer came from. It is required on
 * purpose: before this parameter existed the caller passed the literal string
 * "unknown" and the function treated that as a normal pending check. That made
 * a build with no KYC integration look one flag flip away from issuing cards.
 * A missing source is now its own reason code, so the honest answer is
 * "KYC_SOURCE_NOT_CONFIGURED" rather than a vague "KYC_REQUIRED".
 */
export function decideIssuance({ flags, kycStatus, kycSource }) {
  const enabled = flags?.virtual_card === true;
  if (!enabled) return { allowed: false, reason: "VIRTUAL_CARD_DISABLED" };
  if (flags?.virtual_card_funding !== true) {
    // Card can be issued but cannot be funded from the wallet yet.
    return { allowed: false, reason: "VIRTUAL_CARD_FUNDING_DISABLED" };
  }
  if (kycSource !== "issuer") {
    return { allowed: false, reason: "KYC_SOURCE_NOT_CONFIGURED" };
  }
  if (kycStatus !== "approved") return { allowed: false, reason: "KYC_REQUIRED" };
  return { allowed: true, reason: null };
}

/**
 * One sentence per reason code, so the client and the API agree on what the
 * user is told. Keeping the copy here (rather than in the Android string
 * resources and again in the function) means a new reason cannot ship with a
 * blank explanation.
 */
export const REASON_MESSAGES = {
  VIRTUAL_CARD_DISABLED:
    "Virtual cards are not available yet. No card is issued and no money moves.",
  VIRTUAL_CARD_FUNDING_DISABLED:
    "A card can be issued, but loading money onto it is not enabled yet.",
  KYC_SOURCE_NOT_CONFIGURED:
    "Identity verification is not connected yet, so a card cannot be issued.",
  KYC_REQUIRED: "Identity verification must be approved before a card can be issued.",
};

/** Human sentence for a reason code; never invents one for an unknown code. */
export function describeReason(reason) {
  return REASON_MESSAGES[reason] ?? null;
}

/** Maximum length of the optional waitlist note; matches the SQL CHECK. */
export const INTEREST_NOTE_MAX = 280;

/**
 * Normalise the optional note on a waitlist request.
 *
 * Returns an error rather than truncating: silently cutting a user's message
 * is the kind of small dishonesty this module exists to avoid.
 */
export function normaliseInterestNote(note) {
  if (note === null || note === undefined) return { ok: true, note: null };
  if (typeof note !== "string") return { ok: false, reason: "NOTE_INVALID" };
  const trimmed = note.trim();
  if (trimmed.length === 0) return { ok: true, note: null };
  if (trimmed.length > INTEREST_NOTE_MAX) return { ok: false, reason: "NOTE_TOO_LONG" };
  return { ok: true, note: trimmed };
}

/**
 * Client-facing waitlist row. Whitelisted like the card view: the note is the
 * user's own text, but the row is projected explicitly so a future column
 * (an internal triage field, an assignee) cannot leak.
 */
export function toPublicInterest(row) {
  if (!row) return null;
  return {
    status: row.status ?? "waiting",
    note: row.note ?? null,
    created_at: row.created_at ?? null,
  };
}

/**
 * Client-facing card view. Belt and braces: even though the table has no card
 * data columns, we whitelist the response so a future schema change cannot leak
 * a new sensitive column through this endpoint.
 */
export function toPublicCard(row) {
  if (!row) return null;
  return {
    id: row.id,
    brand: row.brand ?? null,
    last4: row.last4 ?? null,
    exp_month: row.exp_month ?? null,
    exp_year: row.exp_year ?? null,
    status: row.status ?? "pending",
    currency: row.currency ?? "usd",
    daily_limit: row.daily_limit ?? null,
    created_at: row.created_at ?? null,
  };
}
