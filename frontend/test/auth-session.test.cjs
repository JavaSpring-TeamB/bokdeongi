const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'auth.js'), 'utf8');
const token = (name) => ({ accessToken: name, tokenType: 'Bearer', expiresIn: 1800 });
const reply = (status, body = null) => ({ ok: status >= 200 && status < 300, status, json: async () => body });

function environment({ locks = true, refresh = null, csrfStatus = 200, protectedFetch = null, sourceText = source } = {}) {
  let cookie = 'refresh-0';
  let saved = cookie;
  let sequence = 0;
  let refreshCalls = 0;
  let protectedCalls = 0;
  let tail = Promise.resolve();
  const lock = {
    request(_name, _options, callback) {
      const result = tail.then(callback);
      tail = result.catch(() => {});
      return result;
    }
  };
  const tabs = [];

  function makeTab() {
    const events = [];
    const listeners = new Map();
    const header = { children: [], replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); } };
    const document = {
      readyState: 'loading', body: {},
      createElement(tag) { return { tag, dataset: {}, children: [], append(...children) { this.children.push(...children); }, setAttribute() {} }; },
      querySelectorAll(selector) { return selector === '.auth-links, .mobile-auth-links' ? [header] : []; },
      addEventListener(name, callback) { listeners.set(name, callback); }
    };
    const window = {
      BOKDEONGI_AUTH_API_BASE_URL: 'https://api.test',
      dispatchEvent(event) { events.push(event.detail); }
    };
    const fetch = async (url, options = {}) => {
      if (url.endsWith('/api/auth/csrf')) return reply(csrfStatus, { headerName: 'X-XSRF-TOKEN', token: 'csrf' });
      if (url.endsWith('/api/auth/refresh')) {
        refreshCalls++;
        const submittedCookie = cookie;
        if (refresh) return refresh({ submittedCookie, options, reply });
        if (submittedCookie !== saved) return reply(401, { code: 'AUTH_004' });
        saved = cookie = `refresh-${++sequence}`;
        return reply(200, token(`access-${sequence}`));
      }
      if (url.endsWith('/api/me/profile')) return reply(200, { name: '테스트' });
      if (url.endsWith('/api/auth/logout')) return reply(204);
      protectedCalls++;
      if (protectedFetch) return protectedFetch({ url, options, calls: protectedCalls, reply });
      return reply(200, { ok: true });
    };
    vm.runInNewContext(sourceText, {
      window, document, navigator: locks ? { locks: lock } : {}, fetch,
      sessionStorage: { removeItem() {} }, URL, Headers, AbortController, setTimeout, clearTimeout,
      CustomEvent: class { constructor(_name, options) { this.detail = options.detail; } }
    });
    const tab = { auth: window.BokdeongiAuth, events, header, listeners };
    tabs.push(tab);
    return tab;
  }
  return { makeTab, get refreshCalls() { return refreshCalls; }, get protectedCalls() { return protectedCalls; } };
}

test('same-tab refresh calls share one request; two tabs serialize rotation and both recover', async () => {
  const env = environment();
  const first = env.makeTab();
  const second = env.makeTab();
  const [one, duplicate, two] = await Promise.all([
    first.auth.refreshAuthentication(), first.auth.refreshAuthentication(), second.auth.refreshAuthentication()
  ]);
  assert.deepEqual([one, duplicate, two], ['authenticated', 'authenticated', 'authenticated']);
  assert.equal(env.refreshCalls, 2);
  assert.equal(first.auth.getAuthenticationState(), 'authenticated');
  assert.equal(second.auth.getAuthenticationState(), 'authenticated');
});

test('an expiring access token refreshes before the protected API request', async () => {
  const env = environment();
  const tab = env.makeTab();
  tab.auth.completeLogin({ accessToken: 'expiring', tokenType: 'Bearer', expiresIn: 1 });
  assert.equal((await tab.auth.authenticatedFetch('/api/private')).status, 200);
  assert.equal(env.refreshCalls, 1);
  assert.equal(env.protectedCalls, 1);
});

test('concurrent 401 responses share refresh and retry each original request', async () => {
  const env = environment({ protectedFetch: ({ options, reply }) =>
    reply(options.headers.get('Authorization') === 'Bearer original' ? 401 : 200) });
  const tab = env.makeTab();
  tab.auth.completeLogin(token('original'));
  const responses = await Promise.all([
    tab.auth.authenticatedFetch('/api/first'), tab.auth.authenticatedFetch('/api/second')
  ]);
  assert.deepEqual(responses.map((response) => response.status), [200, 200]);
  assert.equal(env.refreshCalls, 1);
  assert.equal(env.protectedCalls, 4);
});

