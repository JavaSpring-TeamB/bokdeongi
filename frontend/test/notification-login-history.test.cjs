const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const authSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'auth.js'), 'utf8');
const loginSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'login.js'), 'utf8');
const homeSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'home.js'), 'utf8');
const shownKey = 'bokdeongi-notification-modal-shown';
const validToken = { accessToken: 'test-access-token', tokenType: 'Bearer', expiresIn: 1800 };

function authHarness({ token = validToken, account = null } = {}) {
  const storage = new Map([[shownKey, 'shown'], ['unrelated', 'keep']]);
  const accountKey = 'bokdeongi-notification-account';
  if (account !== null) storage.set(accountKey, account);
  const events = [];
  const handlers = new Map();
  let reloads = 0;
  const window = { BOKDEONGI_AUTH_API_BASE_URL: 'https://api.example.test',
    addEventListener(type, listener) { handlers.set(type, listener); },
    dispatchEvent(event) { events.push(event.detail); }, location: { assign() {}, reload() { reloads++; } } };
  const document = { body: null, readyState: 'loading', addEventListener() {} };
  const sessionStorage = { getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value),
    removeItem: (key) => storage.delete(key) };
  const fetch = async (url) => {
    if (url.endsWith('/api/auth/csrf')) return { ok: true, json: async () => ({ headerName: 'X-CSRF', token: 'test-csrf' }) };
    if (url.endsWith('/api/auth/refresh')) return { ok: true, json: async () => token };
    if (url.endsWith('/api/me/profile')) return { ok: true, json: async () => ({ name: '테스트' }) };
    if (url.endsWith('/api/auth/logout')) return { status: 204 };
    throw new Error(`Unexpected URL: ${url}`);
  };
  class CustomEvent { constructor(name, options) { this.name = name; this.detail = options.detail; } }
  vm.runInNewContext(authSource, { window, document, sessionStorage, fetch, URL, Headers, CustomEvent, Date, Promise, atob });
  return { auth: window.BokdeongiAuth, storage, events, accountKey,
    restore() { handlers.get('pageshow')({ persisted: true, stopImmediatePropagation() {} }); return reloads; } };
}

test('account switches on cookie restoration clear history and stale back-navigation reloads', async () => {
  const token = { ...validToken, accessToken: `header.${Buffer.from('{"sub":"2"}').toString('base64url')}.signature` };
  const h = authHarness({ token, account: '1' });
  await h.auth.refreshAuthentication();
  assert.equal(h.storage.get(h.accountKey), '2');
  assert.equal(h.storage.has(shownKey), false);
  assert.equal(h.events.at(-1).accountChanged, true);
  assert.equal(h.restore(), 0);
  h.storage.set(h.accountKey, '3');
  assert.equal(h.restore(), 1);
});

test('email login success clears only popup history; restoration and token refresh preserve it', async () => {
  const h = authHarness();
  assert.equal(await h.auth.refreshAuthentication(), 'authenticated');
  assert.equal(h.storage.get(shownKey), 'shown');
  assert.equal(h.events.at(-1).accountChanged, false);
  assert.equal(await h.auth.refreshAuthentication(), 'authenticated');
  assert.equal(h.storage.get(shownKey), 'shown');
  assert.equal(h.auth.completeLogin(validToken), true);
  assert.equal(h.storage.has(shownKey), false);
  assert.equal(h.storage.get('unrelated'), 'keep');
  assert.equal(h.events.at(-1).accountChanged, true);
});

test('failed login and a discarded token can preserve history; logout and auth loss still clear it', async () => {
  const h = authHarness();
  assert.equal(h.auth.completeLogin({ accessToken: '' }), false);
  assert.equal(h.storage.get(shownKey), 'shown');
  h.auth.clearAuthentication(true);
  assert.equal(h.storage.get(shownKey), 'shown');
  assert.equal(h.events.at(-1).preserveNotificationHistory, true);
  h.auth.completeLogin(validToken);
  h.storage.set(shownKey, 'shown');
  assert.equal(await h.auth.logout(), true);
  assert.equal(h.storage.has(shownKey), false);
  h.storage.set(shownKey, 'shown');
  h.auth.clearAuthentication();
  assert.equal(h.storage.has(shownKey), false);
});

