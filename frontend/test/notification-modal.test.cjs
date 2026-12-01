const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-modal.js'), 'utf8');

class Node {
  constructor() { this.children = []; this.textContent = ''; this.handlers = {}; this.open = false; this.className = ''; }
  append(...values) { this.children.push(...values); }
  replaceChildren(...values) { this.children = values; }
  addEventListener(name, fn) { this.handlers[name] = fn; }
  showModal() { this.open = true; }
  close() { this.open = false; this.handlers.close?.(); }
  focus() { this.focused = true; }
  walk() { return this.children.flatMap((child) => [child, ...child.walk()]); }
}
const notification = (type, id = type) => ({ id, type, title: '<b>혜택</b>', dDay: type === 'CLOSING_SOON' ? 3 : 33,
  receivedAt: '2026-12-01T09:00:00+09:00', eligibilityStatus: 'ELIGIBLE' });
const entry = { userId: 'user-a', loginSessionId: 'session-a', loginJustCompleted: true };
function harness({ items = [], status = 'authenticated', provider = true, ready = true, profileCompleted = true,
  eligibilityUpdating = false, hasMore = false, error = null, otherModal = false, popup = null, storage = new Map() } = {}) {
  const dialog = new Node(); const title = new Node(); const description = new Node(); const summary = new Node();
  const events = {}; const opener = new Node();
  const state = { items, popup, initialized: true, loading: false, error, hasMore, nextCursor: null, unreadCount: items.length };
  let subscriber; let openCalls = 0; let loadCalls = 0;
  const store = { getState: () => state, hasProvider: () => provider, subscribe: (fn) => { subscriber = fn; },
    setProvider() {}, async load() { loadCalls++; subscriber(); } };
  const document = { activeElement: opener, createElement: () => new Node(), querySelector(selector) {
    return { '#notification-modal': dialog, '#notification-modal-title': title,
      '#notification-modal-description': description, '#notification-modal-summary': summary }[selector]
      || (selector === 'dialog[open]' && otherModal ? new Node() : null);
  } };
  const window = { BokdeongiNotifications: { store }, BokdeongiAuth: { getAuthenticationState: () => status },
    BokdeongiNotificationUI: { openPanel() { openCalls++; return true; } },
    addEventListener(name, fn) { events[name] = fn; } };
  const sessionStorage = { getItem: (key) => storage.get(key), setItem: (key, value) => storage.set(key, value) };
  vm.runInNewContext(source, { window, document, sessionStorage, Date, Number, Object, Set });
  const api = window.BokdeongiNotificationModal;
  api.updateHomeState({ ready, profileCompleted, eligibilityUpdating });
  return { api, dialog, title, description, summary, state, events, storage, opener,
    notify: () => subscriber(), get openCalls() { return openCalls; }, get loadCalls() { return loadCalls; } };
}
test('summarizes new, deadline, and mixed server popup counts', () => {
  for (const [types, expectedCards, heading] of [
    [['NEW_ELIGIBLE'], 1, '새로운 맞춤 혜택이 있어요!'],
    [['CLOSING_SOON'], 1, '마감이 가까운 혜택이 있어요!'],
    [['NEW_ELIGIBLE', 'CLOSING_SOON'], 2, '새로운 맞춤 혜택이 있어요!']
  ]) {
    const h = harness({ items: types.map(notification), popup: {
      newEligibleCount: types.filter((type) => type === 'NEW_ELIGIBLE').length,
      closingSoonCount: types.filter((type) => type === 'CLOSING_SOON').length
    } });
    assert.equal(h.api.setEntryContext(entry), true);
    assert.equal(h.dialog.open, true);
    assert.equal(h.summary.children.length, expectedCards);
    assert.equal(h.title.textContent, heading);
    assert.equal(h.summary.walk().find((node) => node.textContent === '<b>혜택</b>').textContent, '<b>혜택</b>');
    assert.equal(h.loadCalls, 0);
  }
});
test('requires verified entry, completed profile, ready eligibility, server counts, and no competing dialog', () => {
  for (const config of [{ popup: { newEligibleCount: 0, closingSoonCount: 0 } }, { provider: false }, { status: 'unauthenticated' },
    { profileCompleted: false }, { eligibilityUpdating: true }, { ready: false },
    { error: new Error('offline') }, { otherModal: true }, { popup: null }]) {
    const h = harness({ items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 }, ...config });
    h.api.setEntryContext(entry);
    assert.equal(h.dialog.open, false);
  }
  const h = harness({ items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 } });
  assert.equal(h.api.setEntryContext({ ...entry, loginJustCompleted: false }), false);
  assert.equal(h.dialog.open, false);
});
test('closing preserves unread state and session batch history prevents repeats', () => {
  const h = harness({ items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 } });
  h.api.setEntryContext(entry); h.api.close();
  assert.equal(h.state.unreadCount, 1);
  assert.equal(h.api.tryShow(), false);
  assert.equal(h.storage.size, 1);
  assert.equal(h.opener.focused, true);
});
test('view button opens header and authentication loss closes popup', () => {
  const h = harness({ items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 } });
  h.api.setEntryContext(entry);
  h.dialog.handlers.click({ target: { closest: (selector) => selector === '[data-notification-modal-view]' } });
  assert.equal(h.dialog.open, false); assert.equal(h.openCalls, 1); assert.equal(h.state.unreadCount, 1);
  h.api.setEntryContext({ ...entry, loginSessionId: 'session-b' });
  assert.equal(h.dialog.open, true);
  h.events['bokdeongi:auth-state-change']({ detail: { status: 'unauthenticated' } });
  assert.equal(h.dialog.open, false);
  assert.equal(h.api.tryShow(), false);
});
test('temporary authentication checking closes without repeating the same batch', () => {
  const h = harness({ items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 } });
  h.api.setEntryContext(entry);
  h.events['bokdeongi:auth-state-change']({ detail: { status: 'checking' } });
  assert.equal(h.dialog.open, false);
  h.events['bokdeongi:auth-state-change']({ detail: { status: 'authenticated' } });
  assert.equal(h.dialog.open, false);
});
test('server popup counts can exceed the capped list without inventing representatives', () => {
  const h = harness({ items: [], hasMore: true, popup: { newEligibleCount: 34, closingSoonCount: 2 } });
  assert.equal(h.api.setEntryContext({ userId: 'u', loginSessionId: 's', loginJustCompleted: true }), true);
  assert.equal(h.dialog.open, true);
  assert.equal(h.summary.children.length, 2);
  assert.equal(h.summary.walk().filter((item) => item.textContent === '34건').length, 1);
  assert.equal(h.summary.walk().filter((item) => item.textContent === '<b>혜택</b>').length, 0);
  const empty = harness({ items: [], popup: { newEligibleCount: 0, closingSoonCount: 0 } });
  empty.api.setEntryContext({ userId: 'u', loginSessionId: 's', loginJustCompleted: true });
  assert.equal(empty.dialog.open, false);
});

test('session history survives reload and is scoped to the verified user', () => {
  const storage = new Map();
  const options = { storage, items: [notification('NEW_ELIGIBLE')], popup: { newEligibleCount: 1, closingSoonCount: 0 } };
  const first = harness(options);
  first.api.setEntryContext(entry);
  assert.equal(first.dialog.open, true);
  const reload = harness(options);
  reload.api.setEntryContext(entry);
  assert.equal(reload.dialog.open, false);
  const otherUser = harness(options);
  otherUser.api.setEntryContext({ ...entry, userId: 'user-b' });
  assert.equal(otherUser.dialog.open, true);
});
