/* Home announcement driven by the shared notification snapshot. */
(() => {
  const store = window.BokdeongiNotifications?.store;
  const dialog = document.querySelector('#notification-modal');
  if (!store || !dialog) return;
  const title = document.querySelector('#notification-modal-title');
  const description = document.querySelector('#notification-modal-description');
  const summary = document.querySelector('#notification-modal-summary');
  const shownKey = 'bokdeongi-notification-modal-shown';
  let lastOpener = null;
  let shownInMemory = false;
  const waitingDialogs = new Map();
  const node = (tag, className, value) => {
    const result = document.createElement(tag);
    if (className) result.className = className;
    if (value !== undefined) result.textContent = value;
    return result;
  };
  function wasShown() {
    if (shownInMemory) return true;
    try { return sessionStorage.getItem(shownKey) === 'shown'; } catch { return false; }
  }
  function rememberShown() {
    shownInMemory = true;
    try { sessionStorage.setItem(shownKey, 'shown'); } catch { /* Memory still prevents repeats on this page. */ }
  }
  function cancelWaiting() {
    waitingDialogs.forEach((listener, other) => other.removeEventListener('close', listener));
    waitingDialogs.clear();
  }
  function waitForDialogs(dialogs) {
    dialogs.forEach((other) => {
      if (other === dialog || waitingDialogs.has(other)) return;
      const onClose = () => {
        other.removeEventListener('close', onClose);
        waitingDialogs.delete(other);
        queueMicrotask(tryShow);
      };
      waitingDialogs.set(other, onClose);
      other.addEventListener('close', onClose);
    });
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
    if (!store.hasProvider()) { cancelWaiting(); return false; }
    if (dialog.open) return false;
    const state = store.getState();
    if (!state.initialized || state.loading || state.error || !state.popup) {
      cancelWaiting();
      return false;
    }
    const newCount = state.popup.newEligibleCount;
    const deadlineCount = state.popup.closingSoonCount;
    if (!Number.isSafeInteger(newCount) || newCount < 0
      || !Number.isSafeInteger(deadlineCount) || deadlineCount < 0
      || newCount + deadlineCount <= 0 || wasShown()) {
      cancelWaiting();
      return false;
    }
    const otherDialogs = [...document.querySelectorAll('dialog[open]')].filter((other) => other !== dialog);
    if (otherDialogs.length) { waitForDialogs(otherDialogs); return false; }
    cancelWaiting();
    const items = state.items.filter((item) => !item.read);
    const newItems = items.filter((item) => item.type === 'NEW_ELIGIBLE');
    const deadlineItems = items.filter((item) => item.type === 'CLOSING_SOON');
    title.textContent = newCount ? '새로운 맞춤 혜택이 있어요!' : '마감이 가까운 혜택이 있어요!';
    description.textContent = newCount ? '지난번 확인 이후 달라진 혜택을 확인해 보세요.' : '신청 기간이 끝나기 전에 혜택을 확인해 보세요.';
    summary.replaceChildren(...[summaryCard('NEW_ELIGIBLE', newCount, newItems), summaryCard('CLOSING_SOON', deadlineCount, deadlineItems)].filter(Boolean));
    lastOpener = typeof document.activeElement?.focus === 'function' ? document.activeElement : null;
    try { dialog.showModal(); } catch { return false; }
    rememberShown();
    return true;
  }
  function viewBenefits() {
    close();
    if (!window.BokdeongiNotificationUI?.openPanel()) lastOpener?.focus();
  }
  function localPreview(mode = 'both') {
    const mock = window.BokdeongiNotificationMock;
    if (!mock?.allowed()) return false;
    const types = mode === 'new' ? ['NEW_ELIGIBLE'] : mode === 'deadline' ? ['DEADLINE_SOON'] : null;
    const options = mode === 'empty' ? { empty: true } : mode === 'error' ? { failList: true } : { types };
    store.setProvider(mock.createMockProvider(options));
    void store.load();
    return true;
  }
  dialog.addEventListener('click', (event) => {
    if (event.target.closest('[data-notification-modal-view]')) viewBenefits();
    else if (event.target.closest('[data-notification-modal-close]')) close();
  });
  dialog.addEventListener('close', () => { lastOpener?.focus(); lastOpener = null; });
  window.addEventListener('bokdeongi:auth-state-change', (event) => {
    const status = event.detail?.status;
    if (status === 'checking') { close(); cancelWaiting(); }
    else if (status === 'unauthenticated' || status === 'error' || event.detail?.accountChanged) {
      close(); cancelWaiting();
      if (!event.detail?.preserveNotificationHistory) {
        shownInMemory = false;
        try { sessionStorage.removeItem(shownKey); } catch { /* 저장소 접근 불가 */ }
      }
    }
  });
  window.addEventListener('pagehide', cancelWaiting);
  store.subscribe(() => { tryShow(); });
  tryShow();
  window.BokdeongiNotificationModal = Object.freeze({ tryShow, close, preview: localPreview });
})();
