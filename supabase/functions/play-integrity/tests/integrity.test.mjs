import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import test from "node:test";

import {
  KNOWN_FEATURES,
  MAX_TOKEN_AGE_MILLIS,
  MIN_VERSION_CODE,
  PACKAGE_NAME,
  PINNED_CERTIFICATE_SHA256,
  createNonce,
  evaluateVerdict,
  extractPayload,
  isKnownFeature,
  normaliseDigest,
  requiredLevelFor,
  toPublicVerdict,
} from "../integrity.mjs";

/**
 * The exact `tokenPayloadExternal` shape the Play Console shows for a healthy
 * install. `versionCode` is "42" because this is Google's documented sample
 * payload; our real minimum is asserted separately below.
 */
const NONCE = "c2VydmVyLWlzc3VlZC1ub25jZS0wMDE";
const SAMPLE_TIMESTAMP = 1_764_800_000_000;

function sample(overrides = {}) {
  return {
    requestDetails: {
      requestPackageName: "gagachat.app",
      timestampMillis: String(SAMPLE_TIMESTAMP),
      nonce: NONCE,
    },
    accountDetails: { appLicensingVerdict: "LICENSED" },
    appIntegrity: {
      appRecognitionVerdict: "PLAY_RECOGNIZED",
      packageName: "gagachat.app",
      certificateSha256Digest: PINNED_CERTIFICATE_SHA256[0],
      versionCode: "42",
    },
    deviceIntegrity: {
      deviceRecognitionVerdict: [
        "MEETS_BASIC_INTEGRITY",
        "MEETS_DEVICE_INTEGRITY",
        "MEETS_STRONG_INTEGRITY",
      ],
    },
    recentDeviceActivity: { deviceActivityLevel: "LEVEL_3" },
    deviceAttributes: { sdkVersion: 32 },
    environmentDetails: { playProtectVerdict: "NO_ISSUES" },
    appAccessRiskVerdict: {
      appsDetected: ["KNOWN_INSTALLED", "UNKNOWN_INSTALLED", "UNKNOWN_CAPTURING"],
    },
    ...overrides,
  };
}

/** Evaluate the sample as if it arrived one second after it was minted. */
function evaluate(payload, expected = {}) {
  return evaluateVerdict(payload, {
    nonce: NONCE,
    nowMillis: SAMPLE_TIMESTAMP + 1_000,
    // The sample is versionCode 42; use its own floor so we test the shape,
    // not our release floor. The real floor is asserted separately.
    minVersionCode: 42,
    ...expected,
  });
}

test("the supplied Play Console sample is accepted as structurally healthy", () => {
  const result = evaluate(sample());
  assert.deepEqual(result.reasons, []);
  assert.equal(result.ok, true);
  assert.equal(result.signals.packageName, PACKAGE_NAME);
  assert.equal(result.signals.versionCode, 42);
  assert.equal(result.signals.certificateSha256Digest, PINNED_CERTIFICATE_SHA256[0]);
  assert.equal(result.signals.deviceActivityLevel, "LEVEL_3");
  assert.equal(result.signals.playProtectVerdict, "NO_ISSUES");
  assert.deepEqual(result.signals.deviceRecognitionVerdict, [
    "MEETS_BASIC_INTEGRITY",
    "MEETS_DEVICE_INTEGRITY",
    "MEETS_STRONG_INTEGRITY",
  ]);
});

test("the sample records screen-capture risk without blocking by default", () => {
  const result = evaluate(sample());
  assert.equal(result.ok, true, "an honest user with a screen recorder must still chat");
  assert.equal(result.signals.screenCaptureRisk, true);
  assert.deepEqual(result.signals.appAccessRiskVerdict, [
    "KNOWN_INSTALLED",
    "UNKNOWN_INSTALLED",
    "UNKNOWN_CAPTURING",
  ]);
});

test("the same sample is rejected against our real minimum version code", () => {
  const result = evaluate(sample(), { minVersionCode: MIN_VERSION_CODE });
  assert.equal(result.ok, false);
  assert.deepEqual(result.reasons, ["VERSION_CODE_TOO_OLD"]);
  assert.ok(MIN_VERSION_CODE > 42);
});

