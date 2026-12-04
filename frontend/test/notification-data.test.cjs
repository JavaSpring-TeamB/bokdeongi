const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const dataSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-data.js'), 'utf8');
const mockSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-mock.js'), 'utf8');
function harness({ host = 'localhost', enabled = true } = {}) {
  const timers = new Map();
  const storage = new Map();
  let timerId = 0;
  const window = { location: { protocol: 'http:', hostname: host }, addEventListener() {},
    setTimeout(callback) { const id = ++timerId; timers.set(id, callback); return id; },
    clearTimeout(id) { timers.delete(id); } };
  const sessionStorage = { getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value), removeItem: (key) => storage.delete(key) };
  const document = { documentElement: { dataset: { enableNotificationMock: String(enabled) } } };
  const context = { window, document, sessionStorage, setTimeout, Date, Promise, Map, Set, Object, Number, String, Error };
  vm.createContext(context);
  vm.runInContext(dataSource, context);
  vm.runInContext(mockSource, context);
  return { data: window.BokdeongiNotifications, mock: window.BokdeongiNotificationMock, timers,
    runTimer() { const [id, callback] = timers.entries().next().value; timers.delete(id); callback(); } };
}
const sample = { id: 'n-1', benefitId: 17, title: '혜택', type: 'NEW_ELIGIBLE', message: '안내',
  receivedAt: '2026-12-01T09:00:00+09:00', readAt: null, applyEnd: '2026-12-04', dDay: 3,
  eligibilityStatus: 'ELIGIBLE', destination: { kind: 'BENEFIT_DETAIL' } };

const pause = () => new Promise(setImmediate);
const page = (items, count = items.length) => ({
  items, unreadCount: count, popup: { newEligibleCount: count, closingSoonCount: 0 }
});

test('a saved profile waits for eligibility, coalesces rapid saves, then refreshes notifications once', async () => {
  const h = harness();
  const requests = [];
  let finishFirstCheck;
  const store = h.data.createStore({
    markRead() {}, markAllRead() {},
    isEligibilityUpdating() {
      requests.push('status');
      return requests.length === 1 ? new Promise((resolve) => { finishFirstCheck = resolve; }) : false;
    },
    async getSnapshot() { requests.push('notifications'); return page([sample]); }
  });
  store.setAuthStatus('authenticated');
  store.refreshAfterProfileSave();
  store.refreshAfterProfileSave();
  assert.deepEqual(requests, ['status']);
  finishFirstCheck(false);
  await pause();
  assert.equal(h.timers.size, 1);
  assert.equal(store.getState().unreadCount, 0);
  h.runTimer();
  await pause();
  assert.deepEqual(requests, ['status', 'status', 'notifications']);
  assert.equal(store.getState().unreadCount, 1);
  assert.equal(h.timers.size, 0);
});

test('profile status polling is bounded and logout cancels a pending check', async () => {
  const h = harness();
  let checks = 0;
  const store = h.data.createStore({
    markRead() {}, markAllRead() {},
    async isEligibilityUpdating() { checks++; return true; },
    async getSnapshot() { assert.fail('No notification request while eligibility is updating'); }
  });
  store.setAuthStatus('authenticated');
  store.refreshAfterProfileSave();
  await pause();
  for (let i = 0; i < 10; i++) {
    assert.equal(h.timers.size, 1);
    h.runTimer();
    await pause();
  }
  assert.equal(checks, 11);
  assert.equal(h.timers.size, 0);
  store.refreshAfterProfileSave();
  await pause();
  store.setAuthStatus('unauthenticated');
  assert.equal(h.timers.size, 0);
  assert.equal(checks, 12);
});

test('only a complete current snapshot can forget a shown item so an unread return can show again', async () => {
  const { data } = harness();
  const key = data.popupItemKey(sample);
  data.writePopupHistory({ NEW_ELIGIBLE: { keys: [key], count: 1 } });
  let response = page([]);
  const store = data.createStore({ markRead() {}, markAllRead() {}, async getSnapshot() { return response; } });
  store.setAuthStatus('authenticated');
  await store.load();
  assert.equal(data.readPopupHistory().NEW_ELIGIBLE.keys.includes(key), true);
  response = page([], 31);
  await store.refreshAfterEligibility();
  assert.equal(data.readPopupHistory().NEW_ELIGIBLE.keys.includes(key), true);
  response = page([{ ...sample, read: true }], 0);
  await store.refreshAfterEligibility();
  assert.equal(data.readPopupHistory().NEW_ELIGIBLE.keys.includes(key), false);
  response = page([sample]);
  await store.refreshAfterEligibility();
  assert.equal(store.getState().items[0].read, false);
  assert.equal(data.readPopupHistory().NEW_ELIGIBLE.keys.includes(key), false);
});