test('temporary refresh failures retain the known account but block protected requests until recovery', async () => {
  let status = 500;
  const env = environment({ refresh: ({ reply }) => status === 200 ? reply(200, token('recovered')) : reply(status) });
  const tab = env.makeTab();
  tab.auth.completeLogin(token('original'));
  assert.equal(await tab.auth.refreshAuthentication(), 'error');
  assert.equal(tab.auth.getAuthenticationState(), 'error');
  assert.equal(tab.events.at(-1).preserveNotificationHistory, true);
  assert.ok(tab.header.children.some((child) => child.textContent === '연결을 확인하지 못했어요.'));
  assert.ok(tab.header.children.some((child) => child.dataset?.authRetry === 'true'));
  await assert.rejects(tab.auth.authenticatedFetch('/api/private'), (error) => error.type === 'auth-unavailable');
  assert.equal(env.protectedCalls, 0);
  status = 200;
  assert.equal(await tab.auth.refreshAuthentication(), 'authenticated');
  assert.equal((await tab.auth.authenticatedFetch('/api/private')).status, 200);
});

test('CSRF 403 and gateway 502 remain temporary; confirmed refresh 401 clears the session', async () => {
  const csrfEnv = environment({ csrfStatus: 403 });
  const csrfTab = csrfEnv.makeTab();
  csrfTab.auth.completeLogin(token('original'));
  assert.equal(await csrfTab.auth.refreshAuthentication(), 'error');
  assert.equal(csrfEnv.refreshCalls, 0);
  for (const status of [403, 502]) {
    const env = environment({ refresh: ({ reply }) => reply(status) });
    const tab = env.makeTab();
    tab.auth.completeLogin(token('original'));
    assert.equal(await tab.auth.refreshAuthentication(), 'error');
  }
  const env = environment({ refresh: ({ reply }) => reply(401, { code: 'AUTH_004' }) });
  const tab = env.makeTab();
  tab.auth.completeLogin(token('original'));
  assert.equal(await tab.auth.refreshAuthentication(), 'unauthenticated');
  assert.ok(tab.header.children.some((child) => child.tag === 'a'));
});

test('unrelated protected 403 and 5xx responses do not change authentication', async () => {
  for (const status of [403, 500, 502]) {
    const env = environment({ protectedFetch: ({ reply }) => reply(status) });
    const tab = env.makeTab();
    tab.auth.completeLogin(token('original'));
    assert.equal((await tab.auth.authenticatedFetch('/api/private')).status, status);
    assert.equal(tab.auth.getAuthenticationState(), 'authenticated');
    assert.equal(env.refreshCalls, 0);
  }
});

test('a failed lock holder releases the next tab and an unsupported browser retains same-tab protection', async () => {
  let first = true;
  const env = environment({ refresh: ({ reply }) => {
    if (first) { first = false; throw new Error('offline'); }
    return reply(200, token('recovered'));
  } });
  const one = env.makeTab();
  const two = env.makeTab();
  assert.deepEqual(await Promise.all([one.auth.refreshAuthentication(), two.auth.refreshAuthentication()]),
    ['error', 'authenticated']);
  const fallback = environment({ locks: false });
  const tab = fallback.makeTab();
  assert.deepEqual(await Promise.all([tab.auth.refreshAuthentication(), tab.auth.refreshAuthentication()]),
    ['authenticated', 'authenticated']);
  assert.equal(fallback.refreshCalls, 1);
});

test('a timed-out refresh stops waiting and can recover on retry', async () => {
  let stalled = true;
  const env = environment({ locks: false,
    sourceText: source.replace('controller.abort(), 12000', 'controller.abort(), 10'),
    refresh: ({ options, reply }) => stalled
      ? new Promise((_resolve, reject) => options.signal.addEventListener('abort', () => reject(new Error('aborted')), { once: true }))
      : reply(200, token('recovered'))
  });
  const tab = env.makeTab();
  tab.auth.completeLogin(token('original'));
  assert.equal(await tab.auth.refreshAuthentication(), 'error');
  stalled = false;
  assert.equal(await tab.auth.refreshAuthentication(), 'authenticated');
});

test('a late refresh response cannot restore a logged-out or replaced account', async () => {
  for (const change of ['logout', 'account']) {
    let resolveRefresh;
    const env = environment({ refresh: () => new Promise((resolve) => { resolveRefresh = resolve; }) });
    const tab = env.makeTab();
    tab.auth.completeLogin(token('first-account'));
    const pending = tab.auth.refreshAuthentication();
    while (!resolveRefresh) await new Promise(setImmediate);
    if (change === 'logout') tab.auth.clearAuthentication();
    else tab.auth.completeLogin(token('second-account'));
    resolveRefresh(reply(200, token('stale')));
    await pending;
    assert.equal(tab.auth.getAuthenticationState(), change === 'logout' ? 'unauthenticated' : 'authenticated');
  }
});
