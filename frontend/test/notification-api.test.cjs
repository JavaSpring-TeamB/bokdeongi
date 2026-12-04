const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const dataSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-data.js'), 'utf8');
const apiSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-api.js'), 'utf8');
function harness(items = [], count = items.filter((item) => !item.read).length, popup = { newEligibleCount: count, closingSoonCount: 0 }) {
  let current = { unreadCount: count, popup, items };
  const calls = [];
  const auth = { getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'csrf-test' }),
    async authenticatedFetch(path, options) {
      calls.push({ path, options });
      if (path === '/api/notifications') return { ok: true, json: async () => current };
      if (path === '/api/notifications/read') {
        const ids = options.body ? JSON.parse(options.body).benefitIds : null;
        current = { ...current, items: current.items.map((item) => ids === null || ids.includes(item.benefitId) ? { ...item, read: true } : item) };
        current.unreadCount = current.items.filter((item) => !item.read).length;
        current.popup = { newEligibleCount: 0, closingSoonCount: 0 };
        return { ok: true, json: async () => ({ updated: 1 }) };
      }
      throw new Error('Unexpected path');
    } };
  const window = { addEventListener() {}, BokdeongiAuth: { getAuthenticationState: () => 'checking' } };
  vm.runInNewContext(dataSource, { window, Date, Promise, Map, Set, Object, Number, String, Error });
  vm.runInNewContext(apiSource, { window, Date, Promise, Map, Set, Object, Number, String, Error });
  const store = window.BokdeongiNotifications.createStore();
  store.setProvider(window.BokdeongiNotificationApi.createProvider(auth, store));
  store.setAuthStatus('authenticated');
  return { store, calls, auth, setResponse(value) { current = value; } };
}
const item = (id, type = 'NEW_ELIGIBLE', read = false, occurredAt = '2026-12-01T09:00:00') => ({
  id: `${type}-${id}`, type, benefitId: id, title: `혜택 ${id}`, applyEnd: '2026-12-04', dDay: 3, read, occurredAt
});
test('uses one GET for list, count and popup, preserving server order and read flags', async () => {
  const h = harness([item(7), item(9, 'CLOSING_SOON', false, null), item(8, 'NEW_ELIGIBLE', true)], 42,
    { newEligibleCount: 20, closingSoonCount: 22 });
  await h.store.load();
  const state = h.store.getState();
  assert.equal(h.calls.filter((call) => call.path === '/api/notifications').length, 1);
  assert.equal(state.unreadCount, 42);
  assert.equal(state.popup.newEligibleCount, 20);
  assert.equal(state.items[0].id, 'NEW_ELIGIBLE-7');
  assert.equal(state.items[1].type, 'CLOSING_SOON');
  assert.equal(state.items[1].receivedAt, null);
  assert.equal(state.items[2].read, true);
  assert.equal(state.items[2].readAt, null);
});

test('preserves the server offset and microseconds for popup identity', async () => {
  const occurredAt = '2026-12-01T09:00:00.114895+09:00';
  const h = harness([item(7, 'NEW_ELIGIBLE', false, occurredAt)]);
  await h.store.load();
  assert.equal(h.store.getState().items[0].receivedAt, occurredAt);
});
test('individual read sends benefitIds, all read has no body, then both refresh from server', async () => {
  const h = harness([item(7), item(9, 'CLOSING_SOON')]);
  await h.store.load();
  assert.equal(await h.store.markRead('NEW_ELIGIBLE-7'), true);
  const first = h.calls.find((call) => call.path === '/api/notifications/read');
  assert.equal(first.options.body, '{"benefitIds":[7]}');
  assert.equal(first.options.headers['X-XSRF-TOKEN'], 'csrf-test');
  assert.equal(h.store.getState().unreadCount, 1);
  assert.equal(await h.store.markAllRead(), true);
  const reads = h.calls.filter((call) => call.path === '/api/notifications/read');
  assert.equal(reads[1].options.body, undefined);
  assert.equal(h.store.getState().unreadCount, 0);
  assert.equal(h.store.getState().items.length, 2);
});
test('rejects failed reads and stale results after logout', async () => {
  const h = harness([item(7)]);
  await h.store.load();
  h.auth.authenticatedFetch = async (path) => path === '/api/notifications/read'
    ? { ok: false, status: 403 } : { ok: true, json: async () => ({ unreadCount: 1, popup: { newEligibleCount: 1, closingSoonCount: 0 }, items: [item(7)] }) };
  assert.equal(await h.store.markRead('NEW_ELIGIBLE-7'), false);
  assert.equal(h.store.getState().unreadCount, 1);
  h.store.setAuthStatus('unauthenticated');
  assert.equal(h.store.getState().items.length, 0);
});
test('keeps UI IDs separate from benefit IDs when two types share a benefit', async () => {
  const h = harness([item(7, 'NEW_ELIGIBLE'), item(7, 'CLOSING_SOON')]);
  await h.store.load();
  assert.equal(h.store.getState().items.length, 2);
  assert.equal(await h.store.markRead('CLOSING_SOON-7'), true);
  const readCall = h.calls.find((call) => call.path === '/api/notifications/read');
  assert.equal(readCall.options.body, '{"benefitIds":[7]}');
  assert.ok(h.store.getState().items.every((entry) => entry.read));
});
