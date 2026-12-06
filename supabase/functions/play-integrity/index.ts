/**
 * `play-integrity` Edge Function.
 *
 * Two entry points:
 *
 *   POST /functions/v1/play-integrity/challenge   (user JWT)
 *        Issues a single-use nonce for a Play Integrity standard request.
 *
 *   POST /functions/v1/play-integrity/verify      (user JWT)
 *        Body: { integrityToken, nonce, feature? }
 *        Calls Google's `decodeIntegrityToken`, evaluates the verdict against
 *        the pinned production certificate, consumes the nonce, and returns a
 *        coarse ALLOW/DENY. The detailed signals are logged server-side only.
 *
 * Design notes
 * ------------
 * * The client never decides anything. It forwards an opaque token; the verdict
 *   is computed here.
 * * The nonce is issued and consumed server-side, so a captured token cannot be
 *   replayed. Consumption is a conditional UPDATE (`consumed_at is null`) so two
 *   concurrent requests cannot both win.
 * * `PLAY_INTEGRITY_SERVICE_ACCOUNT` holds the service-account JSON. Without it
 *   the function answers 503 rather than pretending to verify.
 * * Nothing here trusts `tokenPayloadExternal` shape blindly: `evaluateVerdict`
 *   fails closed on every missing section.
 */

import {
  PACKAGE_NAME,
  createNonce,
  evaluateVerdict,
  extractPayload,
  isKnownFeature,
  requiredLevelFor,
  toPublicVerdict,
} from "./integrity.mjs";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const ANON = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const SERVICE_ACCOUNT_RAW = Deno.env.get("PLAY_INTEGRITY_SERVICE_ACCOUNT") ?? "";
const MIN_VERSION_CODE = Number.parseInt(Deno.env.get("PLAY_INTEGRITY_MIN_VERSION_CODE") ?? "82", 10);
const CHALLENGE_TTL_SECONDS = 5 * 60;

const DECODE_URL = `https://playintegrity.googleapis.com/v1/${PACKAGE_NAME}:decodeIntegrityToken`;
const SCOPE = "https://www.googleapis.com/auth/playintegrity";

function json(payload: unknown, status = 200) {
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
// Google service-account OAuth (RS256 JWT bearer grant)
// ---------------------------------------------------------------------------

type ServiceAccount = { client_email: string; private_key: string; token_uri: string };

let cachedToken: { value: string; expiresAt: number } | null = null;

function readServiceAccount(): ServiceAccount | null {
  if (!SERVICE_ACCOUNT_RAW) return null;
  try {
    const parsed = JSON.parse(SERVICE_ACCOUNT_RAW);
    if (typeof parsed?.client_email !== "string" || typeof parsed?.private_key !== "string") {
      return null;
    }
    return {
      client_email: parsed.client_email,
      private_key: parsed.private_key,
      token_uri: parsed.token_uri ?? "https://oauth2.googleapis.com/token",
    };
  } catch {
    return null;
  }
}

function base64url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToDer(pem: string): Uint8Array {
  const body = pem
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s+/g, "");
  const raw = atob(body);
  const der = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) der[i] = raw.charCodeAt(i);
  return der;
}

async function accessToken(account: ServiceAccount): Promise<string | null> {
  const now = Math.floor(Date.now() / 1000);
  if (cachedToken && cachedToken.expiresAt - 60 > now) return cachedToken.value;

  const header = base64url(new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claims = base64url(
    new TextEncoder().encode(
      JSON.stringify({
        iss: account.client_email,
        scope: SCOPE,
        aud: account.token_uri,
        iat: now,
        exp: now + 3600,
      }),
    ),
  );
  const signingInput = `${header}.${claims}`;

  let key: CryptoKey;
  try {
    key = await crypto.subtle.importKey(
      "pkcs8",
      pemToDer(account.private_key),
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["sign"],
    );
  } catch {
    return null;
  }
  const signature = new Uint8Array(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(signingInput)),
  );
  const assertion = `${signingInput}.${base64url(signature)}`;

  const response = await fetchTimed(account.token_uri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  }).catch(() => null);
  if (!response?.ok) return null;

  const body = await response.json();
  if (typeof body?.access_token !== "string") return null;
  cachedToken = {
    value: body.access_token,
    expiresAt: now + (Number(body.expires_in) || 3600),
  };
  return cachedToken.value;
}

// ---------------------------------------------------------------------------
// Nonce storage
// ---------------------------------------------------------------------------

async function issueChallenge(userId: string): Promise<string | null> {
  const nonce = createNonce((n) => crypto.getRandomValues(new Uint8Array(n)));
  const expiresAt = new Date(Date.now() + CHALLENGE_TTL_SECONDS * 1000).toISOString();
  const response = await fetchTimed(`${SUPABASE_URL}/rest/v1/play_integrity_challenges`, {
    method: "POST",
    headers: { ...serviceHeaders(), Prefer: "return=minimal" },
    body: JSON.stringify({ nonce, user_id: userId, expires_at: expiresAt }),
  }).catch(() => null);
  return response?.ok ? nonce : null;
}

/**
 * Atomically consume a nonce. Returns false if it is unknown, already used, or
 * expired — all of which must be treated as a replay attempt.
 */
