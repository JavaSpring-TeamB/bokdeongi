/* NOTI-01/02 adapter. UI and store use the same normalized snapshot. */
(() => {
  function createProvider(auth, store) {
    if (!auth || !store) throw new Error('Notification authentication is unavailable');
    function mapItem(item) {
      const timestamp = typeof item.occurredAt === 'string'
        ? /^(\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d{1,9})?)?)(Z|[+-]\d\d:\d\d)?$/.exec(item.occurredAt)
        : null;
      const occurredAt = timestamp ? `${timestamp[1]}${timestamp[2] ?? '+09:00'}` : null;
      return { id: item.id, type: item.type, benefitId: item.benefitId, title: item.title,
        message: item.type === 'CLOSING_SOON' ? '신청 마감이 가까워요.' : '새롭게 신청 가능한 혜택이 있어요.',
        receivedAt: occurredAt, read: item.read, readAt: null, applyEnd: item.applyEnd,
        dDay: item.dDay, eligibilityStatus: null,
        destination: { kind: 'BENEFIT_DETAIL', benefitId: item.benefitId } };
    }
    async function getSnapshot() {
      const response = await auth.authenticatedFetch('/api/notifications');
      if (!response.ok) throw new Error(`Notification request failed: ${response.status}`);
      const payload = await response.json();
      if (!payload || !Array.isArray(payload.items) || !Number.isInteger(payload.unreadCount)
        || payload.unreadCount < 0 || !payload.popup
        || !Number.isInteger(payload.popup.newEligibleCount) || payload.popup.newEligibleCount < 0
        || !Number.isInteger(payload.popup.closingSoonCount) || payload.popup.closingSoonCount < 0)
        throw new Error('Invalid notification response');
      return { items: payload.items.map(mapItem), unreadCount: payload.unreadCount,
        popup: { newEligibleCount: payload.popup.newEligibleCount,
          closingSoonCount: payload.popup.closingSoonCount }, nextCursor: null, hasMore: false };
    }
    async function read(benefitIds) {
      const csrf = await auth.getCsrfToken();
      const options = { method: 'POST', headers: { [csrf.headerName]: csrf.token } };
      if (benefitIds !== null) {
        options.headers['Content-Type'] = 'application/json';
        options.body = JSON.stringify({ benefitIds });
      }
      const response = await auth.authenticatedFetch('/api/notifications/read', options);
      if (!response.ok) throw new Error(`Notification read failed: ${response.status}`);
      const payload = await response.json();
      if (!payload || !Number.isInteger(payload.updated) || payload.updated < 0)
        throw new Error('Invalid notification read response');
      return { refresh: true };
    }
    return Object.freeze({ getSnapshot,
      async isEligibilityUpdating() {
        const response = await auth.authenticatedFetch('/api/home/summary');
        if (!response.ok) throw new Error(`Eligibility status request failed: ${response.status}`);
        const payload = await response.json();
        if (typeof payload?.eligibilityUpdating !== 'boolean') throw new Error('Invalid eligibility status');
        return payload.eligibilityUpdating;
      },
      async markRead(notificationId) {
        const item = store.getState().items.find((entry) => entry.id === notificationId);
        if (!item || !Number.isSafeInteger(item.benefitId) || item.benefitId <= 0)
          throw new Error('Invalid notification benefit');
        return read([item.benefitId]);
      },
      markAllRead() { return read(null); }
    });
  }
  window.BokdeongiNotificationApi = Object.freeze({ createProvider });
})();
