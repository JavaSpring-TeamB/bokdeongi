const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-modal.js'), 'utf8');
const dataSource = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-data.js'), 'utf8');
const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
const css = fs.readFileSync(path.join(__dirname, '..', 'css', 'notification.css'), 'utf8');
const shownKey = 'bokdeongi-notification-modal-shown';

class Node {
  constructor() { this.children = []; this.textContent = ''; this.handlers = new Map(); this.open = false; this.className = ''; }
  append(...values) { this.children.push(...values); }
  replaceChildren(...values) { this.children = values; }
  addEventListener(name, fn) {
    if (!this.handlers.has(name)) this.handlers.set(name, new Set());
    this.handlers.get(name).add(fn);
  }
  removeEventListener(name, fn) { this.handlers.get(name)?.delete(fn); }
  emit(name, event = {}) { for (const fn of [...(this.handlers.get(name) || [])]) fn(event); }
  showModal() { this.open = true; this.openCount = (this.openCount || 0) + 1; }
  close() { this.open = false; this.emit('close'); }
  focus() { this.focused = true; }
  walk() { return this.children.flatMap((child) => [child, ...child.walk()]); }
}
const notification = (type, id = type) => ({ id, type, title: '<b>혜택</b>', dDay: type === 'CLOSING_SOON' ? 3 : 33,
  receivedAt: '2026-12-01T09:00:00+09:00', eligibilityStatus: 'ELIGIBLE' });
const popup = (newEligibleCount, closingSoonCount) => ({ newEligibleCount, closingSoonCount });

function harness({ storage = new Map(), provider = true, otherDialogs = [], initialized = false,
  loading = false, error = null, items = [], counts = null } = {}) {
  const dialog = new Node(); const title = new Node(); const description = new Node(); const summary = new Node();
  const opener = new Node(); const events = new Map();
  const state = { items, popup: counts, initialized, loading, error, unreadCount: items.length };
  let subscriber; let openCalls = 0; let loadCalls = 0;
  const store = { getState: () => state, hasProvider: () => provider, subscribe(fn) { subscriber = fn; },
    setProvider() {}, async load() { loadCalls++; subscriber(); } };
  const document = { activeElement: opener, createElement: () => new Node(), querySelector(selector) {
    return { '#notification-modal': dialog, '#notification-modal-title': title,
      '#notification-modal-description': description, '#notification-modal-summary': summary }[selector] || null;
  }, querySelectorAll(selector) { return selector === 'dialog[open]' ? [dialog, ...otherDialogs].filter((node) => node.open) : []; } };
  const window = { BokdeongiNotificationUI: { openPanel() { openCalls++; return true; } },
    addEventListener(name, fn) { events.set(name, [...(events.get(name) ?? []), fn]); } };
  const sessionStorage = { getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value), removeItem: (key) => storage.delete(key) };
  const context = vm.createContext({ window, document, sessionStorage, Number, Object, Map, queueMicrotask });
  vm.runInContext(dataSource, context);
  window.BokdeongiNotifications = { ...window.BokdeongiNotifications, store };
  vm.runInContext(source, context);
  return { api: window.BokdeongiNotificationModal, dialog, title, description, summary, state, storage, opener, otherDialogs,
    succeed(counts, nextItems = items) { Object.assign(state, { popup: counts, items: nextItems, unreadCount: nextItems.length,
      initialized: true, loading: false, error: null }); subscriber(); },
    fail() { Object.assign(state, { initialized: true, loading: false, error: new Error('offline') }); subscriber(); },
    auth(status, accountChanged = false, preserveNotificationHistory = false) {
      if (status === 'unauthenticated' || status === 'error' || accountChanged) Object.assign(state, { initialized: false, popup: null, items: [] });
      events.get('bokdeongi:auth-state-change').forEach((fn) => fn({ detail: { status, accountChanged, preserveNotificationHistory } }));
    },
    pagehide() { events.get('pagehide').forEach((fn) => fn()); },
    get openCalls() { return openCalls; }, get loadCalls() { return loadCalls; } };
}

test('server counts alone show new, closing soon, and mixed benefits', () => {
  for (const [counts, expectedCards, heading] of [
    [popup(1, 0), 1, '새로운 맞춤 혜택이 있어요!'],
    [popup(0, 1), 1, '마감이 가까운 혜택이 있어요!'],
    [popup(1, 1), 2, '새로운 맞춤 혜택이 있어요!']
  ]) {
    const h = harness();
    h.succeed(counts, [notification('NEW_ELIGIBLE'), notification('CLOSING_SOON')]);
    assert.equal(h.dialog.open, true);
    assert.equal(h.summary.children.length, expectedCards);
    assert.equal(h.title.textContent, heading);
    assert.equal(h.summary.walk().find((node) => node.textContent === '<b>혜택</b>').textContent, '<b>혜택</b>');
    assert.equal(h.loadCalls, 0);
    assert.ok(h.storage.has(shownKey));
  }
});

