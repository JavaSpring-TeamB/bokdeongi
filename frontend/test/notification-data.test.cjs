const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const dataSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-data.js'), 'utf8');
const mockSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-mock.js'), 'utf8');
function harness({ host = 'localhost', enabled = true } = {}) {
  const window = { location: { protocol: 'http:', hostname: host }, addEventListener() {} };
  const document = { documentElement: { dataset: { enableNotificationMock: String(enabled) } } };
  const context = { window, document, setTimeout, Date, Promise, Map, Set, Object, Number, String, Error };
  vm.createContext(context);
  vm.runInContext(dataSource, context);
  vm.runInContext(mockSource, context);
  return { data: window.BokdeongiNotifications, mock: window.BokdeongiNotificationMock };
}
const sample = { id: 'n-1', benefitId: 17, title: '혜택', type: 'NEW_ELIGIBLE', message: '안내',
  receivedAt: '2026-12-01T09:00:00+09:00', readAt: null, applyEnd: '2026-12-04', dDay: 3,
  eligibilityStatus: 'ELIGIBLE', destination: { kind: 'BENEFIT_DETAIL' } };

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

test('mock requires explicit local activation', () => {
  assert.throws(() => harness({ enabled: false }).mock.createMockProvider());
  assert.throws(() => harness({ host: 'example.com' }).mock.createMockProvider());
});
