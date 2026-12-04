const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'home.js'), 'utf8');
const homeHtml = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

function hooks(elements = {}, DateType = Date) {
  const listeners = {};
  const timers = [];
  const window = {
    location: { search: '', protocol: 'http:', hostname: 'localhost' },
    addEventListener() {},
    setTimeout(callback) { timers.push(callback); return timers.length; },
    clearTimeout(id) { timers[id - 1] = null; }
  };
  const document = {
    documentElement: { dataset: {} },
    addEventListener(type, listener) { listeners[type] = listener; },
    querySelector: (selector) => elements[selector] || null,
    querySelectorAll: (selector) => elements[`all:${selector}`] || []
  };
  const context = { window, document, URLSearchParams, Date: DateType, Number, String, Array, Object, Error, Promise, console };
  vm.createContext(context);
  vm.runInContext(`${source}\n;globalThis.__testHooks={isHomeSummaryResponse, isHomeActivityResponse, isHomeCalendarResponse, getSeoulDateParts, weeklyActivityMarkup, activityBenefitLinks, renderSupportSummary, renderBenefitSummary, renderWeeklySummary, renderHome, renderApplications, loadHomeSummary, loadHomeActivity, chooseWeeklyBenefits, renderCalendar, renderSelectedSchedules, renderDateNotices, getSchedulesForDate, getEventTone, calendarEventInfo, changeCalendarMonth, loadHomeCalendar, loadHomeActivity, setAuthenticationStatus, bindEvents, applicationStatusLabel, escapeHtml, benefitLink, eligibilityStatisticsMarkup, benefitSummaryMode, getStateMarkup, formatBenefitDataUpdatedAt, benefitDataUpdatedAtText, authState, homeSummaryState, homeActivityState, weeklyViewState, calendarState, window};`, context);
  return { ...context.__testHooks, listeners, timers };
}

function dateAt(instant) {
  return class extends Date {
    constructor(...args) { super(...(args.length ? args : [instant])); }
    static now() { return Date.parse(instant); }
  };
}

function validActivity() {
  return {
    firstVisit: false,
    newEligibleBenefits: [{ benefitId: 17, title: '청년 월세 지원', newBadge: true }],
    weeklySummary: {
      visible: true,
      newEligibleCount: 2,
      closingSoonCount: 1,
      changedBenefitCount: 3,
      periodStart: '2026-11-23',
      periodEnd: '2026-11-29'
    }
  };
}

function validCalendar(year = 2026, month = 11, overrides = {}) {
  return {
    year,
    month,
    events: [
      { benefitId: 37, title: '청년 월세 지원', date: `${year}-${String(month).padStart(2, '0')}-05`, eventType: 'APPLY_START' },
      { benefitId: 52, title: '문화 지원', date: `${year}-${String(month).padStart(2, '0')}-12`, eventType: 'APPLY_END' },
      { benefitId: 73, title: '생활 지원', date: `${year}-${String(month).padStart(2, '0')}-19`, eventType: 'RESULT' }
    ],
    alwaysCount: 1,
    fallbackUsed: false,
    ...overrides
  };
}

function calendarDom() {
  const days = { innerHTML: '', classList: { toggle() {} } };
  const monthTitle = { textContent: '' };
  const scheduleTitle = { textContent: '' };
  const scheduleList = { innerHTML: '' };
  const notices = { innerHTML: '' };
  const navigation = [{ disabled: false }, { disabled: false }];
  return {
    elements: {
      '#calendar-days': days,
      '#calendar-month': monthTitle,
      '#selected-date-title': scheduleTitle,
      '#schedule-list': scheduleList,
      '#calendar-date-notices': notices,
      'all:[data-calendar-nav]': navigation
    },
    days,
    monthTitle,
    scheduleTitle,
    scheduleList,
    notices,
    navigation
  };
}

function calendarResponse(payload, status = 200) {
  return { ok: status >= 200 && status < 300, status, json: async () => payload };
}

function validSummary() {
  return {
    profileCompleted: true,
    profileStep: 3,
    eligibilityUpdating: false,
    amountSummary: {
      estimatedAmount: null,
      maxAmount: null,
      annualizedAmount: 1200000,
      unknownAmountCount: 2,
      duplicateExclusionApplied: false,
      conditionalAmount: null,
      conditionalBenefitCount: 0
    },
    closingSoon: [],
    applicationSummary: { inProgressCount: 0, completedCount: 0, items: [] },
    recommendations: [],
    nearMissBenefits: [],
    totalCount: 0,
    eligibleCount: 0,
    conditionalCount: 0,
    ineligibleCount: 0,
    benefitDataUpdatedAt: null
  };
}

test('shows the guest introduction only when unauthenticated and restores the dashboard after login', () => {
  const guest = { hidden: true };
  const dashboard = { hidden: false };
  const api = hooks({ '.home-guest': guest, '.home-dashboard': dashboard });
  const introduction = homeHtml.match(/<section class="container home-guest"[\s\S]*?<\/section>/)?.[0];
  assert.ok(introduction);
  assert.equal((introduction.match(/class="home-guest__feature"/g) || []).length, 6);
  assert.match(introduction, /href="login\.html">로그인하기<\/a>/);
  assert.match(introduction, /href="signup-account\.html">회원가입<\/a>/);
  api.authState.status = 'unauthenticated';
  api.renderHome();
  assert.equal(guest.hidden, false);
  assert.equal(dashboard.hidden, true);
  api.authState.status = 'authenticated';
  api.renderHome();
  assert.equal(guest.hidden, true);
  assert.equal(dashboard.hidden, false);
});

test('accepts the HOME-01 DTO shape including nullable monetary fields', () => {
  assert.equal(hooks().isHomeSummaryResponse(validSummary()), true);
});

