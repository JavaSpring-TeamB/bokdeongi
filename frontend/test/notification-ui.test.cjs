const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'notification-ui.js'), 'utf8');
class Node {
  constructor(tag = 'div') { this.tag = tag; this.children = []; this.attributes = {}; this.dataset = {}; this.style = {};
    this.hidden = false; this.textContent = ''; this.className = ''; this.parent = null; }
  append(...nodes) { for (const node of nodes) { node.parent = this; this.children.push(node); } }
  replaceChildren(...nodes) { this.children = []; this.append(...nodes); }
  after(node) { const list = this.parent.children; const at = list.indexOf(this); node.parent = this.parent; list.splice(at + 1, 0, node); }
  setAttribute(key, value) { this.attributes[key] = value; }
  getAttribute(key) { return this.attributes[key]; }
  getBoundingClientRect() { return { right: 400, bottom: 72 }; }
  focus() { this.focused = true; }
  contains(node) { return node === this || this.children.some((child) => child.contains(node)); }
  closest(selector) { if (selector === '.site-header') return this.header || this.parent?.closest(selector) || null;
    if (selector.startsWith('[data-')) { const key = selector.slice(6, -1).replace(/-([a-z])/g, (_, letter) => letter.toUpperCase()); return Object.hasOwn(this.dataset, key) ? this : this.parent?.closest(selector) || null; }
    if (selector === '.notification-trigger') return this.className.includes('notification-trigger') ? this : this.parent?.closest(selector) || null;
    return null; }
  querySelector(selector) { if (selector === '.notification-panel__close') return this.walk().find((node) => node.className.includes('notification-panel__close')) || null; return null; }
  querySelectorAll(selector) { return selector === '[data-notification-filter]' ? this.walk().filter((node) => node.dataset.notificationFilter) : []; }
  walk() { return this.children.flatMap((node) => [node, ...node.walk()]); }
  get classList() { return { toggle: (name, on) => { this.className = this.className.replace(name, '').trim() + (on ? ' ' + name : ''); }, remove: (name) => { this.className = this.className.replace(name, '').trim(); } }; }
}
function harness({ provider = true, status = 'authenticated', items = [], unreadCount = 0 } = {}) {
  const events = {};
  const theme = new Node('button'); const tools = new Node(); tools.append(theme);
  const header = new Node('header'); header.append(tools); theme.header = header;
  const body = new Node('body'); const toast = new Node(); toast.hidden = true;
  const state = { items, unreadCount, loading: false, error: null, initialized: true };
  let subscriber; const calls = { load: 0, read: 0, all: 0, navigation: [] };
  const store = { getState: () => state, hasProvider: () => provider, subscribe(fn) { subscriber = fn; return () => {}; },
    setProvider() {}, async load() { calls.load++; }, async markRead(id) { calls.read++; const item = state.items.find((value) => value.id === id);
      item.readAt = '2026-12-01T11:00:00+09:00'; item.read = true; state.unreadCount--; subscriber(state); return true; },
    async markAllRead() { calls.all++; state.items.forEach((item) => { item.readAt = '2026-12-01T11:00:00+09:00'; item.read = true; });
      state.unreadCount = 0; subscriber(state); return true; } };
  const document = { readyState: 'loading', body, createElement: (tag) => new Node(tag), createElementNS: (_, tag) => new Node(tag),
    addEventListener: (name, fn) => { events[name] ||= []; events[name].push(fn); },
    querySelector: (selector) => selector.includes('data-theme-toggle') ? theme : selector === '#toast' ? toast : null };
  const window = { BokdeongiNotifications: { store }, BokdeongiAuth: { getAuthenticationState: () => status },
    innerWidth: 390, innerHeight: 800, location: { assign: (url) => calls.navigation.push(url) },
    addEventListener: (name, fn) => { events[name] ||= []; events[name].push(fn); }, dispatchEvent: () => {} };
  const context = { window, document, Event: class {}, setTimeout, clearTimeout, Intl, Date, Math, Number, String, Object };
  vm.createContext(context); vm.runInContext(source, context);
  const fire = (name, event) => (events[name] || []).forEach((fn) => fn(event));
  fire('DOMContentLoaded');
  return { window, body, theme, tools, store, state, calls, fire, toast, notify() { subscriber(state); }, get button() { return tools.children[1]; },
    get panel() { return body.children[0]; }, click(target) { fire('click', { target }); } };
}
const item = (id, readAt = null) => ({ id, benefitId: null, destination: null, title: '<script>제목</script>',
  type: 'NEW_ELIGIBLE', message: '<b>안내</b>', receivedAt: '2026-12-01T09:00:00+09:00', readAt, read: Boolean(readAt), dDay: 33 });

