/* Development-only provider. Never select it as a production fallback. */
(() => {
  const allowed = () => document.documentElement.dataset.enableNotificationMock === 'true'
    && (window.location.protocol === 'file:' || ['localhost', '127.0.0.1'].includes(window.location.hostname));
  const fixtures = [
    { id: 'mock-001', benefitId: null, title: '대학생 생활비 지원 사업', type: 'NEW_ELIGIBLE',
      message: '새롭게 신청 가능한 혜택이 있어요.', receivedAt: '2026-12-01T09:00:00+09:00',
      readAt: null, applyEnd: '2027-01-03', dDay: 33, eligibilityStatus: 'ELIGIBLE', destination: null },
    { id: 'mock-002', benefitId: null, title: '청년 주거비 지원 사업', type: 'DEADLINE_SOON',
      message: '신청 마감까지 3일 남았어요.', receivedAt: '2026-12-01T10:00:00+09:00',
      readAt: null, applyEnd: '2026-12-04', dDay: 3, eligibilityStatus: 'ELIGIBLE', destination: null }
  ];
  function createMockProvider({ empty = false, types = null, delay = 0, failList = false, failRead = false } = {}) {
    if (!allowed()) throw new Error('Notification mock is disabled');
    let items = empty ? [] : fixtures.filter((item) => types === null || types.includes(item.type)).map((item) => ({ ...item }));
    const wait = () => new Promise((resolve) => setTimeout(resolve, delay));
    const mayFail = (enabled) => { if (enabled) throw new Error('Mock notification failure'); };
    return Object.freeze({
      async list({ cursor = null, limit = 20 } = {}) {
        await wait(); mayFail(failList);
        const start = cursor === null ? 0 : Number(cursor);
        if (!Number.isSafeInteger(start) || start < 0 || !Number.isSafeInteger(limit) || limit < 1) throw new Error('Invalid pagination');
        const next = start + limit;
        return { items: items.slice(start, next).map((item) => ({ ...item })), nextCursor: next < items.length ? String(next) : null, hasMore: next < items.length };
      },
      async getUnreadCount() { await wait(); mayFail(failList); return items.filter((item) => item.readAt === null).length; },
      async markRead(id) { await wait(); mayFail(failRead); const item = items.find((entry) => entry.id === id);
        if (!item) throw new Error('Notification not found');
        item.readAt ||= '2026-12-01T11:00:00+09:00'; return { readAt: item.readAt }; },
      async markAllRead() { await wait(); mayFail(failRead); const readAt = '2026-12-01T11:00:00+09:00';
        items = items.map((item) => ({ ...item, readAt: item.readAt || readAt })); return { readAt }; }
    });
  }
  window.BokdeongiNotificationMock = Object.freeze({ allowed, createMockProvider });
})();