test('renders only the server candidate reference amount, counts and duplicate notice', () => {
  const support = { innerHTML: '' };
  const api = hooks({ '#support-summary': support });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  const summary = validSummary();
  summary.amountSummary.candidateAmount = {
    amount: 23475000, includedCount: 15, excludedCount: 55, duplicateExclusionApplied: true
  };
  assert.equal(api.isHomeSummaryResponse(summary), true);
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /예상 수령액|최대 수령액|산정 준비 중/);
  assert.match(support.innerHTML, /^<div class="support-item support-item--candidate">/);
  assert.match(support.innerHTML, /자동 추출 지원금 참고 금액[\s\S]*?23,475,000원/);
  assert.match(support.innerHTML, /산정 포함 15건 · 산정 제외 55건/);
  assert.match(support.innerHTML, /중복 제한 적용/);
  assert.match(support.innerHTML, /공고문에서 자동 추출한 참고 금액으로, 실제 수급 자격 및 지급 금액과 다를 수 있습니다/);
  assert.doesNotMatch(support.innerHTML, /1,200,000원/);

  summary.amountSummary.estimatedAmount = 1000;
  summary.amountSummary.maxAmount = 2000;
  summary.amountSummary.candidateAmount.amount = 0;
  summary.amountSummary.candidateAmount.duplicateExclusionApplied = false;
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /예상 수령액|최대 수령액|1,000원|2,000원/);
  assert.match(support.innerHTML, /자동 추출 지원금 참고 금액[\s\S]*?0원/);
  assert.match(support.innerHTML, /중복 제한 미적용/);

  summary.amountSummary.candidateAmount.amount = null;
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /자동 추출 지원금 참고 금액|산정 포함|산정 제외|공고문에서 자동 추출|예상 수령액|최대 수령액/);
  delete summary.amountSummary.candidateAmount;
  assert.equal(api.isHomeSummaryResponse(summary), true);
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /자동 추출 지원금 참고 금액/);
});

test('rejects malformed candidate data without converting it into a display amount', () => {
  const api = hooks();
  const summary = validSummary();
  summary.amountSummary.candidateAmount = {
    amount: 100, includedCount: 1, excludedCount: 0, duplicateExclusionApplied: false
  };
  for (const [field, value] of [['amount', '100'], ['amount', Infinity], ['amount', -1],
    ['includedCount', '1'], ['includedCount', -1], ['excludedCount', null],
    ['duplicateExclusionApplied', 'false']]) {
    const invalid = structuredClone(summary);
    invalid.amountSummary.candidateAmount[field] = value;
    assert.equal(api.isHomeSummaryResponse(invalid), false, `${field}=${value}`);
  }
  summary.amountSummary.candidateAmount = null;
  assert.equal(api.isHomeSummaryResponse(summary), false);
});

test('clears stale support amounts during eligibility updates and shows refreshed server values', () => {
  const support = { innerHTML: '' };
  const benefits = { innerHTML: '' };
  const api = hooks({ '#support-summary': support, '#benefit-summary': benefits });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  const summary = validSummary();
  summary.amountSummary.estimatedAmount = 1000;
  summary.amountSummary.candidateAmount = {
    amount: 2000, includedCount: 1, excludedCount: 2, duplicateExclusionApplied: false
  };
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /2,000원/);
  summary.eligibilityUpdating = true;
  api.renderSupportSummary(summary);
  api.renderBenefitSummary(summary);
  assert.match(support.innerHTML, /지원금 산정 중/);
  assert.doesNotMatch(support.innerHTML, /1,000원|2,000원|산정 포함|산정 제외|중복 제한|금액 정보 미확인/);
  assert.match(benefits.innerHTML, /자격 판정 결과를 분석하고 있어요/);
  summary.eligibilityUpdating = false;
  summary.amountSummary.candidateAmount.amount = 3000;
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /3,000원/);
  assert.doesNotMatch(support.innerHTML, /2,000원/);
});

test('hides amounts for guests and incomplete profiles, and clears the previous account on sign-out', () => {
  const support = { innerHTML: '' };
  const api = hooks({ '#support-summary': support });
  const summary = validSummary();
  summary.amountSummary.candidateAmount = {
    amount: 7000, includedCount: 1, excludedCount: 0, duplicateExclusionApplied: false
  };
  api.authState.status = 'unauthenticated';
  api.homeSummaryState.status = 'ready';
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /로그인하면/);
  assert.doesNotMatch(support.innerHTML, /7,000원/);
  api.authState.status = 'authenticated';
  summary.profileCompleted = false;
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /프로필을 완료하면/);
  assert.doesNotMatch(support.innerHTML, /7,000원/);
  summary.profileCompleted = true;
  api.homeSummaryState.data = summary;
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /7,000원/);
  api.setAuthenticationStatus('unauthenticated');
  assert.equal(api.homeSummaryState.data, null);
  assert.match(support.innerHTML, /로그인하면/);
  assert.doesNotMatch(support.innerHTML, /7,000원/);
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'loading';
  api.renderSupportSummary(api.homeSummaryState.data);
  assert.doesNotMatch(support.innerHTML, /7,000원/);
});

test('HOME-01 uses its existing authenticated request and retry to replace an error with fresh amounts', async () => {
  const support = { innerHTML: '' };
  const api = hooks({ '#support-summary': support });
  api.authState.status = 'authenticated';
  const paths = [];
  let fail = true;
  const summary = validSummary();
  summary.amountSummary.candidateAmount = {
    amount: 9000, includedCount: 2, excludedCount: 1, duplicateExclusionApplied: false
  };
  api.window.BokdeongiAuth = { authenticatedFetch: async (path) => {
    paths.push(path);
    return fail ? { ok: false, status: 503 } : { ok: true, json: async () => summary };
  } };
  await api.loadHomeSummary();
  assert.equal(api.homeSummaryState.status, 'error');
  assert.match(support.innerHTML, /data-retry-section="support"/);
  fail = false;
  await api.loadHomeSummary({ force: true });
  assert.equal(api.homeSummaryState.status, 'ready');
  assert.match(support.innerHTML, /9,000원/);
  assert.deepEqual(paths, ['/api/home/summary', '/api/home/summary']);
  await api.loadHomeSummary();
  assert.equal(paths.length, 2);
});