test('inserts one bell after theme and keeps private data hidden for guests', () => {
  const h = harness({ status: 'unauthenticated' });
  h.window.BokdeongiNotificationUI.init();
  assert.equal(h.tools.children.length, 2);
  assert.equal(h.tools.children[0], h.theme);
  assert.equal(h.button.hidden, true);
  assert.equal(h.calls.load, 0);
});
test('restoring a cached page refreshes the bell once for an authenticated user', () => {
  const h = harness();
  h.fire('pageshow', { persisted: false });
  assert.equal(h.calls.load, 0);
  h.fire('pageshow', { persisted: true });
  assert.equal(h.calls.load, 1);
  const guest = harness({ status: 'unauthenticated' });
  guest.fire('pageshow', { persisted: true });
  assert.equal(guest.calls.load, 0);
});
test('badge, filtering, escape, and read actions use store state', async () => {
  const h = harness({ items: [item('mock-001'), item('mock-002')], unreadCount: 2 });
  assert.equal(h.button.children[1].textContent, '2');
  h.click(h.button); assert.equal(h.panel.hidden, false);
  const filters = h.panel.querySelectorAll('[data-notification-filter]');
  h.click(filters[1]); assert.equal(filters[1].getAttribute('aria-pressed'), 'true');
  const row = h.panel.walk().find((node) => node.dataset.notificationId === 'mock-001');
  h.click(row); await new Promise(setImmediate);
  assert.equal(h.calls.read, 1); assert.equal(h.calls.navigation.length, 0);
  const all = h.panel.walk().find((node) => Object.hasOwn(node.dataset, 'notificationReadAll'));
  h.click(all); await new Promise(setImmediate);
  assert.equal(h.calls.all, 1); assert.equal(h.button.children[1].hidden, true);
  h.fire('keydown', { key: 'Escape', preventDefault() {} }); assert.equal(h.panel.hidden, true);
  assert.equal(h.button.focused, true);
});
test('renders external strings as text and supports empty, error, and unconfigured states', () => {
  const h = harness({ items: [item('mock-001')], unreadCount: 120 });
  assert.equal(h.button.children[1].textContent, '99+');
  h.click(h.button);
  assert.equal(h.panel.walk().find((node) => node.className === 'notification-item__title').textContent, '<script>제목</script>');
  const empty = harness(); empty.click(empty.button);
  assert.ok(empty.panel.walk().some((node) => node.textContent === '아직 받은 알림이 없어요.'));
  const missing = harness({ provider: false }); missing.click(missing.button);
  assert.ok(missing.panel.walk().some((node) => node.textContent === '알림 기능 준비 중이에요.'));
  const failure = harness(); failure.state.error = new Error('offline'); failure.notify(); failure.click(failure.button);
  assert.ok(failure.panel.walk().some((node) => node.textContent === '알림을 불러오지 못했어요.'));
  const retry = failure.panel.walk().find((node) => Object.hasOwn(node.dataset, 'notificationRetry'));
  failure.click(retry); assert.equal(failure.calls.load, 1);
  const loading = harness(); loading.state.initialized = false; loading.state.loading = true; loading.notify();
  assert.ok(loading.panel.walk().some((node) => node.textContent === '알림을 불러오는 중이에요.'));
});
test('outside click and authentication loss close and clear the view', () => {
  const h = harness({ items: [item('mock-001')], unreadCount: 1 });
  h.click(h.button); h.click(new Node()); assert.equal(h.panel.hidden, true);
  h.click(h.button); h.fire('bokdeongi:auth-state-change', { detail: { status: 'unauthenticated' } });
  assert.equal(h.panel.hidden, true); assert.equal(h.button.hidden, true);
});