test('loading, failed, missing provider, zero and invalid server counts never show', () => {
  for (const config of [
    { counts: popup(1, 0) }, { initialized: true, loading: true, counts: popup(1, 0) },
    { initialized: true, error: new Error('offline'), counts: popup(1, 0) },
    { initialized: true, provider: false, counts: popup(1, 0) },
    ...[popup(0, 0), null, {}, popup(-1, 0), popup(1.5, 0), popup('1', 0), popup(1, NaN)]
      .map((counts) => ({ initialized: true, counts }))
  ]) {
    const h = harness(config);
    assert.equal(h.dialog.open, false);
    assert.equal(h.storage.size, 0);
  }
  const h = harness();
  h.succeed(popup(1, 0));
  assert.equal(h.dialog.open, true); // No login-entry, profile, or eligibility signal is supplied.
  const failed = harness();
  failed.succeed(popup(1, 0)); failed.dialog.close(); failed.fail();
  assert.equal(failed.api.tryShow(), false);
});

test('server popup counts may exceed the list and do not depend on unreadCount', () => {
  const h = harness();
  h.state.unreadCount = 0;
  h.succeed(popup(34, 2), []);
  assert.equal(h.dialog.open, true);
  assert.equal(h.summary.children.length, 2);
  assert.equal(h.summary.walk().filter((node) => node.textContent === '34건').length, 1);
  assert.equal(h.summary.walk().filter((node) => node.textContent === '<b>혜택</b>').length, 0);
});

test('closing does not read notifications; reload, revisit and token refresh do not repeat', () => {
  const storage = new Map();
  const first = harness({ storage });
  first.succeed(popup(1, 0), [notification('NEW_ELIGIBLE')]);
  first.api.close();
  assert.equal(first.state.unreadCount, 1);
  assert.equal(first.api.tryShow(), false);
  assert.equal(first.opener.focused, true);
  const reload = harness({ storage }); reload.succeed(popup(1, 0));
  const revisit = harness({ storage }); revisit.succeed(popup(1, 0));
  assert.equal(reload.dialog.open, false);
  assert.equal(revisit.dialog.open, false);
  first.auth('checking'); first.auth('authenticated');
  assert.equal(first.dialog.open, false);
});

test('a new item in the same session opens again even when a shown item remains and counts stay the same', () => {
  const storage = new Map();
  const pregnancy = notification('NEW_ELIGIBLE', 'pregnancy');
  const family = notification('NEW_ELIGIBLE', 'family');
  const disability = notification('NEW_ELIGIBLE', 'disability');
  const h = harness({ storage });
  h.succeed(popup(2, 0), [pregnancy, family]);
  h.api.close();
  h.succeed(popup(2, 0), [disability, family]);
  assert.equal(h.dialog.openCount, 2);
  h.api.close();
  h.succeed(popup(2, 0), [family, disability]);
  assert.equal(h.dialog.open, false);
  const reload = harness({ storage });
  reload.succeed(popup(2, 0), [family, disability]);
  assert.equal(reload.dialog.open, false);
});

test('an unread arrival while a popup is open is shown after the current popup closes', async () => {
  const h = harness();
  h.succeed(popup(1, 0), [notification('NEW_ELIGIBLE', 'first')]);
  h.succeed(popup(1, 0), [notification('NEW_ELIGIBLE', 'second')]);
  assert.equal(h.dialog.openCount, 1);
  h.api.close();
  await Promise.resolve();
  assert.equal(h.dialog.openCount, 2);
});

test('logout clears history and data; a new login uses the new server counts', () => {
  const h = harness(); h.succeed(popup(1, 0));
  h.auth('unauthenticated');
  assert.equal(h.dialog.open, false);
  assert.equal(h.storage.has(shownKey), false);
  assert.equal(h.state.popup, null);
  h.auth('authenticated'); h.succeed(popup(0, 0));
  assert.equal(h.dialog.open, false);
  h.succeed(popup(0, 1));
  assert.equal(h.dialog.open, true);
  h.auth('authenticated', true);
  assert.equal(h.dialog.open, false);
  assert.equal(h.storage.has(shownKey), false);
  h.succeed(popup(1, 0));
  assert.equal(h.dialog.open, true);
});