test('omits estimated and maximum amounts even when the server provides numbers', () => {
  const support = { innerHTML: '' };
  const api = hooks({ '#support-summary': support });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  const summary = validSummary();
  summary.amountSummary.calculableAmount = 7777777;
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /예상 수령액|최대 수령액|산정 준비 중/);
  assert.doesNotMatch(support.innerHTML, /연간 환산 참고 금액|1,200,000원/);
  assert.match(support.innerHTML, /금액 정보 미확인 혜택 2건/);
  assert.match(support.innerHTML, /금액 정보 미확인 혜택 2건 · 중복 수급 가능 여부는 혜택별로 확인해 주세요/);
  assert.doesNotMatch(support.innerHTML, /7,777,777/);
  assert.doesNotMatch(support.innerHTML, /support-item--conditional/);

  summary.amountSummary.estimatedAmount = 0;
  summary.amountSummary.maxAmount = 1234567890123;
  summary.amountSummary.duplicateExclusionApplied = true;
  assert.equal(api.isHomeSummaryResponse(summary), true);
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /예상 수령액|최대 수령액|1,234,567,890,123원/);
  assert.match(support.innerHTML, /중복 수급 제외 규칙을 반영했어요/);
  summary.amountSummary.annualizedAmount = null;
  api.renderSupportSummary(summary);
  assert.doesNotMatch(support.innerHTML, /연간 환산 참고 금액|확인할 수 없어요/);
  assert.match(support.innerHTML, /금액 정보 미확인 혜택 2건 · 중복 수급 제외 규칙을 반영했어요/);
});

test('renders conditional amount and count only when the amount is available, including zero', () => {
  const support = { innerHTML: '' };
  const api = hooks({ '#support-summary': support });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  const summary = validSummary();
  summary.amountSummary.conditionalAmount = 0;
  summary.amountSummary.conditionalBenefitCount = 1;
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /조건 확인 필요 금액/);
  assert.match(support.innerHTML, /support-item--conditional[\s\S]*?0원/);
  assert.match(support.innerHTML, /1건/);
  assert.match(support.innerHTML, /실제 지급 조건 및 중복 수급 여부 확인이 필요한 참고 금액입니다/);

  summary.amountSummary.conditionalAmount = 1234567890123;
  summary.amountSummary.conditionalBenefitCount = 12;
  api.renderSupportSummary(summary);
  assert.match(support.innerHTML, /1,234,567,890,123원/);
  assert.match(support.innerHTML, /12건/);
  assert.doesNotMatch(support.innerHTML, /예상 수령액|최대 수령액|산정 준비 중/);
});

test('keeps the reference card heading and a single-column layout without a leading divider', () => {
  const css = fs.readFileSync(path.join(__dirname, '..', 'css', 'home.css'), 'utf8');
  assert.match(homeHtml, /<h2 id="support-title">맞춤 지원금 참고 금액<\/h2>/);
  assert.match(homeHtml, /aria-label="자동 추출 금액은 실제 수급 자격 및 지급 금액과 다를 수 있습니다"/);
  assert.doesNotMatch(homeHtml, /<h2 id="support-title">받을 수 있는 지원금<\/h2>/);
  assert.match(css, /\.support-summary\s*\{[^}]*grid-template-columns:\s*1fr;/);
  assert.match(css, /\.support-item \+ \.support-item\s*\{[^}]*border-top:/);
  assert.doesNotMatch(css, /\.support-item--candidate\s*\{[^}]*border-top:/);
});

test('rejects malformed HOME-01 data instead of rendering it as a real dashboard', () => {
  const invalid = validSummary();
  invalid.amountSummary.unknownAmountCount = '2';
  assert.equal(hooks().isHomeSummaryResponse(invalid), false);
  invalid.amountSummary.unknownAmountCount = 2;
  invalid.amountSummary.conditionalAmount = '1000';
  assert.equal(hooks().isHomeSummaryResponse(invalid), false);
  invalid.amountSummary.conditionalAmount = 1000;
  invalid.amountSummary.conditionalBenefitCount = null;
  assert.equal(hooks().isHomeSummaryResponse(invalid), false);
});

test('rejects HOME-01 data when a required top-level eligibility count is missing or invalid', () => {
  const missing = validSummary();
  delete missing.eligibleCount;
  assert.equal(hooks().isHomeSummaryResponse(missing), false);
  const invalid = validSummary();
  invalid.ineligibleCount = -1;
  assert.equal(hooks().isHomeSummaryResponse(invalid), false);
});

test('maps known application statuses and escapes server-provided strings', () => {
  const api = hooks();
  assert.equal(api.applicationStatusLabel('SUBMITTED'), '신청 완료');
  assert.equal(api.applicationStatusLabel('unexpected'), '상태 확인 필요');
  assert.equal(api.escapeHtml('<혜택 & "안내">'), '&lt;혜택 &amp; &quot;안내&quot;&gt;');
});

test('renders application status classes without changing labels, links or progress', () => {
  const target = { innerHTML: '' };
  const api = hooks({ '#application-list': target });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  const statuses = ['IN_PROGRESS', 'SUBMITTED', 'SELECTED', 'REJECTED', 'CANCELED'];
  api.renderApplications({ applicationSummary: {
    inProgressCount: 1,
    completedCount: 4,
    items: statuses.map((appStatus, index) => ({ appStatus, benefitId: index + 1, title: `혜택 ${index + 1}`, step: 2, progressPercent: 50 }))
  } });
  for (const statusClass of ['in-progress', 'submitted', 'selected', 'rejected', 'canceled']) {
    assert.match(target.innerHTML, new RegExp(`application-item--${statusClass}`));
  }
  assert.match(target.innerHTML, /신청 완료/);
  assert.match(target.innerHTML, /benefit-detail\.html\?id=1/);
  assert.match(target.innerHTML, /width: 50%/);
});

