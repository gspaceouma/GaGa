import test from 'node:test';
import assert from 'node:assert/strict';

const config = {
  SUPABASE_URL: 'https://example.supabase.co',
  SUPABASE_ANON_KEY: 'test-public-key',
  TRANSCRIBE_API_KEY: 'test-provider-key',
  TRANSCRIBE_API_URL: 'https://api.openai.com/v1/audio/transcriptions',
  TRANSCRIBE_MODEL: 'whisper-1',
};
let handler;
globalThis.Deno = { env: { get: key => config[key] }, serve: fn => { handler = fn; } };
await import('../index.ts');

const userId = '11111111-1111-4111-8111-111111111111';
const messageId = '22222222-2222-4222-8222-222222222222';
const storageUrl = `${config.SUPABASE_URL}/storage/v1/object/chat-media/voice.m4a`;

function request(token = 'user-test', body = { message_id: messageId }) {
  return new Request('https://example/functions/v1/transcribe-voice', {
    method: 'POST',
    headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

function backend({
  authStatus = 200,
  session = true,
  message = { id: messageId, chat_id: 'chat-1', type: 'audio', media_url: storageUrl },
  audioBytes = 1024,
} = {}) {
  const calls = [];
  globalThis.fetch = async (url, init = {}) => {
    calls.push(String(url));
    const target = String(url);
    if (target.endsWith('/auth/v1/user')) return Response.json({ id: userId }, { status: authStatus });
    if (target.endsWith('/rpc/gaga_session_active')) {
      assert.equal(init.method, 'POST');
      assert.equal(init.body, '{}');
      return Response.json(session);
    }
    if (target.startsWith(`${config.SUPABASE_URL}/rest/v1/messages`)) {
      assert.match(init.headers.Authorization, /^Bearer user-test$/);
      return Response.json(message ? [message] : []);
    }
    if (target === storageUrl) {
      return new Response(new Uint8Array(audioBytes), {
        headers: { 'content-type': 'audio/mp4', 'content-length': String(audioBytes) },
      });
    }
    if (target === config.TRANSCRIBE_API_URL) {
      assert.equal(init.headers.Authorization, 'Bearer test-provider-key');
      return Response.json({ text: 'Hello from a voice note' });
    }
    throw new Error('Unexpected request: ' + target);
  };
  return calls;
}

test('missing bearer token is rejected without backend access', async () => {
  const calls = backend();
  assert.equal((await handler(request(''))).status, 401);
  assert.equal(calls.length, 0);
});

test('revoked session never reaches the message table', async () => {
  const calls = backend({ session: false });
  assert.equal((await handler(request())).status, 401);
  assert.equal(calls.some(url => url.includes('/rest/v1/messages')), false);
  assert.equal(calls.some(url => url === config.TRANSCRIBE_API_URL), false);
});

test('malformed message id is rejected', async () => {
  backend();
  assert.equal((await handler(request('user-test', { message_id: 'not-a-uuid' }))).status, 400);
});

test('unknown message is a 404', async () => {
  backend({ message: null });
  assert.equal((await handler(request())).status, 404);
});

test('non-audio messages are refused', async () => {
  backend({ message: { id: messageId, chat_id: 'chat-1', type: 'image', media_url: storageUrl } });
  assert.equal((await handler(request())).status, 400);
});

test('media outside project storage is refused (SSRF guard)', async () => {
  backend({
    message: { id: messageId, chat_id: 'chat-1', type: 'audio', media_url: 'https://evil.example/audio.m4a' },
  });
  const response = await handler(request());
  assert.equal(response.status, 400);
  assert.equal((await response.json()).error, 'unsupported_media_source');
});

test('oversized audio is refused before the provider call', async () => {
  const calls = backend({ audioBytes: 26 * 1024 * 1024 });
  const response = await handler(request());
  assert.equal(response.status, 413);
  assert.equal(calls.some(url => url === config.TRANSCRIBE_API_URL), false);
});

test('active session gets a transcript back', async () => {
  const calls = backend();
  const response = await handler(request());
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.transcript, 'Hello from a voice note');
  assert.equal(body.message_id, messageId);
  assert.equal(body.model, 'whisper-1');
  assert.equal(body.provider, 'api.openai.com');
  assert.equal(calls.filter(url => url === config.TRANSCRIBE_API_URL).length, 1);
});
