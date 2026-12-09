import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import test from "node:test";

import {
  SIGNATURE_TOLERANCE_SECONDS,
  assertNoCardData,
  decideIssuance,
  describeReason,
  normaliseInterestNote,
  parseEvent,
  toPublicCard,
  toPublicInterest,
  toStoredCard,
  verifySignature,
} from "../card.mjs";

const SECRET = "test_webhook_secret_value_1234567890";

function sign(body, timestamp, secret = SECRET) {
  const digest = createHmac("sha256", secret).update(`${timestamp}.${body}`, "utf8").digest("hex");
  return `t=${timestamp},v1=${digest}`;
}

test("accepts a correctly signed, fresh webhook", () => {
  const body = JSON.stringify({ id: "evt_1", type: "card.created" });
  const now = 1_800_000_000;
  const result = verifySignature({
    rawBody: body,
    header: sign(body, now),
    secret: SECRET,
    nowSeconds: now,
  });
  assert.deepEqual(result, { ok: true });
});

test("rejects a tampered body", () => {
  const now = 1_800_000_000;
  const header = sign(JSON.stringify({ amount: 10 }), now);
  const result = verifySignature({
    rawBody: JSON.stringify({ amount: 1000 }),
    header,
    secret: SECRET,
    nowSeconds: now,
  });
  assert.equal(result.ok, false);
  assert.equal(result.reason, "SIGNATURE_INVALID");
});

test("rejects a signature from a different secret", () => {
  const body = "{}";
  const now = 1_800_000_000;
  const result = verifySignature({
    rawBody: body,
    header: sign(body, now, "another_secret_value_1234567890"),
    secret: SECRET,
    nowSeconds: now,
  });
  assert.equal(result.reason, "SIGNATURE_INVALID");
});

test("rejects replays outside the tolerance window", () => {
  const body = "{}";
  const signedAt = 1_800_000_000;
  const tooOld = signedAt + SIGNATURE_TOLERANCE_SECONDS + 1;
  const tooNew = signedAt - SIGNATURE_TOLERANCE_SECONDS - 1;
  assert.equal(
    verifySignature({ rawBody: body, header: sign(body, signedAt), secret: SECRET, nowSeconds: tooOld }).reason,
    "SIGNATURE_EXPIRED",
  );
  assert.equal(
    verifySignature({ rawBody: body, header: sign(body, signedAt), secret: SECRET, nowSeconds: tooNew }).reason,
    "SIGNATURE_EXPIRED",
  );
});

test("accepts the edge of the tolerance window", () => {
  const body = "{}";
  const signedAt = 1_800_000_000;
  const result = verifySignature({
    rawBody: body,
    header: sign(body, signedAt),
    secret: SECRET,
    nowSeconds: signedAt + SIGNATURE_TOLERANCE_SECONDS,
  });
  assert.equal(result.ok, true);
});

test("rejects malformed and missing signatures", () => {
  const base = { rawBody: "{}", secret: SECRET, nowSeconds: 1_800_000_000 };
  assert.equal(verifySignature({ ...base, header: "" }).reason, "SIGNATURE_MISSING");
  assert.equal(verifySignature({ ...base, header: "t=1" }).reason, "SIGNATURE_MALFORMED");
  assert.equal(verifySignature({ ...base, header: "t=abc,v1=deadbeef" }).reason, "SIGNATURE_MALFORMED");
  assert.equal(
    verifySignature({ ...base, header: "t=1800000000,v1=deadbeef" }).reason,
    "SIGNATURE_MALFORMED",
  );
  // Conflicting duplicates must not be resolved by picking one.
  const good = sign("{}", 1_800_000_000);
  assert.equal(
    verifySignature({ ...base, header: `${good},v1=${"a".repeat(64)}` }).reason,
    "SIGNATURE_MALFORMED",
  );
});

test("refuses to verify when the secret is not configured", () => {
  const result = verifySignature({
    rawBody: "{}",
    header: "t=1,v1=" + "a".repeat(64),
    secret: "",
    nowSeconds: 1,
  });
  assert.equal(result.reason, "SECRET_NOT_CONFIGURED");
});

test("parses a well-formed event", () => {
  const parsed = parseEvent({ id: "evt_123", type: "card.frozen", data: { object: { id: "card_9" } } });
  assert.deepEqual(parsed, {
    ok: true,
    event: { providerEventId: "evt_123", type: "card.frozen", cardRef: "card_9" },
  });
});

test("rejects malformed events", () => {
  assert.equal(parseEvent(null).reason, "INVALID_EVENT");
  assert.equal(parseEvent([]).reason, "INVALID_EVENT");
  assert.equal(parseEvent({ type: "card.frozen" }).reason, "INVALID_EVENT_ID");
  assert.equal(parseEvent({ id: "evt_1" }).reason, "INVALID_EVENT_TYPE");
  assert.equal(parseEvent({ id: "evt_1", type: "card.frozen", data: { id: 42 } }).reason, "INVALID_CARD_REFERENCE");
});

test("card data in a payload is rejected, not stored", () => {
  assert.throws(() => assertNoCardData({ pan: "4242424242424242" }), /card_data_rejected/);
  assert.throws(() => assertNoCardData({ data: { object: { cvv: "123" } } }), /card_data_rejected/);
  assert.throws(() => assertNoCardData({ items: [{ card_number: "4242" }] }), /card_data_rejected/);
  // Reference-only payloads are fine.
  assert.doesNotThrow(() => assertNoCardData({ id: "evt_1", data: { object: { id: "card_9", last4: "4242" } } }));
});