test('renders two static server-provided eligibility counts and auxiliary totals', () => {
  const markup = hooks().eligibilityStatisticsMarkup({
    totalCount: 17,
    eligibleCount: 5,
    conditionalCount: 0,
    ineligibleCount: 12
  });
  assert.match(markup, /자격 조건 충족[\s\S]*?5건[\s\S]*?신청 자격에 해당해요/);
  assert.match(markup, /추가 확인 필요[\s\S]*?0건[\s\S]*?조건을 더 확인해 보세요/);
  assert.match(markup, /전체 분석 17건/);
  assert.match(markup, /해당 없음 12건/);
  assert.match(markup, /신청 접수 가능 여부는 혜택 상세에서 확인해 주세요/);
  assert.doesNotMatch(markup, /<button|<a|tabindex|aria-selected|is-current|benefit-tab/);
  assert.match(hooks().eligibilityStatisticsMarkup({ totalCount: 1234, eligibleCount: 0, conditionalCount: 0, ineligibleCount: 1234 }), /전체 분석 1,234건/);
});

test('keeps the summary navigation separate from noninteractive statistic boxes', () => {
  const css = fs.readFileSync(path.join(__dirname, '..', 'css', 'home.css'), 'utf8');
  assert.match(homeHtml, /id="benefit-title">맞춤 혜택 요약<\/h2>[\s\S]*?href="benefit-recommend\.html">더보기/);
  assert.match(css, /\.benefit-summary__statistics\s*\{[^}]*grid-template-columns:\s*repeat\(2,/);
  assert.match(css, /\.benefit-summary__stat--eligible\s*\{[^}]*var\(--color-status-green-bg\)/);
  assert.match(css, /\.benefit-summary__stat--conditional\s*\{[^}]*var\(--color-status-yellow-bg\)/);
  assert.doesNotMatch(css, /\.benefit-summary__stat[^\n]*:(?:hover|focus)|\.benefit-summary__stat[^\n]*cursor:\s*pointer/);
});

test('refreshes HOME-01 after rejudgment and replaces stale counts with the latest response', async () => {
  const summary = { innerHTML: '' };
  const api = hooks({ '#benefit-summary': summary });
  api.authState.status = 'authenticated';
  const updating = validSummary();
  updating.eligibilityUpdating = true;
  const refreshed = validSummary();
  refreshed.totalCount = 4;
  refreshed.eligibleCount = 1;
  refreshed.conditionalCount = 2;
  refreshed.ineligibleCount = 1;
  refreshed.recommendations = [{ benefitId: 7, title: '새 추천', eligibilityStatus: 'ELIGIBLE', reason: '새 판정' }];
  const responses = [updating, refreshed];
  const paths = [];
  let notificationRefreshes = 0;
  api.window.BokdeongiNotifications = { store: { refreshAfterEligibility() { notificationRefreshes++; } } };
  api.window.BokdeongiAuth = { authenticatedFetch: async (path) => {
    paths.push(path);
    return { ok: true, json: async () => responses.shift() };
  } };
  await api.loadHomeSummary();
  assert.equal(notificationRefreshes, 0);
  assert.match(summary.innerHTML, /자격 판정 결과를 분석하고 있어요/);
  assert.doesNotMatch(summary.innerHTML, /0건/);
  const callback = api.timers.find((timer) => timer);
  assert.equal(typeof callback, 'function');
  callback();
  await new Promise(setImmediate);
  assert.match(summary.innerHTML, /자격 조건 충족[\s\S]*?1건/);
  assert.match(summary.innerHTML, /추가 확인 필요[\s\S]*?2건/);
  assert.match(summary.innerHTML, /전체 분석 4건/);
  assert.match(summary.innerHTML, /새 추천/);
  assert.deepEqual(paths, ['/api/home/summary', '/api/home/summary']);
  assert.equal(notificationRefreshes, 1);
});

test('places recommendation reasons below the title and links to benefit details', () => {
  const { benefitLink } = hooks();
  const item = { benefitId: 7, title: '긴 혜택 & 안내' };
  assert.match(benefitLink(item, '추천 <사유>'), /<strong class="benefit-summary__title">긴 혜택 &amp; 안내<\/strong><span class="benefit-summary__reason">추천 &lt;사유&gt;<\/span><span class="benefit-summary__arrow" aria-hidden="true">›<\/span>/);
  assert.match(benefitLink(item, '추천 사유'), /href="benefit-detail\.html\?id=7"/);
});

test('keeps recommendations scrollable and omits closing-soon content from the benefit summary', () => {
  const summary = { innerHTML: '' };
  const api = hooks({ '#benefit-summary': summary });
  const payload = validSummary();
  payload.recommendations = [{ benefitId: 7, title: '추천 혜택', reason: '추천 사유' }];
  payload.closingSoon = [{ benefitId: 8, title: '마감 혜택', applyEnd: '2026-11-30', dDay: 2 }];
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  api.renderBenefitSummary(payload);
  assert.match(summary.innerHTML, /class="benefit-summary__list"/);
  assert.match(summary.innerHTML, /benefit-detail\.html\?id=7/);
  assert.match(summary.innerHTML, /추천 사유/);
  assert.match(summary.innerHTML, /나에게 맞는 추천 혜택/);
  assert.doesNotMatch(summary.innerHTML, /마감 임박 혜택|마감 혜택|benefit-detail\.html\?id=8/);
  const css = fs.readFileSync(path.join(__dirname, '..', 'css', 'home.css'), 'utf8');
  assert.match(css, /\.benefit-summary__list\s*\{[^}]*max-height:\s*180px;[^}]*overflow-y:\s*auto;/);
});

test('does not present ineligible near misses as matching recommendations', () => {
  const summary = { innerHTML: '' };
  const api = hooks({ '#benefit-summary': summary });
  const payload = validSummary();
  payload.nearMissBenefits = [{ benefitId: 8, title: '해당 없음 혜택', eligibilityStatus: 'INELIGIBLE', reason: '조건 미충족' }];
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  api.renderBenefitSummary(payload);
  assert.match(summary.innerHTML, /나에게 맞는 추천 혜택/);
  assert.match(summary.innerHTML, /현재 표시할 추천 혜택이 없어요/);
  assert.doesNotMatch(summary.innerHTML, /해당 없음 혜택/);
});

