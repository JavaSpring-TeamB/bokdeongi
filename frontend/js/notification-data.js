/* Internal notification contract. API paths and DTO mapping remain unassigned. */
(() => {
  const TYPES = new Set(['NEW_ELIGIBLE', 'CLOSING_SOON']);
  const dateOnly = (value) => typeof value === 'string' && /^\d{4}-\d\d-\d\d$/.test(value)
    && !Number.isNaN(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
  const isoInstant = (value) => {
    if (typeof value !== 'string' || !dateOnly(value.slice(0, 10))) return false;
    const match = /^\d{4}-\d\d-\d\dT(\d\d):(\d\d)(?::(\d\d)(?:\.\d{1,9})?)?(Z|[+-](\d\d):(\d\d))$/.exec(value);
    return Boolean(match) && Number(match[1]) < 24 && Number(match[2]) < 60
      && (match[3] === undefined || Number(match[3]) < 60)
      && (match[5] === undefined || Number(match[5]) <= 18 && Number(match[6]) < 60
        && (Number(match[5]) < 18 || Number(match[6]) === 0))
      && !Number.isNaN(Date.parse(value));
  };
  const idValue = (value) => (typeof value === 'string' && value.trim() ? value.trim()
    : Number.isSafeInteger(value) && value > 0 ? String(value) : null);

  function normalizeNotification(raw) {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
    const id = idValue(raw.id);
    const benefitId = raw.benefitId === null || raw.benefitId === undefined ? null
      : Number.isSafeInteger(raw.benefitId) && raw.benefitId > 0 ? raw.benefitId : null;
    const type = raw.type === 'DEADLINE_SOON' ? 'CLOSING_SOON' : raw.type;
    if (!id || !TYPES.has(type) || typeof raw.title !== 'string' || !raw.title.trim()
      || (raw.receivedAt !== null && !isoInstant(raw.receivedAt))
      || (raw.eligibilityStatus != null && raw.eligibilityStatus !== 'ELIGIBLE')) return null;
    if (raw.benefitId != null && benefitId === null) return null;
    const readAt = raw.readAt == null ? null : isoInstant(raw.readAt) ? raw.readAt : null;
    if (raw.readAt != null && readAt === null) return null;
    const applyEnd = dateOnly(raw.applyEnd) ? raw.applyEnd : null;
    const dDay = applyEnd !== null && Number.isInteger(raw.dDay) && raw.dDay >= 0 ? raw.dDay : null;
    const destination = raw.destination && typeof raw.destination === 'object'
      && raw.destination.kind === 'BENEFIT_DETAIL' && benefitId !== null
      ? { kind: 'BENEFIT_DETAIL', benefitId } : null;
    return Object.freeze({ id, benefitId, title: raw.title.trim(), type,
      message: typeof raw.message === 'string' ? raw.message.trim() : '', receivedAt: raw.receivedAt,
      readAt, read: typeof raw.read === 'boolean' ? raw.read : readAt !== null,
      applyEnd, dDay, eligibilityStatus: raw.eligibilityStatus ?? null, destination });
  }

  function createStore(provider = null) {
    let state = { items: [], unreadCount: 0, popup: null, loading: false, error: null,
      cursor: null, nextCursor: null, hasMore: false, initialized: false };
    let generation = 0;
    let authStatus = 'checking';
    let loadPromise = null;
    const pendingReads = new Set();
    const listeners = new Set();
    const snapshot = () => Object.freeze({ ...state, items: Object.freeze([...state.items]) });
    const emit = () => { const current = snapshot(); listeners.forEach((listener) => listener(current)); };
    const update = (changes) => { state = { ...state, ...changes }; emit(); };
    const reset = () => { generation += 1; loadPromise = null; pendingReads.clear();
      update({ items: [], unreadCount: 0, popup: null, loading: false, error: null,
        cursor: null, nextCursor: null, hasMore: false, initialized: false }); };
    const requireProvider = () => {
      if (!provider || ['markRead', 'markAllRead'].some((key) => typeof provider[key] !== 'function')
        || (typeof provider.getSnapshot !== 'function' && ['list', 'getUnreadCount'].some((key) => typeof provider[key] !== 'function')))
        throw new Error('Notification provider is not configured');
      return provider;
    };
    async function load({ cursor = null, limit = 20 } = {}) {
      if (authStatus !== 'authenticated') return snapshot();
      if (loadPromise) return loadPromise;
      const currentGeneration = generation;
      update({ loading: true, error: null });
      const promise = (async () => {
        try {
          const source = requireProvider();
          const [page, count] = typeof source.getSnapshot === 'function'
            ? await source.getSnapshot({ cursor, limit }).then((result) => [result, result.unreadCount])
            : await Promise.all([source.list({ cursor, limit }), source.getUnreadCount()]);
          if (currentGeneration !== generation) return snapshot();
          if (!page || !Array.isArray(page.items) || !Number.isInteger(count) || count < 0) throw new Error('Invalid notification response');
          const items = page.items.map(normalizeNotification).filter(Boolean);
          const unique = new Map((cursor === null ? [] : state.items).map((item) => [item.id, item]));
          items.forEach((item) => unique.set(item.id, item));
          update({ items: [...unique.values()], unreadCount: count,
            popup: page.popup && Number.isInteger(page.popup.newEligibleCount) && page.popup.newEligibleCount >= 0
              && Number.isInteger(page.popup.closingSoonCount) && page.popup.closingSoonCount >= 0 ? page.popup : null,
            loading: false, error: null,
            cursor, nextCursor: typeof page.nextCursor === 'string' && page.nextCursor ? page.nextCursor : null,
            hasMore: Boolean(page.hasMore), initialized: true });
        } catch (error) {
          if (currentGeneration === generation) update({ loading: false, error, popup: null, initialized: true });
        }
        return snapshot();
      })();
      loadPromise = promise;
      try { return await promise; } finally { if (loadPromise === promise) loadPromise = null; }
    }
    async function markRead(id) {
      const key = idValue(id);
      if (!key || authStatus !== 'authenticated' || pendingReads.has(key) || pendingReads.has('*')) return false;
      const item = state.items.find((entry) => entry.id === key);
      if (item?.read) return true;
      pendingReads.add(key);
      const currentGeneration = generation;
      try {
        const result = await requireProvider().markRead(key);
        if (currentGeneration !== generation) return false;
        if (result?.refresh === true) {
          generation += 1; loadPromise = null;
          const refreshed = await load();
          return refreshed.error === null && refreshed.initialized;
        }
        if (!result || !isoInstant(result.readAt)) throw new Error('Invalid read result');
        update({ items: state.items.map((entry) => entry.id === key ? Object.freeze({ ...entry, readAt: result.readAt, read: true }) : entry),
          unreadCount: Math.max(0, state.unreadCount - (item ? 1 : 0)), error: null });
        return true;
      } catch (error) { if (currentGeneration === generation) update({ error }); return false; }
      finally { pendingReads.delete(key); }
    }
    async function markAllRead() {
      if (authStatus !== 'authenticated' || pendingReads.size > 0) return false;
      pendingReads.add('*');
      const currentGeneration = generation;
      try {
        const result = await requireProvider().markAllRead();
        if (currentGeneration !== generation) return false;
        if (result?.refresh === true) {
          generation += 1; loadPromise = null;
          const refreshed = await load();
          return refreshed.error === null && refreshed.initialized;
        }
        if (!result || !isoInstant(result.readAt)) throw new Error('Invalid read result');
        update({ items: state.items.map((item) => Object.freeze({ ...item, readAt: item.readAt || result.readAt, read: true })), unreadCount: 0, error: null });
        return true;
      } catch (error) { if (currentGeneration === generation) update({ error }); return false; }
      finally { pendingReads.delete('*'); }
    }
    function setAuthStatus(status, accountChanged = false) {
      if (status === 'unauthenticated' || status === 'error' || accountChanged) { authStatus = status; reset(); }
      else if (status === 'authenticated' || status === 'checking') authStatus = status;
    }
    return Object.freeze({ getState: snapshot, hasProvider: () => provider !== null,
      subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener); },
      setProvider(next) { reset(); provider = next; }, setAuthStatus, reset, load, markRead, markAllRead });
  }

  const store = createStore();
  window.addEventListener('bokdeongi:auth-state-change', (event) => store.setAuthStatus(event.detail?.status, event.detail?.accountChanged));
  if (window.BokdeongiAuth) store.setAuthStatus(window.BokdeongiAuth.getAuthenticationState());
  window.BokdeongiNotifications = Object.freeze({ normalizeNotification, createStore, store });
})();
