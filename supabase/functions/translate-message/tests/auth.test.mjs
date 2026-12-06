import test from 'node:test';
import assert from 'node:assert/strict';

const config = {
  SUPABASE_URL: 'https://example.supabase.co',
  SUPABASE_ANON_KEY: 'test-public-key',
  TRANSLATE_API_URL: 'https://translate.example/translate',
  TRANSLATE_API_KEY: 'test-provider-key',
};
let handler;
globalThis.Deno = { env: { get: key => config[key] }, serve: fn => { handler = fn; } };
await import('../index.ts');

const userId = '11111111-1111-4111-8111-111111111111';
function request(token = 'user-test', body = { text: 'Hello', target: 'bn', source: 'en' }) {
  return new Request('https://example/functions/v1/translate-message', {
    method: 'POST',
    headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}
function backend({ authStatus = 200, session = true, sessionStatus = 200 } = {}) {
  const calls = [];
  globalThis.fetch = async (url, init = {}) => {
    calls.push(String(url));
    if (String(url).endsWith('/auth/v1/user')) return Response.json({ id: userId }, { status: authStatus });
    if (String(url).endsWith('/rpc/gaga_session_active')) {
      assert.equal(init.method, 'POST');
      assert.equal(init.body, '{}');
      assert.equal(init.headers.Authorization, 'Bearer user-test');
      return Response.json(session, { status: sessionStatus });
    }
    if (String(url) === config.TRANSLATE_API_URL) {
      return Response.json({ translatedText: 'হ্যালো', detectedLanguage: { language: 'en' } });
    }
    throw new Error('Unexpected request: ' + url);
  };
  return calls;
}

test('missing bearer token is rejected without backend access', async () => {
  const calls = backend();
  assert.equal((await handler(request(''))).status, 401);
  assert.equal(calls.length, 0);
});
test('invalid JWT is rejected before session lookup', async () => {
  const calls = backend({ authStatus: 401 });
  assert.equal((await handler(request())).status, 401);
  assert.equal(calls.length, 1);
});
test('revoked session cannot submit text to translation provider', async () => {
  const calls = backend({ session: false });
  assert.equal((await handler(request())).status, 401);
  assert.equal(calls.length, 2);
  assert.equal(calls.some(url => url === config.TRANSLATE_API_URL), false);
});
test('session RPC errors fail closed', async () => {
  for (const status of [401, 403, 500]) {
    const calls = backend({ sessionStatus: status });
    assert.equal((await handler(request())).status, 401);
    assert.equal(calls.length, 2);
  }
});
test('only literal boolean true represents an active session', async () => {
  for (const session of ['true', 1, {}, null]) {
    backend({ session });
    assert.equal((await handler(request())).status, 401);
  }
});
test('active session may translate after authentication', async () => {
  const calls = backend();
  const response = await handler(request());
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.translated, 'হ্যালো');
  assert.equal(body.provider, 'libretranslate');
  assert.equal(calls.length, 3);
});