test('keeps profile incomplete and eligibility updating states distinct from a completed zero-result summary', () => {
  const profileIncomplete = validSummary();
  profileIncomplete.profileCompleted = false;
  assert.equal(hooks().benefitSummaryMode(profileIncomplete), 'profile');
  const updating = validSummary();
  updating.eligibilityUpdating = true;
  assert.equal(hooks().benefitSummaryMode(updating), 'updating');
  assert.equal(hooks().benefitSummaryMode(validSummary()), 'ready');
});

test('uses an error state rather than displaying zero counts after a HOME-01 retrieval failure', () => {
  const markup = hooks().getStateMarkup('benefits', 'error');
  assert.match(markup, /맞춤 혜택 정보를 불러오지 못했어요/);
  assert.doesNotMatch(markup, /0건/);
});

test('formats UTC and offset HOME-01 timestamps in Korea Standard Time', () => {
  const api = hooks();
  assert.equal(api.formatBenefitDataUpdatedAt('2026-11-24T00:05:07Z'), '2026년 11월 24일 09:05:07 (KST)');
  assert.equal(api.formatBenefitDataUpdatedAt('2026-11-24T00:05:07+00:00'), '2026년 11월 24일 09:05:07 (KST)');
  assert.equal(api.formatBenefitDataUpdatedAt('2026-11-24T09:05:07+09:00'), '2026년 11월 24일 09:05:07 (KST)');
});

test('converts an offset timestamp across a Korean calendar date boundary', () => {
  assert.equal(hooks().formatBenefitDataUpdatedAt('2026-11-23T18:05:07Z'), '2026년 11월 24일 03:05:07 (KST)');
});

test('distinguishes no completed synchronization record from malformed or offset-free data', () => {
  const api = hooks();
  assert.equal(api.formatBenefitDataUpdatedAt(null), '정상 동기화 기록이 없습니다.');
  assert.equal(api.formatBenefitDataUpdatedAt('2026-02-30T09:05:00'), '갱신 시각 형식을 확인할 수 없습니다.');
  assert.equal(api.formatBenefitDataUpdatedAt('2026-11-24T09:05:00'), '갱신 시각 형식을 확인할 수 없습니다.');
  assert.equal(api.formatBenefitDataUpdatedAt('2026-11-24T09:05:00+09:60'), '갱신 시각 형식을 확인할 수 없습니다.');
});

test('does not substitute a timestamp when HOME-01 retrieval fails', () => {
  assert.equal(hooks().benefitDataUpdatedAtText(null, 'authenticated', 'error'), '갱신 시각을 불러오지 못했어요.');
});

test('accepts HOME-02 activity DTO and rejects malformed counts, dates, and benefit IDs', () => {
  const api = hooks();
  assert.equal(api.isHomeActivityResponse(validActivity()), true);
  const invalidCount = validActivity();
  invalidCount.weeklySummary.closingSoonCount = -1;
  assert.equal(api.isHomeActivityResponse(invalidCount), false);
  const invalidDate = validActivity();
  invalidDate.weeklySummary.periodStart = '2026-02-30';
  assert.equal(api.isHomeActivityResponse(invalidDate), false);
  const invalidBenefit = validActivity();
  invalidBenefit.newEligibleBenefits[0].benefitId = -17;
  assert.equal(api.isHomeActivityResponse(invalidBenefit), false);
});

test('renders HOME-02 counts, period, and linked newly eligible benefits from server data', () => {
  const weekly = { innerHTML: '' };
  const period = { textContent: '' };
  const api = hooks({ '#weekly-summary': weekly, '#weekly-period': period });
  api.authState.status = 'authenticated';
  api.homeSummaryState.status = 'ready';
  api.homeSummaryState.data = validSummary();
  api.renderWeeklySummary(validActivity(), 'ready');
  assert.equal(period.textContent, '2026.11.23 – 2026.11.29');
  assert.match(weekly.innerHTML, /<span>이번 주<\/span><span>새로 해당<\/span>/);
  assert.match(weekly.innerHTML, />2건</);
  assert.match(weekly.innerHTML, />1건</);
  assert.match(weekly.innerHTML, />3건</);
  assert.match(weekly.innerHTML, /benefit-detail\.html\?id=17/);
  assert.match(weekly.innerHTML, /&fromHomeActivity=1/);
  assert.match(weekly.innerHTML, /청년 월세 지원/);
  assert.match(weekly.innerHTML, /아직 확인하지 않은 해당 혜택/);
  assert.doesNotMatch(weekly.innerHTML, /미확인 혜택 1건 · 현재 1건 표시/);
  assert.match(weekly.innerHTML, /맞춤 혜택 더 보기/);
  assert.match(weekly.innerHTML, /data-weekly-detail="closingSoon"/);
  assert.match(weekly.innerHTML, /data-weekly-detail="new"/);
  assert.match(weekly.innerHTML, /data-weekly-detail="changed"/);
});

test('renders the actual empty state when HOME-02 has no unseen eligible benefits', () => {
  const api = hooks();
  const payload = validActivity();
  payload.newEligibleBenefits = [];
  payload.weeklySummary.visible = false;
  const markup = api.weeklyActivityMarkup(payload);
  assert.match(markup, /아직 확인하지 않은 해당 혜택이 없어요/);
  assert.doesNotMatch(markup, /미확인 혜택 0건 · 현재 0건 표시/);
});

test('limits the unseen eligible list to the actual 0, 1, and 4 item response sizes', () => {
  for (const size of [0, 1, 4]) {
    const api = hooks();
    const payload = validActivity();
    payload.newEligibleBenefits = Array.from({ length: size }, (_, index) => ({ benefitId: index + 1, title: `혜택 ${index + 1}`, newBadge: true }));
    const markup = api.weeklyActivityMarkup(payload);
    assert.equal((markup.match(/class="benefit-summary__link weekly-new-benefit"/g) || []).length, size);
    assert.doesNotMatch(markup, /data-weekly-more/);
    assert.doesNotMatch(markup, /미확인 혜택 \d+건 · 현재 \d+건 표시/);
  }
});

