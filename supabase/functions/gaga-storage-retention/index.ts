import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

type QueueRow = {
  id: string;
  storage_url: string;
};

function jwtRole(token: string): string | null {
  try {
    const part = token.split(".")[1];
    if (!part) return null;
    const base64 = part.replace(/-/g, "+").replace(/_/g, "/");
    const padded = base64 + "=".repeat((4 - (base64.length % 4)) % 4);
    const bytes = Uint8Array.from(atob(padded), (c) => c.charCodeAt(0));
    const claims = JSON.parse(new TextDecoder().decode(bytes));
    return typeof claims.role === "string" ? claims.role : null;
  } catch {
    return null;
  }
}

function storageObject(url: string, expectedOrigin: string): { bucket: string; path: string } | null {
  try {
    const parsed = new URL(url);
    // Never let a queued URL select an object from an arbitrary host. The worker
    // may delete only objects belonging to this exact Supabase project.
    if (parsed.origin !== expectedOrigin || parsed.username || parsed.password) return null;
    const parts = parsed.pathname.split("/").filter(Boolean);
    const objectIndex = parts.indexOf("object");
    if (objectIndex < 0 || objectIndex + 2 >= parts.length) return null;
    const mode = parts[objectIndex + 1];
    const bucket = parts[objectIndex + 2];
    const pathParts = parts.slice(objectIndex + 3);
    if (!["public", "sign", "authenticated"].includes(mode)) return null;
    if (!["chat-media", "voice-messages"].includes(bucket) || pathParts.length === 0) return null;
    return {
      bucket,
      path: pathParts.map((part) => decodeURIComponent(part)).join("/"),
    };
  } catch {
    return null;
  }
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") {
    return new Response("Method not allowed", { status: 405 });
  }

  const authorization = request.headers.get("authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) {
    return new Response("Service role authorization required", { status: 401 });
  }
  const token = authorization.slice("Bearer ".length);
  if (jwtRole(token) !== "service_role") {
    return new Response("Forbidden", { status: 403 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !serviceRoleKey) {
    return new Response("Storage retention worker is not configured", { status: 503 });
  }

  let expectedOrigin: string;
  try {
    expectedOrigin = new URL(supabaseUrl).origin;
  } catch {
    return new Response("Storage retention worker has an invalid project URL", { status: 503 });
  }

  const client = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  const { data, error } = await client.rpc("gaga_expired_media_queue_batch", {
    p_limit: 100,
  });

  if (error) {
    return Response.json({ error: "queue_read_failed" }, { status: 500 });
  }

  const rows = (data ?? []) as QueueRow[];
  const groups = new Map<string, Map<string, string[]>>();
  const invalid: string[] = [];

  for (const row of rows) {
    const object = storageObject(row.storage_url, expectedOrigin);
    if (!object) {
      invalid.push(row.id);
      continue;
    }
    const bucketPaths = groups.get(object.bucket) ?? new Map<string, string[]>();
    const ids = bucketPaths.get(object.path) ?? [];
    ids.push(row.id);
    bucketPaths.set(object.path, ids);
    groups.set(object.bucket, bucketPaths);
  }

  let deletedObjects = 0;
  let failedObjects = 0;

  for (const [bucket, paths] of groups) {
    const entries = [...paths.entries()];
    for (let offset = 0; offset < entries.length; offset += 100) {
      const chunk = entries.slice(offset, offset + 100);
      const { error: removeError } = await client.storage
        .from(bucket)
        .remove(chunk.map(([path]) => path));

      for (const [, ids] of chunk) {
        if (removeError) {
          failedObjects++;
          // Increment attempts using the current persisted value; PostgREST
          // does not support an atomic arithmetic expression in update payloads.
          await client.rpc("gaga_record_expired_media_failure", {
            p_ids: ids,
            p_error: String(removeError.message).slice(0, 500),
          });
        } else {
          const { error: markError } = await client.rpc("gaga_mark_expired_media_deleted", {
            p_ids: ids,
          });
          if (markError) failedObjects++;
          else deletedObjects++;
        }
      }
    }
  }

  if (invalid.length > 0) {
    await client.rpc("gaga_record_expired_media_failure", {
      p_ids: invalid,
      p_error: "Unsupported or malformed Storage URL",
    });
    failedObjects += invalid.length;
  }

  return Response.json({
    inspected: rows.length,
    deletedObjects,
    failedObjects,
    remainingBatch: rows.length === 100,
  });
});
