/**
 * Pure logic for the `play-integrity` Edge Function.
 *
 * Everything here is deliberately free of Deno, `fetch` and Supabase so it can
 * be unit tested with plain Node (`node --test`). The Deno entry point in
 * `index.ts` is a thin shell: it fetches an OAuth token, calls Google's
 * `decodeIntegrityToken`, then hands the decoded payload to `evaluateVerdict`.
 *
 * Why this module exists
 * ----------------------
 * Play Integrity is only worth anything if the *server* decides. A client that
 * reports "integrity passed" is just a client making a claim. So the rules live
 * here, are pinned to the production certificate, and fail closed: any missing,
 * malformed, or unexpected field is a DENY with an explicit reason code, never
 * an implicit pass.
 *
 * The verdict shape is Google's `tokenPayloadExternal`. The sample below is the
 * response the Play Console shows for a healthy install of this app:
 *
 *   {
 *     requestDetails: {
 *       requestPackageName: "gagachat.app",
 *       timestampMillis: "1764800000000",
 *       nonce: "<server issued>",
 *     },
 *     accountDetails: { appLicensingVerdict: "LICENSED" },
 *     appIntegrity: {
 *       appRecognitionVerdict: "PLAY_RECOGNIZED",
 *       packageName: "gagachat.app",
 *       certificateSha256Digest: "89194484...5b40",
 *       versionCode: "82",
 *     },
 *     deviceIntegrity: {
 *       deviceRecognitionVerdict: [
 *         "MEETS_BASIC_INTEGRITY",
 *         "MEETS_DEVICE_INTEGRITY",
 *         "MEETS_STRONG_INTEGRITY",
 *       ],
 *     },
 *     recentDeviceActivity: { deviceActivityLevel: "LEVEL_3" },
 *     deviceAttributes: { sdkVersion: 32 },
 *     environmentDetails: { playProtectVerdict: "NO_ISSUES" },
 *     appAccessRiskVerdict: {
 *       appsDetected: ["KNOWN_INSTALLED", "UNKNOWN_INSTALLED", "UNKNOWN_CAPTURING"],
 *     },
 *   }
 */

/** The one package this backend serves. */
export const PACKAGE_NAME = "gagachat.app";

/**
 * SHA-256 of the production signing certificate, lowercase hex.
 *
 * This is the same value pinned in `android-native/ci/release-signing-public.json`
 * and `android-native/ci/direct-apk-signing-public.json`. A token signed by any
 * other certificate is a repackaged APK, so it must be rejected even if Play
 * says PLAY_RECOGNIZED (Play will happily recognise a different app signed with
 * a different key; the pin is what ties the token to *our* binary).
 *
 * Keep this a list so a real key rotation can accept old + new during the
 * overlap window instead of a flag day.
 */
export const PINNED_CERTIFICATE_SHA256 = [
  // Active upload key from 2026-12-04. Replaced the 89194484... keystore after
  // its password was lost. Play App Signing re-signs Play builds with the
  // managed deployment certificate, so both digests stay valid during overlap:
  // direct-download APKs report this one, Play installs report Google's.
  "c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91",
  // Current Play App Signing deployment certificate (Play Console key changed
  // 2026-12-04 18:57). Play installs report this digest, not the upload key's.
  "70df9fe7af1666b7b53138dc5fb09c9285fcfd755f485f70f420d9dc38a967ac",
  // Superseded 2026-12-04 (keystore password lost). Kept so installs already
  // signed with it keep passing integrity until they are updated.
  "89194484e993214024c86af422c97153abc475d768b81c11b1e2ffcaca015b40",
  // Previous Play deployment certificate, retired by the 2026-12-04 key change.
  "e17ec9981d7fe88406ec9b98cdb028af5b4515acdc5902d81a0d67b950f3cc31",
];

/** Minimum `versionCode` allowed to use integrity-gated features. */
export const MIN_VERSION_CODE = 82;

/**
 * Features that have a defined policy.
 *
 * The request body names the feature, so an unlisted name must be rejected
 * rather than defaulted — otherwise "wallet_transfer" can be downgraded to the
 * weakest tier simply by sending something else.
 */