test('selects at most four unseen benefits without the removed controls', () => {
  const weekly = { innerHTML: '' };
  const api = hooks({ '#weekly-summary': weekly, '#weekly-period': { textContent: '' } });
  api.authState.status = 'authenticated';
  const payload = validActivity();
  payload.weeklySummary.newEligibleCount = 300;
  payload.newEligibleBenefits = Array.from({ length: 278 }, (_, index) => ({ benefitId: index + 100, title: `지원 혜택 ${index + 1}`, newBadge: true }));
  api.homeActivityState.data = payload;
  api.homeActivityState.status = 'ready';
  api.renderWeeklySummary(payload, 'ready');
  const first = [...weekly.innerHTML.matchAll(/benefit-detail\.html\?id=(\d+)/g)].map((match) => match[1]);
  assert.equal(first.length, 4);
  assert.equal(new Set(first).size, 4);
  assert.doesNotMatch(weekly.innerHTML, /미확인 혜택 278건 · 현재 4건 표시|data-weekly-more/);
  assert.match(weekly.innerHTML, /href="benefit-recommend\.html">맞춤 혜택 더 보기<\/a>/);
  assert.match(weekly.innerHTML, />300건</);
});

test('shows HOME-01 closing soon details only for the matching HOME-02 deadline count', () => {
  const api = hooks();
  const payload = validActivity();
  payload.weeklySummary.closingSoonCount = 7;
  api.homeSummaryState.status = 'ready';
  api.homeSummaryState.data = {
    profileCompleted: true,
    eligibilityUpdating: false,
    closingSoon: Array.from({ length: 5 }, (_, index) => ({ benefitId: index + 1, title: `마감 혜택 ${index + 1}`, applyEnd: '2026-11-30' }))
  };
  api.weeklyActivityMarkup(payload);
  api.weeklyViewState.activeDetail = 'closingSoon';
  const markup = api.weeklyActivityMarkup(payload);
  assert.match(markup, /주간 집계 7건 · 서버가 제공한 상세 목록 5건 중 4건 표시/);
  assert.match(markup, /data-weekly-detail="new"/);
  assert.equal((markup.match(/class="benefit-summary__link weekly-new-benefit"/g) || []).length, 4);
  assert.match(markup, /benefit-detail\.html\?id=1/);
  assert.doesNotMatch(markup, /benefit-detail\.html\?id=5/);
});

test('shows a deadline-specific empty state for a zero server count', () => {
  const api = hooks();
  const payload = validActivity();
  payload.weeklySummary.closingSoonCount = 0;
  api.weeklyActivityMarkup(payload);
  api.weeklyViewState.activeDetail = 'closingSoon';
  assert.match(api.weeklyActivityMarkup(payload), /7일 이내 신청이 마감되는 혜택이 없어요/);
});

test('switches all weekly cards in both directions, including repeated clicks and zero counts', () => {
  const weekly = { innerHTML: '' };
  const api = hooks({ '#weekly-summary': weekly, '#weekly-period': { textContent: '' } });
  const payload = validActivity();
  payload.weeklySummary.closingSoonCount = 0;
  payload.weeklySummary.changedBenefitCount = 0;
  api.authState.status = 'authenticated';
  api.homeActivityState.data = payload;
  api.homeActivityState.status = 'ready';
  api.bindEvents();
  assert.equal(typeof api.listeners.click, 'function');
  const select = (detail) => {
    api.listeners.click({ target: { closest: (selector) => selector === '[data-weekly-detail]' ? { dataset: { weeklyDetail: detail } } : null } });
    assert.equal(api.weeklyViewState.activeDetail, detail);
    assert.equal((weekly.innerHTML.match(/class="weekly-item[^\"]* is-current"/g) || []).length, 1);
    assert.match(weekly.innerHTML, new RegExp(`data-weekly-detail="${detail}" aria-pressed="true"`));
  };
  api.renderWeeklySummary(payload, 'ready');
  assert.match(weekly.innerHTML, /benefit-detail\.html\?id=17&fromHomeActivity=1/);
  select('closingSoon');
  assert.match(weekly.innerHTML, /7일 이내 신청이 마감되는 혜택이 없어요/);
  assert.doesNotMatch(weekly.innerHTML, /benefit-detail\.html|맞춤 혜택 더 보기/);
  select('changed');
  assert.match(weekly.innerHTML, /이번 주 변경된 공고가 없어요/);
  select('changed');
  select('closingSoon');
  select('new');
  assert.match(weekly.innerHTML, /benefit-detail\.html\?id=17&fromHomeActivity=1/);
  assert.match(weekly.innerHTML, /맞춤 혜택 더 보기/);
});

test('distinguishes zero counts from unavailable weekly detail lists', () => {
  const api = hooks();
  const payload = validActivity();
  payload.weeklySummary.newEligibleCount = 0;
  payload.newEligibleBenefits = [];
  assert.match(api.weeklyActivityMarkup(payload), /이번 주 새로 해당된 혜택이 없어요/);
  payload.weeklySummary.newEligibleCount = 1;
  assert.match(api.weeklyActivityMarkup(payload), /아직 확인하지 않은 해당 혜택이 없어요/);
  api.weeklyViewState.activeDetail = 'closingSoon';
  assert.match(api.weeklyActivityMarkup(payload), /마감 상세 목록을 불러올 수 없어요/);
  payload.weeklySummary.closingSoonCount = 0;
  assert.match(api.weeklyActivityMarkup(payload), /7일 이내 신청이 마감되는 혜택이 없어요/);
  api.weeklyViewState.activeDetail = 'changed';
  assert.match(api.weeklyActivityMarkup(payload), /변경 공고 상세 목록은 제공되지 않아요/);
  payload.weeklySummary.changedBenefitCount = 0;
  assert.match(api.weeklyActivityMarkup(payload), /이번 주 변경된 공고가 없어요/);
});

