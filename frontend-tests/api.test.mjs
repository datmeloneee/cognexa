import { test, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { api, ApiError } from '../src/main/resources/static/assets/api.js';
import { escape } from '../src/main/resources/static/assets/ui.js';

const originalFetch = globalThis.fetch;
const originalWindow = globalThis.window;
afterEach(() => { globalThis.fetch = originalFetch; globalThis.window = originalWindow; });

test('mutations obtain CSRF and send cookies without exposing JWT to JS', async () => {
  const calls = [];
  globalThis.fetch = async (path, options) => {
    calls.push({ path, options });
    return new Response(JSON.stringify(path === '/api/auth/csrf' ? { headerName: 'X-XSRF-TOKEN', token: 'csrf' } : { id: 'created' }), { status: 200 });
  };
  await api('/api/communities', { method: 'POST', body: { name: 'Team' } });
  assert.equal(calls.length, 2);
  assert.equal(calls[1].options.headers['X-XSRF-TOKEN'], 'csrf');
  assert.equal(calls[1].options.credentials, 'same-origin');
  assert.equal(calls[1].options.headers.Authorization, undefined);
});

test('multipart boundary is left to the browser', async () => {
  let upload;
  globalThis.fetch = async (path, options) => {
    if (path === '/api/auth/csrf') return new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 'csrf' }));
    upload = options; return new Response(null, { status: 204 });
  };
  const form = new FormData(); form.append('file', new Blob(['text']), 'test.txt');
  await api('/api/channels/test/documents', { method: 'POST', body: form });
  assert.equal(upload.headers['Content-Type'], undefined);
  assert.equal(upload.body, form);
});

test('business failures are not automatically retried', async () => {
  let calls = 0;
  globalThis.fetch = async path => { calls++; return path === '/api/auth/csrf'
    ? new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 'csrf' }))
    : new Response(JSON.stringify({ status: 403 }), { status: 403 }); };
  await assert.rejects(api('/api/messages/test', { method: 'DELETE' }), error => error instanceof ApiError && error.status === 403);
  assert.equal(calls, 2);
});

test('session expiry dispatches auth-required and a failed login does not', async () => {
  const events = []; globalThis.window = { dispatchEvent: event => events.push(event.type) };
  globalThis.fetch = async () => new Response('{}', { status: 401 });
  await assert.rejects(api('/api/auth/me'));
  await assert.rejects(api('/api/auth/me', { silent401: true }));
  assert.deepEqual(events, ['auth-required']);
});

test('user content is HTML-escaped before templates use it', () => {
  assert.equal(escape('<img src=x onerror="alert(1)">'), '&lt;img src=x onerror=&quot;alert(1)&quot;&gt;');
});