test('a login attempt closes the popup while preserving history until success', () => {
  const h = harness(); h.succeed(popup(1, 0));
  h.auth('unauthenticated', false, true);
  assert.equal(h.dialog.open, false);
  assert.ok(h.storage.has(shownKey));
  h.auth('authenticated'); h.succeed(popup(1, 0));
  assert.equal(h.dialog.open, false);
  h.auth('authenticated', true); h.succeed(popup(1, 0));
  assert.equal(h.dialog.open, true);
});

test('another dialog defers display without recording history, then resumes after close', async () => {
  const other = new Node(); other.showModal();
  const h = harness({ otherDialogs: [other] }); h.succeed(popup(1, 0));
  assert.equal(h.dialog.open, false);
  assert.equal(h.storage.size, 0);
  assert.equal(other.handlers.get('close').size, 1);
  h.api.tryShow();
  assert.equal(other.handlers.get('close').size, 1);
  other.close(); await Promise.resolve();
  assert.equal(h.dialog.open, true);
  assert.ok(h.storage.has(shownKey));
  other.emit('close'); await Promise.resolve();
  assert.equal(h.dialog.openCount, 1);
});

test('failed refresh or zero counts cancel a deferred popup', async () => {
  for (const change of ['failure', 'empty']) {
    const blocker = new Node(); blocker.showModal();
    const h = harness({ otherDialogs: [blocker] }); h.succeed(popup(1, 0));
    if (change === 'failure') h.fail(); else h.succeed(popup(0, 0));
    assert.equal(blocker.handlers.get('close').size, 0);
    blocker.close(); await Promise.resolve();
    assert.equal(h.dialog.open, false);
    assert.equal(h.storage.size, 0);
  }
});

test('sequential dialogs remain exclusive and deferred popup cancels on logout or pagehide', async () => {
  const first = new Node(); const second = new Node(); first.showModal(); second.showModal();
  const h = harness({ otherDialogs: [first, second] }); h.succeed(popup(1, 0));
  first.close(); await Promise.resolve();
  assert.equal(h.dialog.open, false);
  assert.equal(h.storage.size, 0);
  second.close(); await Promise.resolve();
  assert.equal(h.dialog.open, true);

  for (const exit of ['logout', 'pagehide']) {
    const blocker = new Node(); blocker.showModal();
    const waiting = harness({ otherDialogs: [blocker] }); waiting.succeed(popup(1, 0));
    if (exit === 'logout') waiting.auth('unauthenticated'); else waiting.pagehide();
    assert.equal(blocker.handlers.get('close').size, 0);
    blocker.close(); await Promise.resolve();
    assert.equal(waiting.dialog.open, false);
    assert.equal(waiting.storage.size, 0);
  }
});

test('one full-width primary confirmation button uses the existing close action', () => {
  const actions = html.match(/<div class="notification-modal__actions">([\s\S]*?)<\/div>/)?.[1];
  assert.ok(actions);
  assert.equal((actions.match(/<button\b/g) || []).length, 1);
  assert.match(actions, /class="bk-btn bk-btn--primary bk-btn--md"[^>]*data-notification-modal-close>확인<\/button>/);
  assert.doesNotMatch(actions, /data-notification-modal-view|혜택 확인하기|나중에 확인하기/);
  assert.match(css, /\.notification-modal__actions\s*\{[^}]*width:\s*100%;[^}]*grid-template-columns:\s*1fr;/);
  assert.match(css, /\.notification-modal__actions button\s*\{[^}]*min-width:\s*0;/);

  const h = harness(); h.succeed(popup(1, 0), [notification('NEW_ELIGIBLE')]);
  h.dialog.emit('click', { target: { closest: (selector) => selector === '[data-notification-modal-close]' } });
  assert.equal(h.dialog.open, false);
  assert.equal(h.openCalls, 0);
  assert.equal(h.state.unreadCount, 1);
  assert.equal(h.opener.focused, true);
  assert.equal(h.api.tryShow(), false);
  h.auth('error');
  assert.equal(h.api.tryShow(), false);
});

test('the unchanged top-right X button still closes the dialog', () => {
  assert.match(html, /class="notification-modal__close"[^>]*data-notification-modal-close[^>]*aria-label="안내 팝업 닫기"/);
  const h = harness(); h.succeed(popup(1, 0));
  h.dialog.emit('click', { target: { closest: (selector) => selector === '[data-notification-modal-close]' } });
  assert.equal(h.dialog.open, false);
  assert.equal(h.openCalls, 0);
});