test('renders HOME-02 checking, unauthenticated, and failed-authentication states', () => {
  const weekly = { innerHTML: '' };
  const period = { textContent: '' };
  const api = hooks({ '#weekly-summary': weekly, '#weekly-period': period });
  api.authState.status = 'checking';
  api.renderWeeklySummary(null, 'idle');
  assert.match(weekly.innerHTML, /인증 상태를 확인하는 중/);

  api.authState.status = 'unauthenticated';
  api.renderWeeklySummary(null, 'idle');
  assert.match(weekly.innerHTML, /로그인하면 이번 주 혜택 소식/);
  assert.match(weekly.innerHTML, /data-login-required/);

  api.authState.status = 'error';
  api.renderWeeklySummary(null, 'idle');
  assert.match(weekly.innerHTML, /인증 상태를 확인하지 못했어요/);
  assert.equal(period.textContent, '');
});

test('HOME-02 requests are authenticated and isolated from HOME-01 failures', async () => {
  const api = hooks();
  api.authState.status = 'authenticated';
  const paths = [];
  api.window.BokdeongiAuth = {
    authenticatedFetch: async (path) => {
      paths.push(path);
      return { ok: true, json: async () => validActivity() };
    }
  };
  api.homeSummaryState.status = 'error';
  await api.loadHomeActivity();
  assert.deepEqual(paths, ['/api/home/activity']);
  assert.equal(api.homeActivityState.status, 'ready');
  assert.equal(api.homeSummaryState.status, 'error');
});

test('HOME-02 does not request data while unauthenticated and supports independent retry state', async () => {
  const api = hooks();
  api.authState.status = 'unauthenticated';
  let requests = 0;
  api.window.BokdeongiAuth = { authenticatedFetch: async () => { requests += 1; throw new Error('unexpected request'); } };
  await api.loadHomeActivity();
  assert.equal(requests, 0);

  api.authState.status = 'authenticated';
  api.window.BokdeongiAuth.authenticatedFetch = async () => ({ ok: false, status: 503, json: async () => null });
  await api.loadHomeActivity();
  assert.equal(api.homeActivityState.status, 'error');
  assert.equal(api.homeSummaryState.status, 'idle');
  const markup = api.getStateMarkup('weekly', 'error');
  assert.match(markup, /data-retry-section="weekly"/);
  assert.match(source, /retry\.dataset\.retrySection === 'weekly'\) void loadHomeActivity\(\{ force: true \}\)/);
});

test('uses Asia/Seoul date parts for the initial calendar month across UTC month and year boundaries', () => {
  const api = hooks();
  const decemberBoundary = api.getSeoulDateParts(new Date('2026-11-30T15:30:00Z'));
  assert.equal(decemberBoundary.year, 2026);
  assert.equal(decemberBoundary.month, 12);
  assert.equal(decemberBoundary.day, 1);
  const yearBoundary = api.getSeoulDateParts(new Date('2025-12-31T15:30:00Z'));
  assert.equal(yearBoundary.year, 2026);
  assert.equal(yearBoundary.month, 1);
  assert.equal(yearBoundary.day, 1);
});

test('validates HOME-03 response period, event date and event type', () => {
  const api = hooks();
  assert.equal(api.isHomeCalendarResponse(validCalendar(), 2026, 11), true);
  assert.equal(api.isHomeCalendarResponse(validCalendar(2026, 10), 2026, 11), false);
  const invalidType = validCalendar();
  invalidType.events[0].eventType = 'UNKNOWN';
  assert.equal(api.isHomeCalendarResponse(invalidType, 2026, 11), false);
  const wrongMonth = validCalendar();
  wrongMonth.events[0].date = '2026-12-05';
  assert.equal(api.isHomeCalendarResponse(wrongMonth, 2026, 11), false);
  const invalidAlwaysCount = validCalendar(2026, 11, { alwaysCount: -1 });
  assert.equal(api.isHomeCalendarResponse(invalidAlwaysCount, 2026, 11), false);
});

test('renders server calendar event types, dates and real benefit detail links', () => {
  const dom = calendarDom();
  const api = hooks(dom.elements, dateAt('2026-11-05T03:00:00.000Z'));
  api.authState.status = 'authenticated';
  api.calendarState.displayedDate = new Date(2026, 10, 1);
  api.calendarState.selectedDate = '2026-11-05';
  api.calendarState.events = validCalendar().events;
  api.calendarState.alwaysCount = 0;
  api.calendarState.fallbackUsed = false;
  api.calendarState.status = 'ready';
  api.renderCalendar();

  assert.equal(dom.monthTitle.textContent, '2026년 11월');
  assert.match(dom.days.innerHTML, /data-calendar-date="2026-11-05"/);
  assert.match(dom.days.innerHTML, /has-event--start/);
  const todayParts = api.getSeoulDateParts();
  const todayKey = `${todayParts.year}-${String(todayParts.month).padStart(2, '0')}-${String(todayParts.day).padStart(2, '0')}`;
  assert.match(dom.days.innerHTML, new RegExp(`calendar-date--today[^>]*data-calendar-date="${todayKey}"`));
  assert.equal(dom.scheduleTitle.textContent, '11월 5일 일정');
  assert.match(dom.scheduleList.innerHTML, /신청 시작/);
  assert.match(dom.scheduleList.innerHTML, /benefit-detail\.html\?id=37/);
  assert.match(dom.scheduleList.innerHTML, /청년 월세 지원/);

  api.calendarState.selectedDate = '2026-11-12';
  api.renderCalendar();
  assert.match(dom.days.innerHTML, /class="calendar-date[^\"]*has-event--deadline"[^>]*data-calendar-date="2026-11-12"/);
  assert.match(dom.scheduleList.innerHTML, /class="schedule-item__type">신청 마감일<\/span>/);
  assert.match(dom.scheduleList.innerHTML, /benefit-detail\.html\?id=52/);
  api.calendarState.selectedDate = '2026-11-19';
  api.renderCalendar();
  assert.match(dom.scheduleList.innerHTML, /결과 발표/);
  assert.match(dom.scheduleList.innerHTML, /benefit-detail\.html\?id=73/);
});

