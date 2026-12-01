/* Home announcement. Production callers must provide a verified entry context. */
(() => {
  const store = window.BokdeongiNotifications?.store;
  const dialog = document.querySelector('#notification-modal');
  if (!store || !dialog) return;
  const title = document.querySelector('#notification-modal-title');
  const description = document.querySelector('#notification-modal-description');
  const summary = document.querySelector('#notification-modal-summary');
  let authStatus = window.BokdeongiAuth?.getAuthenticationState() || 'checking';
  let home = { ready: false, profileCompleted: false, eligibilityUpdating: false, onboarding: false };
  let entry = null;
  let lastOpener = null;
  const shownInMemory = new Set();
  const node = (tag, className, value) => {
    const result = document.createElement(tag);
    if (className) result.className = className;
    if (value !== undefined) result.textContent = value;
    return result;
  };
  const validIdentity = (value) => typeof value === 'string' && value.trim().length > 0 && value.length <= 128;
  function setEntryContext(value) {
    if (!value || ![value.userId, value.loginSessionId, value.batchId].every(validIdentity)
      || value.loginJustCompleted !== true
      || (value.lastCheckedAt != null && (typeof value.lastCheckedAt !== 'string' || !Number.isFinite(Date.parse(value.lastCheckedAt))))) {
      entry = null;
      return false;
    }
    entry = { userId: value.userId, loginSessionId: value.loginSessionId,
      batchId: value.batchId, lastCheckedAt: value.lastCheckedAt == null ? null : Date.parse(value.lastCheckedAt) };
    tryShow();
    return true;
  }
  function updateHomeState(value) {
    home = { ready: value?.ready === true, profileCompleted: value?.profileCompleted === true,
      eligibilityUpdating: value?.eligibilityUpdating === true, onboarding: value?.onboarding === true };
    tryShow();
  }
  function storageKey() {
    return 'bokdeongi-notification-modal:' + JSON.stringify([entry.userId, entry.loginSessionId, entry.batchId]);
  }
  function wasShown(key) {
    if (shownInMemory.has(key)) return true;
    try { return sessionStorage.getItem(key) === 'shown'; } catch { return false; }
  }
  function rememberShown(key) {
    shownInMemory.add(key);
    try { sessionStorage.setItem(key, 'shown'); } catch { /* Memory still prevents repeats on this page. */ }
  }
  function eligibleItems(state) {
    if (!Number.isFinite(entry.lastCheckedAt) || !state.initialized || state.loading || state.error || state.hasMore || state.nextCursor) return [];
    return state.items.filter((item) => item && (item.type === 'NEW_ELIGIBLE' || item.type === 'CLOSING_SOON')
      && item.eligibilityStatus === 'ELIGIBLE' && Date.parse(item.receivedAt) > entry.lastCheckedAt);
  }
  function summaryCard(type, itemCount, items) {
    if (!itemCount) return null;
    const isDeadline = type === 'CLOSING_SOON';
    const card = node('section', `notification-modal__card${isDeadline ? ' notification-modal__card--deadline' : ''}`);
    card.append(node('strong', 'notification-modal__card-heading', isDeadline ? '7일 이내 마감되는 혜택' : '새로 신청 가능한 혜택'));
    card.append(node('span', 'notification-modal__card-count', `${itemCount}건`));
    const example = items[0];
    if (example) {
      const representative = node('p', 'notification-modal__example');
      representative.append(node('span', '', example.title));
      if (example.dDay !== null) representative.append(node('strong', 'notification-modal__day', example.dDay === 0 ? 'D-Day' : `D-${example.dDay}`));
      card.append(representative);
    }
    return card;
  }
  function close() { if (dialog.open) dialog.close(); }
  function tryShow() {
    if (!entry || authStatus !== 'authenticated' || !home.ready || !home.profileCompleted
      || home.eligibilityUpdating || home.onboarding || !store.hasProvider() || dialog.open
      || document.querySelector('dialog[open]')) return false;
    const state = store.getState();
    if (!state.initialized || state.loading || state.error) return false;
    const items = state.popup ? state.items.filter((item) => !item.read) : eligibleItems(state);
    const newCount = state.popup ? state.popup.newEligibleCount : items.filter((item) => item.type === 'NEW_ELIGIBLE').length;
    const deadlineCount = state.popup ? state.popup.closingSoonCount : items.filter((item) => item.type === 'CLOSING_SOON').length;
    if (!newCount && !deadlineCount) return false;
    const key = storageKey();
    if (wasShown(key)) return false;
    const newItems = items.filter((item) => item.type === 'NEW_ELIGIBLE');
    const deadlineItems = items.filter((item) => item.type === 'CLOSING_SOON');
    title.textContent = newCount ? '새로운 맞춤 혜택이 있어요!' : '마감이 가까운 혜택이 있어요!';
    description.textContent = newCount ? '지난번 확인 이후 달라진 혜택을 확인해 보세요.' : '신청 기간이 끝나기 전에 혜택을 확인해 보세요.';
    summary.replaceChildren(...[summaryCard('NEW_ELIGIBLE', newCount, newItems), summaryCard('CLOSING_SOON', deadlineCount, deadlineItems)].filter(Boolean));
    lastOpener = typeof document.activeElement?.focus === 'function' ? document.activeElement : null;
    try { dialog.showModal(); } catch { return false; }
    rememberShown(key);
    return true;
  }
  function viewBenefits() {
    close();
    if (!window.BokdeongiNotificationUI?.openPanel()) lastOpener?.focus();
  }
  function localPreview(mode = 'both') {
    const mock = window.BokdeongiNotificationMock;
    if (!mock?.allowed() || authStatus !== 'authenticated') return false;
    const types = mode === 'new' ? ['NEW_ELIGIBLE'] : mode === 'deadline' ? ['DEADLINE_SOON'] : null;
    const options = mode === 'empty' ? { empty: true } : mode === 'error' ? { failList: true } : { types };
    store.setProvider(mock.createMockProvider(options));
    const batchId = `preview-${mode}-${Date.now()}`;
    home = { ready: true, profileCompleted: true, eligibilityUpdating: false, onboarding: false };
    entry = { userId: 'local-preview', loginSessionId: 'local-preview', batchId,
      lastCheckedAt: Date.parse('2026-11-30T00:00:00+09:00') };
    void store.load();
    return true;
  }
  dialog.addEventListener('click', (event) => {
    if (event.target.closest('[data-notification-modal-view]')) viewBenefits();
    else if (event.target.closest('[data-notification-modal-close]')) close();
  });
  dialog.addEventListener('close', () => { lastOpener?.focus(); lastOpener = null; });
  window.addEventListener('bokdeongi:auth-state-change', (event) => {
    authStatus = event.detail?.status || 'error';
    if (authStatus === 'checking') close();
    else if (authStatus === 'unauthenticated' || authStatus === 'error') { close(); entry = null; }
    else if (authStatus === 'authenticated') tryShow();
  });
  store.subscribe(() => { tryShow(); });
  window.BokdeongiNotificationModal = Object.freeze({ setEntryContext, updateHomeState, tryShow, close, preview: localPreview });
})();
