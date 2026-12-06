// @ts-nocheck - Supabase Edge Functions run on the Deno runtime.
import { cleanupFirebase, firebaseEnv } from './firebase.ts';

const url = Deno.env.get('SUPABASE_URL') ?? '';
const anon = Deno.env.get('SUPABASE_ANON_KEY') ?? '';
const service = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') ?? '';

const cors = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, apikey, content-type',
};
const reply = (status: number, error: string) =>
  new Response(JSON.stringify({ error }), {
    status,
    headers: { ...cors, 'Content-Type': 'application/json' },
  });

const serviceHeaders = {
  apikey: service,
  Authorization: `Bearer ${service}`,
  'Content-Type': 'application/json',
};

/** Returns the authenticated Supabase user id, or null. */
async function callerId(authorization: string): Promise<string | null> {
  try {
    const response = await fetch(`${url}/auth/v1/user`, {
      headers: { apikey: anon, Authorization: authorization },
      signal: AbortSignal.timeout(8000),
    });
    if (!response.ok) return null;
    const user = await response.json();
    return typeof user?.id === 'string' && user.id ? user.id : null;
  } catch {
    return null;
  }
}

async function recordTombstone(userId: string, firebaseUid: string, error: string): Promise<void> {
  await fetch(`${url}/rest/v1/rpc/gaga_deletion_tombstone_record`, {
    method: 'POST',
    headers: serviceHeaders,
    body: JSON.stringify({ p_user_id: userId, p_firebase_uid: firebaseUid, p_error: error }),
    signal: AbortSignal.timeout(10_000),
  });
}

async function clearTombstone(userId: string): Promise<void> {
  await fetch(`${url}/rest/v1/rpc/gaga_deletion_tombstone_clear`, {
    method: 'POST',
    headers: serviceHeaders,
    body: JSON.stringify({ p_user_id: userId }),
    signal: AbortSignal.timeout(10_000),
  });
}

/**
 * Service-role retry path. Drains tombstones left behind when the Supabase
 * account was removed but Firebase cleanup could not finish. Invoke with the
 * service-role bearer and body `{ "retry_tombstones": true }`.
 */
async function retryTombstones(): Promise<Response> {
  const listed = await fetch(`${url}/rest/v1/rpc/gaga_deletion_tombstone_pending`, {
    method: 'POST',
    headers: serviceHeaders,
    body: '{}',
    signal: AbortSignal.timeout(10_000),
  });
  if (!listed.ok) return reply(503, 'Could not read pending deletions');
  const rows = await listed.json();
  const env = firebaseEnv();
  let cleared = 0;
  let failed = 0;
  for (const row of Array.isArray(rows) ? rows : []) {
    const uid = row?.firebase_uid ?? row?.user_id;
    if (typeof uid !== 'string' || !uid) continue;
    const result = await cleanupFirebase(uid, env);
    if (result.ok) {
      await clearTombstone(row.user_id ?? uid);
      cleared += 1;
    } else {
      await recordTombstone(row.user_id ?? uid, uid, result.errors.join(','));
      failed += 1;
    }
  }
  return new Response(JSON.stringify({ retried: cleared + failed, cleared, failed }), {
    status: 200,
    headers: { ...cors, 'Content-Type': 'application/json' },
  });
}

Deno.serve(async request => {
  if (request.method === 'OPTIONS') return new Response(null, { headers: cors });
  if (request.method !== 'POST') return reply(405, 'Method not allowed');
  const authorization = request.headers.get('Authorization') ?? '';
  if (!authorization.startsWith('Bearer ')) return reply(401, 'Authentication required');

  // Service-role retry drain for tombstones left by a partial cleanup.
  if (service && authorization === `Bearer ${service}`) {
    let body: { retry_tombstones?: boolean } = {};
    try {
      body = await request.json();
    } catch {
      body = {};
    }
    if (body?.retry_tombstones === true) return retryTombstones();
    return reply(403, 'Service role may only retry pending deletions');
  }

  const userId = await callerId(authorization);
  if (!userId) return reply(401, 'Authentication required');

  const userHeaders = { apikey: anon, Authorization: authorization, 'Content-Type': 'application/json' };
  try {
    // The RPC checks the live session and recent authentication on every batch.
    for (let batch = 0; batch < 20; batch++) {
      const list = await fetch(`${url}/rest/v1/rpc/gaga_deletion_media`, {
        method: 'POST',
        headers: userHeaders,
        body: '{}',
        signal: AbortSignal.timeout(10000),
      });
      if (!list.ok) return reply(list.status === 401 || list.status === 403 ? 403 : 503, 'Sign in again before deleting your account');
      const objects: { bucket_id: string; name: string }[] = await list.json();
      if (!objects.length) {
        const done = await fetch(`${url}/rest/v1/rpc/delete_own_account`, {
          method: 'POST',
          headers: userHeaders,
          body: '{}',
          signal: AbortSignal.timeout(10000),
        });
        if (!done.ok) return reply(503, 'Account deletion could not finish; please retry');

        // Supabase is authoritative and is now gone. Finish the mirrored
        // Firebase identity; if that fails, persist a retry tombstone so the
        // service-role drain can complete it later.
        const cleanup = await cleanupFirebase(userId, firebaseEnv());
        if (cleanup.ok) {
          await clearTombstone(userId);
        } else {
          await recordTombstone(userId, userId, cleanup.errors.join(','));
        }
        return new Response(null, { status: 204, headers: cors });
      }
      const buckets = new Map<string, string[]>();
      for (const object of objects) buckets.set(object.bucket_id, [...(buckets.get(object.bucket_id) ?? []), object.name]);
      for (const [bucket, prefixes] of buckets) {
        // Storage API removes both metadata and stored bytes. Never delete its SQL rows directly.
        const removed = await fetch(`${url}/storage/v1/object/${encodeURIComponent(bucket)}`, {
          method: 'DELETE',
          headers: { apikey: service, Authorization: `Bearer ${service}`, 'Content-Type': 'application/json' },
          body: JSON.stringify({ prefixes }),
          signal: AbortSignal.timeout(10000),
        });
        if (!removed.ok) return reply(503, 'Media cleanup could not finish; your account remains available. Please retry');
      }
    }
    return reply(503, 'More media needs cleanup. Please retry to continue');
  } catch {
    return reply(503, 'Deletion service unavailable. Please retry');
  }
});