test('shows server alwaysCount and fallbackUsed without inventing date events', () => {
  const dom = calendarDom();
  const api = hooks(dom.elements);
  api.authState.status = 'authenticated';
  api.calendarState.displayedDate = new Date(2026, 10, 1);
  api.calendarState.selectedDate = '2026-11-01';
  api.calendarState.events = [];
  api.calendarState.alwaysCount = 2;
  api.calendarState.fallbackUsed = true;
  api.calendarState.status = 'ready';
  api.renderCalendar();

  assert.match(dom.scheduleList.innerHTML, /등록된 일정이 없어요/);
  assert.doesNotMatch(dom.days.innerHTML, /has-event/);
  assert.match(dom.notices.innerHTML, /상시 신청 혜택 2건/);
  assert.match(dom.notices.innerHTML, /마감 임박 혜택/);
  assert.match(dom.notices.innerHTML, /대신 표시/);
});

test('requests the current HOME-03 month through authenticated API independently of other home sections', async () => {
  const api = hooks();
  api.authState.status = 'authenticated';
  api.calendarState.displayedDate = new Date(2026, 10, 1);
  const paths = [];
  api.window.BokdeongiAuth = {
    authenticatedFetch: async (path) => {
      paths.push(path);
      return calendarResponse(validCalendar());
    }
  };
  api.homeSummaryState.status = 'error';
  api.homeActivityState.status = 'ready';
  await api.loadHomeCalendar();

  assert.deepEqual(paths, ['/api/home/calendar?year=2026&month=11']);
  assert.equal(api.calendarState.status, 'ready');
  assert.equal(api.calendarState.events.length, 3);
  assert.equal(api.homeSummaryState.status, 'error');
  assert.equal(api.homeActivityState.status, 'ready');
});

test('month navigation requests adjacent months and crosses calendar years', async () => {
  const api = hooks();
  api.authState.status = 'authenticated';
  api.calendarState.displayedDate = new Date(2027, 0, 1);
  const paths = [];
  api.window.BokdeongiAuth = {
    authenticatedFetch: async (path) => {
      paths.push(path);
      const parsed = new URL(path, 'https://example.test');
      const year = Number(parsed.searchParams.get('year'));
      const month = Number(parsed.searchParams.get('month'));
      return calendarResponse(validCalendar(year, month, { events: [] }));
    }
  };

  await api.changeCalendarMonth(-1);
  assert.equal(api.calendarState.displayedDate.getFullYear(), 2026);
  assert.equal(api.calendarState.displayedDate.getMonth(), 11);
  assert.equal(api.calendarState.selectedDate, '2026-12-01');
  await api.changeCalendarMonth(1);
  assert.equal(api.calendarState.displayedDate.getFullYear(), 2027);
  assert.equal(api.calendarState.displayedDate.getMonth(), 0);
  assert.equal(api.calendarState.selectedDate, '2027-01-01');
  assert.deepEqual(paths, ['/api/home/calendar?year=2026&month=12', '/api/home/calendar?year=2027&month=1']);
});

test('does not call HOME-03 while unauthenticated and renders login guidance', async () => {
  const dom = calendarDom();
  const api = hooks(dom.elements);
  api.authState.status = 'unauthenticated';
  let requests = 0;
  api.window.BokdeongiAuth = { authenticatedFetch: async () => { requests += 1; throw new Error('unexpected request'); } };
  await api.loadHomeCalendar();
  api.renderCalendar();
  assert.equal(requests, 0);
  assert.match(dom.days.innerHTML, /로그인하면 관심 혜택과 신청 중인 혜택의 일정/);
  assert.match(dom.days.innerHTML, /data-login-required/);
  assert.ok(dom.navigation.every((button) => button.disabled));
});

test('shows independent loading and retryable error states for HOME-03', async () => {
  const dom = calendarDom();
  const api = hooks(dom.elements);
  api.authState.status = 'authenticated';
  api.window.BokdeongiAuth = {
    authenticatedFetch: async () => ({ ok: false, status: 503, json: async () => null })
  };
  const pending = new Promise(() => {});
  api.window.BokdeongiAuth.authenticatedFetch = async () => pending;
  const loading = api.loadHomeCalendar();
  assert.match(dom.days.innerHTML, /신청 일정을 불러오는 중/);
  assert.ok(dom.navigation.every((button) => !button.disabled));
  api.window.BokdeongiAuth.authenticatedFetch = async () => ({ ok: false, status: 503, json: async () => null });
  api.calendarState.requestId += 1;
  api.calendarState.status = 'idle';
  await api.loadHomeCalendar({ force: true });
  assert.equal(api.calendarState.status, 'error');
  assert.match(dom.days.innerHTML, /신청 일정을 불러오지 못했어요/);
  assert.match(dom.days.innerHTML, /data-retry-section="calendar"/);
  assert.equal(api.homeSummaryState.status, 'idle');
  assert.equal(api.homeActivityState.status, 'idle');
  void loading;
});

test('ignores a late response from a previously selected calendar month', async () => {
  const api = hooks();
  api.authState.status = 'authenticated';
  api.calendarState.displayedDate = new Date(2026, 0, 1);
  const pending = [];
  api.window.BokdeongiAuth = {
    authenticatedFetch: (path) => new Promise((resolve) => pending.push({ path, resolve }))
  };

  const january = api.loadHomeCalendar({ force: true });
  api.calendarState.displayedDate = new Date(2026, 1, 1);
  const february = api.loadHomeCalendar({ force: true });
  pending[1].resolve(calendarResponse(validCalendar(2026, 2, { events: [] })));
  await february;
  pending[0].resolve(calendarResponse(validCalendar(2026, 1)));
  await january;

  assert.equal(api.calendarState.status, 'ready');
  assert.equal(api.calendarState.displayedDate.getMonth(), 1);
  assert.equal(api.calendarState.events.length, 0);
});