test("stored card keeps display metadata and drops anything else", () => {
  const stored = toStoredCard({
    id: "card_9",
    issuer: "acme",
    brand: "visa",
    last4: "4242",
    exp_month: 12,
    exp_year: 2030,
    status: "active",
    currency: "USD",
    daily_limit: 25,
    pan: "4242424242424242",
    cvv: "123",
  });
  assert.deepEqual(stored, {
    issuer_card_id: "card_9",
    issuer: "acme",
    brand: "visa",
    last4: "4242",
    exp_month: 12,
    exp_year: 2030,
    status: "active",
    currency: "usd",
    daily_limit: 25,
  });
  assert.equal("pan" in stored, false);
  assert.equal("cvv" in stored, false);
});

test("stored card sanitises bad values instead of trusting them", () => {
  const stored = toStoredCard({ id: "card_1", last4: "12", status: "hacked", exp_month: 44, currency: "X".repeat(20) });
  assert.equal(stored.last4, null);
  assert.equal(stored.status, "pending");
  assert.equal(stored.exp_month, 44); // range is enforced by the DB CHECK, not silently rewritten
  assert.equal(stored.currency.length, 8);
});

test("issuance fails closed on every gate", () => {
  assert.equal(decideIssuance({ flags: {}, kycStatus: "approved" }).reason, "VIRTUAL_CARD_DISABLED");
  assert.equal(
    decideIssuance({ flags: { virtual_card: false, virtual_card_funding: true }, kycStatus: "approved" }).reason,
    "VIRTUAL_CARD_DISABLED",
  );
  assert.equal(
    decideIssuance({ flags: { virtual_card: true, virtual_card_funding: false }, kycStatus: "approved" }).reason,
    "VIRTUAL_CARD_FUNDING_DISABLED",
  );
  // Flags on but no KYC integration: its own reason, not a vague "pending".
  assert.equal(
    decideIssuance({ flags: { virtual_card: true, virtual_card_funding: true }, kycStatus: "unknown" }).reason,
    "KYC_SOURCE_NOT_CONFIGURED",
  );
  assert.equal(
    decideIssuance({
      flags: { virtual_card: true, virtual_card_funding: true },
      kycStatus: "unknown",
      kycSource: "none",
    }).reason,
    "KYC_SOURCE_NOT_CONFIGURED",
  );
  assert.equal(
    decideIssuance({
      flags: { virtual_card: true, virtual_card_funding: true },
      kycStatus: "pending",
      kycSource: "issuer",
    }).reason,
    "KYC_REQUIRED",
  );
  assert.deepEqual(
    decideIssuance({
      flags: { virtual_card: true, virtual_card_funding: true },
      kycStatus: "approved",
      kycSource: "issuer",
    }),
    { allowed: true, reason: null },
  );
});

test("every reason code has a user-facing sentence", () => {
  for (const reason of [
    "VIRTUAL_CARD_DISABLED",
    "VIRTUAL_CARD_FUNDING_DISABLED",
    "KYC_SOURCE_NOT_CONFIGURED",
    "KYC_REQUIRED",
  ]) {
    const message = describeReason(reason);
    assert.equal(typeof message, "string");
    assert.ok(message.length > 20, `${reason} needs a real sentence`);
  }
  // An unknown code must not produce invented copy.
  assert.equal(describeReason("SOMETHING_NEW"), null);
});

test("waitlist notes are validated, never silently truncated", () => {
  assert.deepEqual(normaliseInterestNote(undefined), { ok: true, note: null });
  assert.deepEqual(normaliseInterestNote("   "), { ok: true, note: null });
  assert.deepEqual(normaliseInterestNote("  groceries  "), { ok: true, note: "groceries" });
  assert.equal(normaliseInterestNote("x".repeat(281)).reason, "NOTE_TOO_LONG");
  assert.equal(normaliseInterestNote("x".repeat(280)).ok, true);
  assert.equal(normaliseInterestNote(42).reason, "NOTE_INVALID");
});

test("public waitlist view whitelists fields", () => {
  assert.deepEqual(
    toPublicInterest({ status: "waiting", note: "hi", created_at: "2026-12-04T00:00:00Z", triage: "x" }),
    { status: "waiting", note: "hi", created_at: "2026-12-04T00:00:00Z" },
  );
  assert.equal(toPublicInterest(null), null);
});

test("public card view whitelists fields", () => {
  const view = toPublicCard({
    id: "card_9",
    brand: "visa",
    last4: "4242",
    exp_month: 12,
    exp_year: 2030,
    status: "active",
    currency: "usd",
    daily_limit: 25,
    created_at: "2026-12-04T00:00:00Z",
    issuer_card_id: "secret_ref",
    user_id: "user_1",
    pan: "4242424242424242",
  });
  assert.deepEqual(Object.keys(view).sort(), [
    "brand",
    "created_at",
    "currency",
    "daily_limit",
    "exp_month",
    "exp_year",
    "id",
    "last4",
    "status",
  ]);
  assert.equal(toPublicCard(null), null);
});
