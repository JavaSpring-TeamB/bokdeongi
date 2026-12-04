/* Shared header notification view. All notification records come from the store. */
(() => {
  const store = window.BokdeongiNotifications?.store;
  if (!store) return;
  let initialized = false;
  let authenticated = false;
  let open = false;
  let filter = 'all';
  let busy = false;
  let activeId = null;
  let button;
  let badge;
  let panel;
  let list;
  let count;
  let allButton;
  let live;

  function element(tag, className, content) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (content !== undefined) node.textContent = content;
    return node;
  }
  function notice(message) {
    const toast = document.querySelector('#toast');
    if (toast) {
      toast.textContent = message;
      toast.hidden = false;
      clearTimeout(notice.timer);
      notice.timer = setTimeout(() => { toast.hidden = true; }, 3000);
    } else if (live) live.textContent = message;
  }
  function positionPanel() {
    if (!open) return;
    const rect = button.getBoundingClientRect();
    const width = Math.min(400, window.innerWidth - 24);
    panel.style.width = `${width}px`;
    panel.style.left = `${Math.max(12, Math.min(rect.right - width, window.innerWidth - width - 12))}px`;
    panel.style.top = `${Math.min(rect.bottom + 8, window.innerHeight - 48)}px`;
  }
  function closePanel(restoreFocus = false) {
    if (!open) return;
    open = false;
    panel.hidden = true;
    button.setAttribute('aria-expanded', 'false');
    if (restoreFocus) button.focus();
  }
  function showPanel() {
    const nav = button.closest('.site-header')?.querySelector('.site-nav.is-open');
    if (nav) {
      nav.classList.remove('is-open');
      const menu = button.closest('.site-header').querySelector('.menu-toggle');
      menu?.setAttribute('aria-expanded', 'false');
      menu?.setAttribute('aria-label', '메뉴 열기');
    }
    open = true;
    panel.hidden = false;
    button.setAttribute('aria-expanded', 'true');
    positionPanel();
    panel.querySelector('.notification-panel__close').focus();
    if (store.hasProvider() && !store.getState().initialized) void store.load();
  }
  function status(title, description, retry = false) {
    const block = element('div', 'notification-state');
    block.append(element('strong', '', title));
    if (description) block.append(element('p', '', description));
    if (retry) {
      const action = element('button', 'bk-btn bk-btn--secondary bk-btn--sm', '다시 시도');
      action.type = 'button';
      action.dataset.notificationRetry = '';
      block.append(action);
    }
    list.replaceChildren(block);
  }
  function timeLabel(value) {
    if (value === null) return '';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return '';
    const minutes = Math.floor((Date.now() - date.getTime()) / 60000);
    if (minutes >= 0 && minutes < 1) return '방금 전';
    if (minutes >= 1 && minutes < 60) return `${minutes}분 전`;
    if (minutes >= 60 && minutes < 1440) return `${Math.floor(minutes / 60)}시간 전`;
    if (minutes >= 1440 && minutes < 10080) return `${Math.floor(minutes / 1440)}일 전`;
    return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'numeric', day: 'numeric' }).format(date);
  }
  function itemNode(item) {
    const row = element('button', `notification-item notification-item--${item.type.toLowerCase()}${item.read ? '' : ' is-unread'}`);
    row.type = 'button';
    row.dataset.notificationId = item.id;
    row.disabled = busy && activeId === item.id;
    row.setAttribute('aria-label', `${item.read ? '읽음' : '읽지 않음'}, ${item.type === 'CLOSING_SOON' ? '마감 임박' : '신규 맞춤 혜택'}, ${item.title}`);
    const icon = element('span', 'notification-item__icon', item.type === 'CLOSING_SOON' ? '⌛' : '✦');
    icon.setAttribute('aria-hidden', 'true');
    const body = element('span', 'notification-item__body');
    const top = element('span', 'notification-item__top');
    top.append(element('span', 'notification-item__type', item.type === 'CLOSING_SOON' ? '마감 임박' : '신규 맞춤 혜택'));
    if (!item.read) top.append(element('span', 'notification-item__unread', '읽지 않음'));
    body.append(top, element('strong', 'notification-item__title', item.title));
    if (item.message) body.append(element('span', 'notification-item__message', item.message));
    const meta = element('span', 'notification-item__meta');
    if (item.receivedAt !== null) meta.append(element('time', '', timeLabel(item.receivedAt)));
    if (item.dDay !== null) meta.append(element('span', 'notification-item__day', item.dDay === 0 ? 'D-Day' : `D-${item.dDay}`));
    body.append(meta);
    row.append(icon, body);
    return row;
  }
  function render(state = store.getState()) {
    if (!button) return;
    const visible = authenticated;
    button.hidden = !visible;
    if (!visible) { closePanel(); return; }
    live.textContent = state.error ? '알림 처리에 실패했어요. 다시 시도해 주세요.' : '';
    badge.hidden = state.unreadCount === 0;
    badge.textContent = state.unreadCount > 99 ? '99+' : String(state.unreadCount);
    button.setAttribute('aria-label', state.unreadCount ? `알림, 읽지 않은 알림 ${state.unreadCount}건` : '알림');
    count.textContent = `읽지 않은 알림 ${state.unreadCount}건`;
    allButton.disabled = busy || state.loading || state.unreadCount === 0 || !store.hasProvider();
    panel.querySelectorAll('[data-notification-filter]').forEach((tab) => {
      const selected = tab.dataset.notificationFilter === filter;
      tab.setAttribute('aria-pressed', String(selected));
      tab.classList.toggle('is-current', selected);
    });
    if (!store.hasProvider()) return status('알림 기능 준비 중이에요.', '알림 서비스 연결 후 이용할 수 있어요.');
    if (state.loading && !state.initialized) return status('알림을 불러오는 중이에요.');
    if (state.error && !state.items.length) return status('알림을 불러오지 못했어요.', '잠시 후 다시 시도해 주세요.', true);
    if (!state.items.length && state.initialized) return status('아직 받은 알림이 없어요.', '새로운 맞춤 혜택이 생기면 알려드릴게요.');
    const shown = filter === 'unread' ? state.items.filter((item) => !item.read) : state.items;
    if (!shown.length) return status('읽지 않은 알림이 없어요.', '전체 탭에서 지난 알림을 확인할 수 있어요.');
    list.replaceChildren(...shown.map(itemNode));
    if (state.hasMore && state.nextCursor) {
      const more = element('button', 'notification-panel__more', '알림 더 보기');
      more.type = 'button'; more.dataset.notificationMore = ''; more.disabled = state.loading;
      list.append(more);
    }
  }
  function destinationFor(item) {
    return Number.isSafeInteger(item?.benefitId) && item.benefitId > 0
      && item.destination?.kind === 'BENEFIT_DETAIL' && item.destination.benefitId === item.benefitId
      ? `benefit-detail.html?id=${encodeURIComponent(String(item.benefitId))}` : null;
  }
  async function selectItem(id) {
    if (busy) return;
    const item = store.getState().items.find((entry) => entry.id === id);
    if (!item) return;
    busy = true; activeId = id; render();
    const success = item.read ? true : await store.markRead(id);
    busy = false; activeId = null; render();
    if (!success) { notice('알림을 읽음 처리하지 못했어요. 다시 눌러 시도해 주세요.'); return; }
    const target = destinationFor(item);
    if (target) window.location.assign(target);
    else notice('화면 확인용 알림이에요. 실제 혜택으로 이동하지 않아요.');
  }
  async function readAll() {
    if (busy || store.getState().unreadCount === 0) return;
    busy = true; render();
    const success = await store.markAllRead();
    busy = false; render();
    if (!success) notice('모두 읽음 처리에 실패했어요. 다시 시도해 주세요.');
  }
  function authChanged(status) {
    const wasAuthenticated = authenticated;
    if (status === 'checking') { button.hidden = true; closePanel(); return; }
    authenticated = status === 'authenticated';
    if (!authenticated) { closePanel(); filter = 'all'; busy = false; activeId = null; }
    render();
    if (authenticated !== wasAuthenticated) window.dispatchEvent(new Event('resize'));
    // Home loads the snapshot after its existing eligibility status check.
    if (authenticated && store.hasProvider() && !store.getState().initialized
      && (!document.querySelector('#notification-modal') || window.BokdeongiNotificationMock?.allowed())) void store.load();
  }
  function init() {
    if (initialized) return;
    const theme = document.querySelector('.site-header .header-tools [data-theme-toggle]');
    if (!theme) return;
    initialized = true;
    button = element('button', 'header-tool notification-trigger');
    button.type = 'button'; button.hidden = true;
    button.setAttribute('aria-label', '알림'); button.setAttribute('aria-expanded', 'false');
    button.setAttribute('aria-controls', 'notification-panel');
    const bell = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    bell.setAttribute('viewBox', '0 0 24 24'); bell.setAttribute('aria-hidden', 'true');
    const outline = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    outline.setAttribute('d', 'M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9ZM10 21h4');
    bell.append(outline); badge = element('span', 'notification-trigger__badge'); badge.hidden = true;
    button.append(bell, badge); theme.after(button);
    panel = element('section', 'notification-panel'); panel.id = 'notification-panel'; panel.hidden = true;
    panel.setAttribute('aria-label', '알림 목록');
    const heading = element('div', 'notification-panel__heading');
    const headingText = element('div'); headingText.append(element('h2', '', '알림'));
    count = element('span', 'notification-panel__count'); headingText.append(count);
    allButton = element('button', 'notification-panel__read-all', '모두 읽음'); allButton.type = 'button';
    allButton.dataset.notificationReadAll = '';
    const close = element('button', 'notification-panel__close', '×'); close.type = 'button';
    close.setAttribute('aria-label', '알림창 닫기'); close.dataset.notificationClose = '';
    heading.append(headingText, allButton, close);
    const filters = element('div', 'notification-panel__filters');
    for (const [value, label] of [['all', '전체'], ['unread', '읽지 않음']]) {
      const tab = element('button', '', label); tab.type = 'button';
      tab.dataset.notificationFilter = value; filters.append(tab);
    }
    list = element('div', 'notification-panel__list');
    list.setAttribute('aria-label', '알림 항목');
    const footer = element('p', 'notification-panel__footer', '신청 가능 여부와 마감일은 혜택 상세에서 다시 확인해 주세요.');
    live = element('p', 'notification-panel__live'); live.setAttribute('role', 'status'); live.setAttribute('aria-live', 'polite');
    panel.append(heading, filters, list, footer, live); document.body.append(panel);
    store.subscribe(render);
    if (window.BokdeongiNotificationMock?.allowed()) store.setProvider(window.BokdeongiNotificationMock.createMockProvider());
    else if (window.BokdeongiNotificationApi && window.BokdeongiAuth)
      store.setProvider(window.BokdeongiNotificationApi.createProvider(window.BokdeongiAuth, store));
    authChanged(window.BokdeongiAuth?.getAuthenticationState() || 'checking');
    window.dispatchEvent(new Event('resize'));
  }
  document.addEventListener('click', (event) => {
    if (!initialized) return;
    if (event.target.closest('.notification-trigger')) { open ? closePanel(true) : showPanel(); return; }
    if (event.target.closest('[data-notification-close]')) return closePanel(true);
    if (event.target.closest('[data-notification-read-all]')) return void readAll();
    const tab = event.target.closest('[data-notification-filter]');
    if (tab) { filter = tab.dataset.notificationFilter; render(); return; }
    const row = event.target.closest('[data-notification-id]');
    if (row) return void selectItem(row.dataset.notificationId);
    if (event.target.closest('[data-notification-retry]')) return void store.load();
    if (event.target.closest('[data-notification-more]')) return void store.load({ cursor: store.getState().nextCursor });
    if (open && !panel.contains(event.target)) closePanel();
  });
  document.addEventListener('keydown', (event) => { if (open && event.key === 'Escape') { event.preventDefault(); closePanel(true); } });
  window.addEventListener('bokdeongi:auth-state-change', (event) => { if (initialized) authChanged(event.detail?.status); });
  window.addEventListener('pageshow', (event) => {
    if (event.persisted && authenticated && store.hasProvider() && !document.querySelector('#notification-modal')) {
      void store.load();
    }
  });
  window.addEventListener('resize', positionPanel);
  window.addEventListener('scroll', positionPanel, true);
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init, { once: true });
  else init();
  window.BokdeongiNotificationUI = Object.freeze({ init, destinationFor,
    openPanel() { if (!initialized || !authenticated) return false; showPanel(); return true; } });
})();