export const KNOWN_FEATURES = [
  "chat",
  "sign_in",
  "wallet_transfer",
  "virtual_card",
  "account_recovery",
];

export function isKnownFeature(feature) {
  return typeof feature === "string" && KNOWN_FEATURES.includes(feature);
}

/** A token older than this is rejected even if otherwise perfect. */
export const MAX_TOKEN_AGE_MILLIS = 10 * 60 * 1000;

/** Clock skew tolerated for a token timestamped slightly in the future. */
export const MAX_CLOCK_SKEW_MILLIS = 60 * 1000;

/** Device activity levels, ordered from least to most recently used. */
const ACTIVITY_LEVELS = ["LEVEL_1", "LEVEL_2", "LEVEL_3", "LEVEL_4"];

/** Verdicts that mean "this device cannot be trusted to run the app". */
const CAPTURE_RISK_SIGNALS = ["UNKNOWN_CAPTURING"];

/** Play Protect verdicts that are acceptable. */
const ACCEPTABLE_PLAY_PROTECT = ["NO_ISSUES"];

/**
 * Normalise a certificate digest to lowercase hex.
 *
 * Google returns hex without separators, but keystore dumps and `keytool`
 * output are often colon separated and upper case. Comparing raw strings is a
 * classic source of silent mismatches, so normalise both sides.
 */
export function normaliseDigest(value) {
  if (typeof value !== "string") return "";
  return value.replace(/[^0-9a-fA-F]/g, "").toLowerCase();
}

/** Parse a numeric field that Google may send as a string or a number. */
function asInteger(value) {
  if (typeof value === "number" && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === "string" && /^\d+$/.test(value.trim())) return Number.parseInt(value, 10);
  return null;
}

function asStringArray(value) {
  return Array.isArray(value) ? value.filter((item) => typeof item === "string") : [];
}

/**
 * Generate a nonce for a Play Integrity standard request.
 *
 * The client asks the backend for a nonce, passes it to
 * `IntegrityManager.requestIntegrityToken`, and the backend later checks that
 * the token echoes the same value. Without this binding an attacker can replay
 * somebody else's valid token. 128 bits of randomness, base64url, is well above
 * Google's 16-byte minimum and URL safe.
 */