test("a token minted for another nonce is rejected as a replay", () => {
  const result = evaluate(sample(), { nonce: "a-totally-different-nonce-value" });
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("NONCE_MISMATCH"));
});

test("a token with no nonce at all is rejected", () => {
  const payload = sample();
  delete payload.requestDetails.nonce;
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("NONCE_MISMATCH"));
});

test("an expired token is rejected", () => {
  const result = evaluate(sample(), { nowMillis: SAMPLE_TIMESTAMP + MAX_TOKEN_AGE_MILLIS + 1 });
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("TOKEN_EXPIRED"));
});

test("a token from the future beyond skew is rejected", () => {
  const result = evaluate(sample(), { nowMillis: SAMPLE_TIMESTAMP - 5 * 60 * 1000 });
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("TOKEN_FROM_FUTURE"));
});

test("a repackaged app signed with another key is rejected even though Play recognised it", () => {
  const payload = sample();
  payload.appIntegrity.certificateSha256Digest = "deadbeef".repeat(8);
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.deepEqual(result.reasons, ["CERTIFICATE_NOT_PINNED"]);
  // Play still said PLAY_RECOGNIZED; the pin is what caught it.
  assert.equal(payload.appIntegrity.appRecognitionVerdict, "PLAY_RECOGNIZED");
});

test("certificate digests are compared after normalising case and separators", () => {
  const payload = sample();
  const hex = PINNED_CERTIFICATE_SHA256[0];
  payload.appIntegrity.certificateSha256Digest = hex
    .toUpperCase()
    .match(/.{2}/g)
    .join(":");
  const result = evaluate(payload);
  assert.equal(result.ok, true, result.reasons.join(","));
  assert.equal(result.signals.certificateSha256Digest, hex);
});

test("an unrecognised app build is rejected", () => {
  const payload = sample();
  payload.appIntegrity.appRecognitionVerdict = "UNRECOGNIZED_VERSION";
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("APP_NOT_PLAY_RECOGNIZED"));
});

test("an unlicensed install is rejected", () => {
  const payload = sample();
  payload.accountDetails.appLicensingVerdict = "UNLICENSED";
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("NOT_LICENSED"));
});

test("an unlicensed install can be allowed where licensing is not required", () => {
  const payload = sample();
  payload.accountDetails.appLicensingVerdict = "UNLICENSED";
  const result = evaluate(payload, { requireLicensed: false });
  assert.equal(result.ok, true, result.reasons.join(","));
});

test("a device that only meets basic integrity is rejected", () => {
  const payload = sample();
  payload.deviceIntegrity.deviceRecognitionVerdict = ["MEETS_BASIC_INTEGRITY"];
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("DEVICE_INTEGRITY_NOT_MET"));
});

test("strong integrity can be required per feature", () => {
  const payload = sample();
  payload.deviceIntegrity.deviceRecognitionVerdict = ["MEETS_BASIC_INTEGRITY", "MEETS_DEVICE_INTEGRITY"];
  const result = evaluate(payload, requiredLevelFor("wallet_transfer"));
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("STRONG_INTEGRITY_NOT_MET"));
});

test("a device that has been idle too long is rejected", () => {
  const payload = sample();
  payload.recentDeviceActivity.deviceActivityLevel = "LEVEL_1";
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("DEVICE_ACTIVITY_TOO_LOW"));
});

test("Play Protect risk is rejected", () => {
  const payload = sample();
  payload.environmentDetails.playProtectVerdict = "POSSIBLE_RISK";
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("PLAY_PROTECT_POSSIBLE_RISK"));
});

test("screen capture risk can be a hard block for the screens that need it", () => {
  const result = evaluate(sample(), { blockOnCaptureRisk: true });
  assert.equal(result.ok, false);
  assert.deepEqual(result.reasons, ["APP_ACCESS_RISK_UNKNOWN_CAPTURING"]);
});

test("a token minted for another package is rejected", () => {
  const payload = sample();
  payload.requestDetails.requestPackageName = "com.example.clone";
  payload.appIntegrity.packageName = "com.example.clone";
  const result = evaluate(payload);
  assert.equal(result.ok, false);
  assert.ok(result.reasons.includes("REQUEST_PACKAGE_MISMATCH"));
  assert.ok(result.reasons.includes("APP_PACKAGE_MISMATCH"));
});