function loginHarness({ loginResponse, kakaoCancelled = false }) {
  const storage = new Map([[shownKey, 'shown']]);
  const handlers = new Map();
  const elements = new Map();
  const element = (name) => {
    if (!elements.has(name)) elements.set(name, {
      value: name === '#login-email' ? 'user@example.test' : name === '#login-password' ? 'password' : '',
      validity: { valid: true }, disabled: false, textContent: '',
      addEventListener(type, handler) { handlers.set(`${name}:${type}`, handler); },
      focus() {}, setAttribute() {}, querySelector() { return null; }
    });
    return elements.get(name);
  };
  const document = { querySelector: element,
    addEventListener(type, handler) { handlers.set(`document:${type}`, handler); } };
  const navigations = [];
  const authCalls = [];
  const auth = {
    clearAuthentication(preserve) { authCalls.push(['clear', preserve]); if (!preserve) storage.delete(shownKey); },
    completeLogin(payload) { authCalls.push(['complete', payload]); storage.delete(shownKey); return true; },
    getApiUrl: (requestPath) => `https://api.example.test${requestPath}`,
    getCsrfToken: async () => ({ headerName: 'X-CSRF', token: 'test-csrf' })
  };
  const window = { BokdeongiAuth: auth, location: { assign(url) {
    if (kakaoCancelled) throw new Error('cancelled');
    navigations.push(url);
  } } };
  const sessionStorage = { getItem: (key) => storage.get(key) ?? null,
    removeItem: (key) => storage.delete(key) };
  const fetch = async () => loginResponse;
  vm.runInNewContext(loginSource, { window, document, sessionStorage, fetch, Date, Promise });
  handlers.get('document:DOMContentLoaded')();
  return { storage, handlers, authCalls, navigations };
}

test('email submit clears auth tokens without erasing popup history on failure', async () => {
  const h = loginHarness({ loginResponse: { ok: false, status: 401, json: async () => ({}) } });
  await h.handlers.get('#login-form:submit')({ preventDefault() {} });
  assert.equal(h.storage.get(shownKey), 'shown');
  assert.deepEqual(h.authCalls, [['clear', true], ['clear', true]]);
  assert.deepEqual(h.navigations, []);
});

test('email submit clears popup history only after login succeeds', async () => {
  const h = loginHarness({ loginResponse: { ok: true, status: 200, json: async () => validToken } });
  await h.handlers.get('#login-form:submit')({ preventDefault() {} });
  assert.equal(h.storage.has(shownKey), false);
  assert.equal(h.authCalls[0][1], true);
  assert.equal(h.authCalls[1][0], 'complete');
  assert.deepEqual(h.navigations, ['index.html']);
});

test('starting or cancelling Kakao login leaves popup history intact', () => {
  const h = loginHarness({ kakaoCancelled: true });
  h.handlers.get('document:click')({ target: { closest: (selector) => selector === '[data-kakao-login]' } });
  assert.equal(h.storage.get(shownKey), 'shown');
  assert.deepEqual(h.authCalls, []);
});

test('Kakao failure redirect shows a notice without clearing popup history', () => {
  const storage = new Map([[shownKey, 'shown']]);
  const toast = { hidden: true, textContent: '' };
  let historyUpdates = 0;
  const window = { location: { search: '?login=failed', pathname: '/index.html', hash: '',
    protocol: 'http:', hostname: 'localhost' }, history: { replaceState() { historyUpdates++; } },
    addEventListener() {}, clearTimeout() {}, setTimeout() {} };
  const document = { documentElement: { dataset: {} }, title: '복덩이',
    querySelector: (selector) => selector === '#toast' ? toast : null, addEventListener() {} };
  const sessionStorage = { removeItem: (key) => storage.delete(key) };
  const context = { window, document, sessionStorage, URLSearchParams, Intl, Date, Number, Object, Set };
  vm.createContext(context);
  vm.runInContext(`${homeSource}\n;globalThis.showOAuthResultNoticeForTest = showOAuthResultNotice;`, context);
  context.showOAuthResultNoticeForTest();
  assert.equal(toast.hidden, false);
  assert.equal(historyUpdates, 1);
  assert.equal(storage.get(shownKey), 'shown');
});