test('normalizes valid types and nullable fields without inventing deadlines', () => {
  const { data } = harness();
  assert.equal(data.normalizeNotification(sample).destination.benefitId, 17);
  assert.equal(data.normalizeNotification({ ...sample, type: 'DEADLINE_SOON', applyEnd: null, dDay: 3, benefitId: null }).dDay, null);
  assert.equal(data.normalizeNotification({ ...sample, applyEnd: '2026-02-30', dDay: 3 }).applyEnd, null);
  assert.equal(data.normalizeNotification({ ...sample, dDay: '3' }).dDay, null);
  assert.equal(data.normalizeNotification({ ...sample, readAt: 'bad' }), null);
  assert.equal(data.normalizeNotification({ ...sample, receivedAt: '2026-02-30T09:00:00+09:00' }), null);
  assert.equal(data.normalizeNotification({ ...sample, title: '' }), null);
  assert.equal(data.normalizeNotification({ ...sample, type: 'UNKNOWN' }), null);
  assert.equal(data.normalizeNotification({ ...sample, eligibilityStatus: 'CONDITIONAL' }), null);
});

test('mock lists two unread items and supports individual and all read', async () => {
  const { data, mock } = harness();
  const store = data.createStore(mock.createMockProvider());
  store.setAuthStatus('authenticated');
  await store.load();
  assert.equal(store.getState().items.length, 2);
  assert.equal(store.getState().unreadCount, 2);
  assert.equal(await store.markRead('mock-001'), true);
  assert.equal(store.getState().unreadCount, 1);
  assert.equal(await store.markAllRead(), true);
  assert.equal(store.getState().unreadCount, 0);
  assert.ok(store.getState().items.every((item) => item.readAt));
});

test('empty, failure, retry, and read failure preserve server state', async () => {
  const { data, mock } = harness();
  const empty = data.createStore(mock.createMockProvider({ empty: true }));
  empty.setAuthStatus('authenticated');
  await empty.load();
  assert.equal(empty.getState().items.length, 0);
  const failing = data.createStore(mock.createMockProvider({ failList: true }));
  failing.setAuthStatus('authenticated');
  await failing.load();
  assert.ok(failing.getState().error);
  failing.setProvider(mock.createMockProvider());
  await failing.load();
  assert.equal(failing.getState().items.length, 2);
  failing.setProvider(mock.createMockProvider({ failRead: true }));
  await failing.load();
  assert.equal(await failing.markRead('mock-001'), false);
  assert.equal(failing.getState().unreadCount, 2);
});

test('a failed refresh clears the previous popup counts', async () => {
  const { data } = harness();
  let fail = false;
  const store = data.createStore({
    getSnapshot() {
      if (fail) return Promise.reject(new Error('offline'));
      return Promise.resolve({ items: [sample], unreadCount: 1,
        popup: { newEligibleCount: 1, closingSoonCount: 0 } });
    }, markRead() {}, markAllRead() {}
  });
  store.setAuthStatus('authenticated');
  await store.load();
  assert.equal(store.getState().popup.newEligibleCount, 1);
  fail = true;
  await store.load();
  assert.ok(store.getState().error);
  assert.equal(store.getState().popup, null);
});

test('subscription, duplicate reads, and stale results after logout', async () => {
  const { data, mock } = harness();
  const store = data.createStore(mock.createMockProvider({ delay: 5 }));
  let calls = 0;
  const unsubscribe = store.subscribe(() => { calls += 1; });
  store.setAuthStatus('authenticated');
  await store.load();
  const first = store.markRead('mock-001');
  assert.equal(await store.markRead('mock-001'), false);
  await first;
  assert.ok(calls > 0);
  unsubscribe();
  const before = calls;
  const pending = store.load();
  store.setAuthStatus('unauthenticated');
  await pending;
  assert.equal(store.getState().items.length, 0);
  assert.equal(calls, before);
});

test('account change resets the snapshot and discards the previous account response', async () => {
  let finishOld;
  let requests = 0;
  const provider = { getSnapshot() {
    requests += 1;
    if (requests === 1) return new Promise((resolve) => { finishOld = resolve; });
    return Promise.resolve({ items: [], unreadCount: 0, popup: { newEligibleCount: 0, closingSoonCount: 0 } });
  }, markRead() {}, markAllRead() {} };
  const { data } = harness();
  const store = data.createStore(provider);
  store.setAuthStatus('authenticated');
  const oldLoad = store.load();
  store.setAuthStatus('authenticated', true);
  assert.equal(store.getState().initialized, false);
  const newLoad = store.load();
  finishOld({ items: [sample], unreadCount: 1, popup: { newEligibleCount: 1, closingSoonCount: 0 } });
  await Promise.all([oldLoad, newLoad]);
  assert.equal(requests, 2);
  assert.equal(store.getState().items.length, 0);
  assert.equal(store.getState().popup.newEligibleCount, 0);
});

test('mock requires explicit local activation', () => {
  assert.throws(() => harness({ enabled: false }).mock.createMockProvider());
  assert.throws(() => harness({ host: 'example.com' }).mock.createMockProvider());
});