test("missing sections fail closed with explicit reasons", () => {
  const result = evaluate({});
  assert.equal(result.ok, false);
  for (const reason of [
    "REQUEST_DETAILS_MISSING",
    "NOT_LICENSED",
    "APP_INTEGRITY_MISSING",
    "DEVICE_INTEGRITY_MISSING",
    "DEVICE_ACTIVITY_MISSING",
    "PLAY_PROTECT_MISSING",
  ]) {
    assert.ok(result.reasons.includes(reason), `expected ${reason} in ${result.reasons}`);
  }
});

test("a numeric versionCode is accepted the same as a string", () => {
  const payload = sample();
  payload.appIntegrity.versionCode = 82;
  const result = evaluate(payload, { minVersionCode: MIN_VERSION_CODE });
  assert.equal(result.ok, true, result.reasons.join(","));
  assert.equal(result.signals.versionCode, 82);
});

test("extractPayload unwraps Google's decode response", () => {
  const extracted = extractPayload({ tokenPayloadExternal: sample() });
  assert.equal(extracted.ok, true);
  assert.equal(extracted.payload.requestDetails.nonce, NONCE);
});

test("extractPayload rejects a response with no payload", () => {
  assert.deepEqual(extractPayload({}), { ok: false, reason: "TOKEN_PAYLOAD_MISSING" });
  assert.deepEqual(extractPayload(null), { ok: false, reason: "DECODE_RESPONSE_NOT_OBJECT" });
});

test("createNonce is URL safe, long enough, and never repeats", () => {
  const seen = new Set();
  for (let i = 0; i < 200; i++) {
    const nonce = createNonce(randomBytes);
    assert.match(nonce, /^[A-Za-z0-9_-]+$/);
    assert.ok(nonce.length >= 22, `nonce too short: ${nonce}`);
    assert.equal(seen.has(nonce), false, "nonce collision");
    seen.add(nonce);
  }
});

test("the public verdict never leaks the detailed signals", () => {
  const payload = sample();
  payload.appIntegrity.certificateSha256Digest = "deadbeef".repeat(8);
  const result = evaluate(payload);
  const publicVerdict = toPublicVerdict(result);
  assert.deepEqual(publicVerdict, { verdict: "DENY", reason: "CERTIFICATE_NOT_PINNED" });
  assert.equal(JSON.stringify(publicVerdict).includes("deadbeef"), false);
  assert.deepEqual(toPublicVerdict(evaluate(sample())), { verdict: "ALLOW", reason: null });
});

test("normaliseDigest strips separators and lowercases", () => {
  assert.equal(normaliseDigest("89:19:44:84"), "89194484");
  assert.equal(normaliseDigest("ABCDEF"), "abcdef");
  assert.equal(normaliseDigest(undefined), "");
});

test("feature levels are ordered by risk", () => {
  assert.equal(requiredLevelFor("wallet_transfer").requireStrongIntegrity, true);
  assert.equal(requiredLevelFor("account_recovery").minDeviceActivityLevel, "LEVEL_3");
  assert.equal(requiredLevelFor("chat").requireStrongIntegrity, false);
});

test("an unrecognised feature fails closed rather than inheriting the weakest policy", () => {
  // The request body names the feature, so defaulting an unknown name to the
  // low tier would be a downgrade path: send "wallet_transfer" but label it
  // something else and strong integrity stops being required.
  const unknown = requiredLevelFor("wallet_transfer_v2");
  assert.equal(unknown.requireStrongIntegrity, true);
  assert.equal(unknown.minDeviceActivityLevel, "LEVEL_3");
  assert.equal(requiredLevelFor(undefined).requireStrongIntegrity, true);
  assert.equal(requiredLevelFor("").requireStrongIntegrity, true);
});

test("only listed features are accepted at the boundary", () => {
  for (const feature of KNOWN_FEATURES) assert.equal(isKnownFeature(feature), true);
  for (const feature of ["wallet_transfer_v2", "Chat", "chat ", "", undefined, null, 42]) {
    assert.equal(isKnownFeature(feature), false);
  }
});