export function createNonce(randomBytes) {
  const bytes = randomBytes(16);
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/**
 * Pull `tokenPayloadExternal` out of Google's decode response.
 *
 * @returns {{ ok: true, payload: object } | { ok: false, reason: string }}
 */
export function extractPayload(decodeResponse) {
  if (!decodeResponse || typeof decodeResponse !== "object") {
    return { ok: false, reason: "DECODE_RESPONSE_NOT_OBJECT" };
  }
  const payload = decodeResponse.tokenPayloadExternal;
  if (!payload || typeof payload !== "object") {
    return { ok: false, reason: "TOKEN_PAYLOAD_MISSING" };
  }
  return { ok: true, payload };
}

/**
 * Evaluate a decoded integrity verdict against the server's expectations.
 *
 * @param {object} payload            decoded `tokenPayloadExternal`
 * @param {object} expected
 * @param {string} expected.nonce     the nonce this server issued
 * @param {number} [expected.nowMillis]
 * @param {number} [expected.minVersionCode]
 * @param {string[]} [expected.certificateSha256Digest]
 * @param {boolean} [expected.requireLicensed]
 * @param {string} [expected.minDeviceActivityLevel]
 * @param {boolean} [expected.requireStrongIntegrity]
 * @returns {{ ok: boolean, reasons: string[], signals: object }}
 */
export function evaluateVerdict(payload, expected = {}) {
  const reasons = [];
  const nowMillis = Number.isFinite(expected.nowMillis) ? expected.nowMillis : Date.now();
  const minVersionCode = Number.isInteger(expected.minVersionCode)
    ? expected.minVersionCode
    : MIN_VERSION_CODE;
  const pinned = (expected.certificateSha256Digest ?? PINNED_CERTIFICATE_SHA256).map(normaliseDigest);
  const requireLicensed = expected.requireLicensed !== false;
  const minActivity = expected.minDeviceActivityLevel ?? "LEVEL_2";
  const requireStrong = expected.requireStrongIntegrity === true;
  const blockOnCaptureRisk = expected.blockOnCaptureRisk === true;

  const signals = {
    packageName: null,
    versionCode: null,
    certificateSha256Digest: null,
    deviceRecognitionVerdict: [],
    deviceActivityLevel: null,
    playProtectVerdict: null,
    appAccessRiskVerdict: [],
    appLicensingVerdict: null,
    timestampMillis: null,
    screenCaptureRisk: false,
  };

  if (!payload || typeof payload !== "object") {
    return { ok: false, reasons: ["PAYLOAD_NOT_OBJECT"], signals };
  }

  // ---- requestDetails: is this token for us, fresh, and for this request? ----
  const request = payload.requestDetails;
  if (!request || typeof request !== "object") {
    reasons.push("REQUEST_DETAILS_MISSING");
  } else {
    if (request.requestPackageName !== PACKAGE_NAME) {
      reasons.push("REQUEST_PACKAGE_MISMATCH");
    }

    const timestamp = asInteger(request.timestampMillis);
    signals.timestampMillis = timestamp;
    if (timestamp === null) {
      reasons.push("TIMESTAMP_MISSING");
    } else {
      const age = nowMillis - timestamp;
      if (age > MAX_TOKEN_AGE_MILLIS) reasons.push("TOKEN_EXPIRED");
      if (age < -MAX_CLOCK_SKEW_MILLIS) reasons.push("TOKEN_FROM_FUTURE");
    }

    // Bind the token to the nonce this server issued. A token without a nonce,
    // or with a different one, is a replay of somebody else's session.
    const expectedNonce = expected.nonce;
    if (typeof expectedNonce !== "string" || expectedNonce.length < 16) {
      reasons.push("EXPECTED_NONCE_INVALID");
    } else if (request.nonce !== expectedNonce) {
      reasons.push("NONCE_MISMATCH");
    }
  }

  // ---- accountDetails: did this install come from a Play licence? ----
  const licensing = payload.accountDetails?.appLicensingVerdict ?? null;
  signals.appLicensingVerdict = licensing;
  if (requireLicensed && licensing !== "LICENSED") {
    reasons.push("NOT_LICENSED");
  }

  // ---- appIntegrity: is this binary the one we published? ----
  const app = payload.appIntegrity;
  if (!app || typeof app !== "object") {
    reasons.push("APP_INTEGRITY_MISSING");
  } else {
    if (app.appRecognitionVerdict !== "PLAY_RECOGNIZED") {
      reasons.push("APP_NOT_PLAY_RECOGNIZED");
    }
    signals.packageName = app.packageName ?? null;
    if (app.packageName !== PACKAGE_NAME) {
      reasons.push("APP_PACKAGE_MISMATCH");
    }

    const digest = normaliseDigest(app.certificateSha256Digest);
    signals.certificateSha256Digest = digest || null;
    if (!digest) {
      reasons.push("CERTIFICATE_DIGEST_MISSING");
    } else if (!pinned.includes(digest)) {
      reasons.push("CERTIFICATE_NOT_PINNED");
    }

    const versionCode = asInteger(app.versionCode);
    signals.versionCode = versionCode;
    if (versionCode === null) {
      reasons.push("VERSION_CODE_MISSING");
    } else if (versionCode < minVersionCode) {
      reasons.push("VERSION_CODE_TOO_OLD");
    }
  }

  // ---- deviceIntegrity: is the device itself trustworthy? ----
  const device = payload.deviceIntegrity;
  if (!device || typeof device !== "object") {
    reasons.push("DEVICE_INTEGRITY_MISSING");
  } else {
    const verdicts = asStringArray(device.deviceRecognitionVerdict);
    signals.deviceRecognitionVerdict = verdicts;
    // MEETS_DEVICE_INTEGRITY is the baseline: the device passed Play's
    // tamper/emulator checks. MEETS_BASIC_INTEGRITY alone is not enough for
    // anything that touches money or private messages.
    if (!verdicts.includes("MEETS_DEVICE_INTEGRITY")) {
      reasons.push("DEVICE_INTEGRITY_NOT_MET");
    }
    if (requireStrong && !verdicts.includes("MEETS_STRONG_INTEGRITY")) {
      reasons.push("STRONG_INTEGRITY_NOT_MET");
    }
  }

  // ---- recentDeviceActivity: has this device been active recently? ----
  const level = payload.recentDeviceActivity?.deviceActivityLevel ?? null;
  signals.deviceActivityLevel = level;
  if (level === null) {
    reasons.push("DEVICE_ACTIVITY_MISSING");
  } else {
    const actual = ACTIVITY_LEVELS.indexOf(level);
    const required = ACTIVITY_LEVELS.indexOf(minActivity);
    if (actual < 0) {
      reasons.push("DEVICE_ACTIVITY_UNKNOWN");
    } else if (required >= 0 && actual < required) {
      reasons.push("DEVICE_ACTIVITY_TOO_LOW");
    }
  }

  // ---- environmentDetails: Play Protect state of the device ----
  const playProtect = payload.environmentDetails?.playProtectVerdict ?? null;
  signals.playProtectVerdict = playProtect;
  if (playProtect === null) {
    reasons.push("PLAY_PROTECT_MISSING");
  } else if (!ACCEPTABLE_PLAY_PROTECT.includes(playProtect)) {
    reasons.push(`PLAY_PROTECT_${playProtect}`);
  }

  // ---- appAccessRiskVerdict: screen capture / overlay risk ----
  // `appsDetected` lists what Play saw running alongside us. KNOWN_INSTALLED
  // and UNKNOWN_INSTALLED are common and benign. UNKNOWN_CAPTURING means an
  // unrecognised app that can read the screen is present.
  //
  // Google's guidance is that this is a *risk signal*, not a ban: plenty of
  // honest users have a screen recorder or an accessibility tool installed.
  // Blocking outright would lock them out of chat. So by default we surface
  // `screenCaptureRisk` and let sensitive screens react (force FLAG_SECURE,
  // suppress card reveal, refuse a QR zoom). Callers that genuinely must not
  // run under capture (e.g. a future card-details screen) can pass
  // `blockOnCaptureRisk: true` and get a hard DENY.
  const detected = asStringArray(payload.appAccessRiskVerdict?.appsDetected);
  signals.appAccessRiskVerdict = detected;
  signals.screenCaptureRisk = detected.some((signal) => CAPTURE_RISK_SIGNALS.includes(signal));
  if (blockOnCaptureRisk && signals.screenCaptureRisk) {
    reasons.push("APP_ACCESS_RISK_UNKNOWN_CAPTURING");
  }

  return { ok: reasons.length === 0, reasons, signals };
}

/**
 * Turn an evaluation into the small object the client is allowed to see.
 *
 * Never leak the raw signals to the client: certificate digests, version codes
 * and the exact failing check are useful to an attacker probing the gate. The
 * server logs the detail; the client gets a coarse verdict.
 */
export function toPublicVerdict(result) {
  return {
    verdict: result.ok ? "ALLOW" : "DENY",
    // A stable, non-enumerable reason for support tooling. Not the full list.
    reason: result.ok ? null : (result.reasons[0] ?? "UNKNOWN"),
  };
}

/**
 * Decide what a given feature is allowed to do with a verdict.
 *
 * Not every feature needs the same bar. Reading public content should work on a
 * device that merely fails STRONG integrity; moving money should not.
 */
export function requiredLevelFor(feature) {
  switch (feature) {
    case "wallet_transfer":
    case "virtual_card":
      return { requireStrongIntegrity: true, minDeviceActivityLevel: "LEVEL_2" };
    case "account_recovery":
      return { requireStrongIntegrity: true, minDeviceActivityLevel: "LEVEL_3" };
    case "chat":
    case "sign_in":
      return { requireStrongIntegrity: false, minDeviceActivityLevel: "LEVEL_2" };
    default:
      // Fail closed. An unrecognised feature must never inherit the weakest
      // policy: the caller picks the feature, so a typo or an invented name
      // would otherwise be a way to ask for the lowest bar. Callers should
      // reject unknown features outright; this is the backstop if one does not.
      return { requireStrongIntegrity: true, minDeviceActivityLevel: "LEVEL_3" };
  }
}