async function consumeChallenge(userId: string, nonce: string): Promise<boolean> {
  const query = new URL(`${SUPABASE_URL}/rest/v1/play_integrity_challenges`);
  query.searchParams.set("nonce", `eq.${nonce}`);
  query.searchParams.set("user_id", `eq.${userId}`);
  query.searchParams.set("consumed_at", "is.null");
  query.searchParams.set("expires_at", `gt.${new Date().toISOString()}`);
  const response = await fetchTimed(query.toString(), {
    method: "PATCH",
    headers: { ...serviceHeaders(), Prefer: "return=representation" },
    body: JSON.stringify({ consumed_at: new Date().toISOString() }),
  }).catch(() => null);
  if (!response?.ok) return false;
  const rows = await response.json();
  return Array.isArray(rows) && rows.length === 1;
}

async function recordVerdict(
  userId: string,
  feature: string,
  result: { ok: boolean; reasons: string[]; signals: Record<string, unknown> },
) {
  await fetchTimed(`${SUPABASE_URL}/rest/v1/play_integrity_verdicts`, {
    method: "POST",
    headers: { ...serviceHeaders(), Prefer: "return=minimal" },
    body: JSON.stringify({
      user_id: userId,
      feature,
      allowed: result.ok,
      reasons: result.reasons,
      signals: result.signals,
    }),
  }).catch(() => null);
}

// ---------------------------------------------------------------------------
// Handlers
// ---------------------------------------------------------------------------

async function handleChallenge(request: Request): Promise<Response> {
  const userId = await verifyUser(request.headers.get("Authorization") ?? "");
  if (!userId) return json({ error: "UNAUTHORIZED" }, 401);

  const nonce = await issueChallenge(userId);
  if (!nonce) return json({ error: "CHALLENGE_UNAVAILABLE" }, 503);

  return json({ nonce, ttlSeconds: CHALLENGE_TTL_SECONDS });
}

async function handleVerify(request: Request): Promise<Response> {
  const userId = await verifyUser(request.headers.get("Authorization") ?? "");
  if (!userId) return json({ error: "UNAUTHORIZED" }, 401);

  let body: { integrityToken?: unknown; nonce?: unknown; feature?: unknown };
  try {
    body = await request.json();
  } catch {
    return json({ error: "INVALID_JSON" }, 400);
  }

  const token = typeof body.integrityToken === "string" ? body.integrityToken.trim() : "";
  const nonce = typeof body.nonce === "string" ? body.nonce.trim() : "";
  const feature = typeof body.feature === "string" ? body.feature : "sign_in";
  if (!token || token.length > 16_384) return json({ error: "INTEGRITY_TOKEN_INVALID" }, 400);
  if (!nonce) return json({ error: "NONCE_REQUIRED" }, 400);
  // Reject an unrecognised feature instead of defaulting it. The body names the
  // feature, so defaulting would let a caller ask for a wallet transfer's
  // guarantees under a name that maps to the weakest policy.
  if (!isKnownFeature(feature)) return json({ error: "FEATURE_UNKNOWN" }, 400);

  const account = readServiceAccount();
  if (!account) return json({ error: "PLAY_INTEGRITY_NOT_CONFIGURED" }, 503);

  // Consume before calling Google: a token is single-use, so burning the nonce
  // first means a flood of replays cannot amplify into Google API calls.
  if (!(await consumeChallenge(userId, nonce))) {
    return json({ verdict: "DENY", reason: "NONCE_UNKNOWN_OR_USED" }, 409);
  }

  const access = await accessToken(account);
  if (!access) return json({ error: "PLAY_INTEGRITY_AUTH_FAILED" }, 503);

  const decodeResponse = await fetchTimed(DECODE_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${access}`, "Content-Type": "application/json" },
    body: JSON.stringify({ integrity_token: token }),
  }).catch(() => null);

  if (!decodeResponse) return json({ error: "PLAY_INTEGRITY_UNREACHABLE" }, 502);
  if (!decodeResponse.ok) {
    // 400 from Google means the token was malformed or for another package.
    const status = decodeResponse.status === 400 ? 400 : 502;
    return json({ verdict: "DENY", reason: "TOKEN_REJECTED_BY_GOOGLE" }, status);
  }

  const extracted = extractPayload(await decodeResponse.json());
  if (!extracted.ok) {
    return json({ verdict: "DENY", reason: extracted.reason }, 400);
  }

  const result = evaluateVerdict(extracted.payload, {
    nonce,
    minVersionCode: Number.isInteger(MIN_VERSION_CODE) ? MIN_VERSION_CODE : 82,
    ...requiredLevelFor(feature),
  });

  await recordVerdict(userId, feature, result);

  // Sensitive screens additionally get the capture-risk flag so the client can
  // force FLAG_SECURE even when the overall verdict is ALLOW.
  const publicVerdict = toPublicVerdict(result);
  return json({
    ...publicVerdict,
    screenCaptureRisk: result.ok ? result.signals.screenCaptureRisk === true : false,
  });
}

Deno.serve(async (request: Request) => {
  const url = new URL(request.url);
  const path = url.pathname.replace(/^\/play-integrity/, "").replace(/\/+$/, "");

  if (request.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  if (path === "/challenge") return handleChallenge(request);
  if (path === "/verify" || path === "") return handleVerify(request);
  return json({ error: "NOT_FOUND" }, 404);
});
