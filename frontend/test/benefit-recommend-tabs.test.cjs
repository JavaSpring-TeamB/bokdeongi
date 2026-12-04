const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'benefit-recommend.js'), 'utf8');

class Element {
  constructor(tag = 'div') {
    this.tag = tag;
    this.children = [];
    this.dataset = {};
    this.listeners = new Map();
    this.attributes = new Map();
    this.textContent = '';
    this.hidden = false;
    this.disabled = false;
    this.isConnected = true;
    this.classList = { toggle() {} };
    this.selectedValue = '';
  }

  get options() { return this.tag === 'select' ? this.children : undefined; }
  get value() { return this.selectedValue; }
  set value(value) {
    this.selectedValue = this.tag === 'select' && !this.options.some((option) => option.value === value)
      ? '' : value;
  }
  append(...nodes) {
    nodes.forEach((node) => this.children.push(...(node.tag === 'fragment' ? node.children : [node])));
  }
  replaceChildren(...nodes) { this.children = []; this.append(...nodes); }
  setAttribute(name, value) { this.attributes.set(name, value); }
  addEventListener(name, listener) { this.listeners.set(name, listener); }
  dispatch(name, event = {}) { this.listeners.get(name)?.({ target: this, ...event }); }
  focus() {}
  scrollIntoView() {}
}

function payload(tab, counts, filters = { regions: ['부산광역시'], fields: ['주거'] }) {
  const totalElements = counts[tab];
  return {
    tab, sort: 'RECOMMENDED', page: 0, size: 6, totalElements,
    totalPages: Math.ceil(totalElements / 6), counts, updating: false, filters,
    items: totalElements ? [{}] : []
  };
}

function ok(data) { return { ok: true, status: 200, async json() { return data; } }; }
function settle() { return new Promise((resolve) => setImmediate(resolve)); }
function params(url) { return new URL(url, 'https://example.test').searchParams; }
function chips(page) {
  return page.elements.get('[data-hashtag-list]').children.filter((child) => child.className === 'recommend-hashtag-chip');
}

function harness({ profile = { sidoName: '부산광역시' }, tags = [], reply, hashtagReply } = {}) {
  const elements = new Map();
  const requests = [];
  const domListeners = new Map();
  const windowListeners = new Map();
  const timers = new Map();
  let nextTimerId = 0;
  let authenticationState = 'authenticated';
  const tabs = ['eligible', 'conditional', 'near-miss'].map((key) => {
    const element = new Element('button');
    element.dataset.statusTab = key;
    elements.set(`[data-status-tab="${key}"]`, element);
    elements.set(`[data-tab-count="${key}"]`, new Element());
    return element;
  });
  for (const key of ['region', 'category', 'sort']) {
    const select = new Element('select');
    select.append(Object.assign(new Element('option'), { value: '' }));
    if (key === 'sort') {
      for (const value of ['recommended', 'deadline', 'amount', 'easy']) {
        select.append(Object.assign(new Element('option'), { value }));
      }
    }
    elements.set(`[data-filter="${key}"]`, select);
  }
  for (const selector of ['#recommend-results', '[data-result-count]', '[data-recommend-update-status]',
    '[data-recommend-list]', '[data-recommend-pagination]', '[data-banner-prefix]', '[data-banner-emphasis]',
    '[data-banner-suffix]', '[data-banner-description]', '.recommend-hashtags',
    '[data-hashtag-list]']) elements.set(selector, new Element());

  const document = {
    body: { dataset: {} },
    addEventListener(name, listener) { domListeners.set(name, listener); },
    querySelector(selector) { return elements.get(selector) || null; },
    querySelectorAll(selector) { return selector === '[data-status-tab]' ? tabs : []; },
    createElement(tag) { return new Element(tag); },
    createDocumentFragment() { return new Element('fragment'); }
  };
  const counts = { ELIGIBLE: 61, CONDITIONAL: 52, NEAR_MISS: 10 };
  const auth = {
    getAuthenticationState() { return authenticationState; },
    async getCsrfToken() { return { headerName: 'X-CSRF', token: 'test' }; },
    async authenticatedFetch(url, options) {
      requests.push({ url, options });
      if (url === '/api/me/profile') return ok(profile);
      if (url === '/api/me/profile/answers') return ok([]);
      if (url.startsWith('/api/benefits/recommended/hashtags')) {
        return hashtagReply ? hashtagReply(url) : ok({ updating: false, tags });
      }
      if (reply) return reply(url, options);
      return ok(payload(params(url).get('tab'), counts));
    }
  };
  const window = {
    BokdeongiAuth: auth,
    setTimeout(callback, delay) { const id = ++nextTimerId; timers.set(id, { callback, delay }); return id; },
    clearTimeout(id) { timers.delete(id); },
    addEventListener(name, listener) { windowListeners.set(name, listener); }
  };
  const instrumented = source.replace(/\}\)\(\);\s*$/, `
    createCard = () => document.createElement('article');
    globalThis.__hooks = { queryState, activateTab, loadSelectedTab, loadProfileRegionDefault,
      loadHashtags, setupFilters, movePage, submitSelectedAnswers, questionSelections, requestKey };
  })();`);
  const context = vm.createContext({ console, document, window, URLSearchParams, Set, Map, Object, Number, Array });
  vm.runInContext(instrumented, context);
  return {
    elements, requests, hooks: context.__hooks,
    timers,
    async tick() {
      const next = timers.entries().next().value;
      if (!next) return;
      timers.delete(next[0]);
      await next[1].callback();
      await settle();
    },
    select: (key) => elements.get(`[data-filter="${key}"]`),
    recommended: () => requests.filter((request) => request.url.startsWith('/api/benefits/recommended?')),
    hashtags: () => requests.filter((request) => request.url.startsWith('/api/benefits/recommended/hashtags')),
    enter() { domListeners.get('DOMContentLoaded')(); },
    authEvent(status, accountChanged = false) {
      authenticationState = status;
      windowListeners.get('bokdeongi:auth-state-change')({ detail: { status, accountChanged } });
    },
    pageShow(persisted = true) { windowListeners.get('pageshow')({ persisted }); },
    pageHide() { windowListeners.get('pagehide')(); }
  };
}

test('initial profile region is shown and sent; a fresh page applies it again', async () => {
  for (let i = 0; i < 2; i++) {
    const page = harness();
    page.enter();
    await settle();
    assert.equal(page.select('region').value, '부산광역시');
    assert.equal(params(page.recommended()[0].url).get('region'), '부산광역시');
    assert.equal(params(page.hashtags()[0].url).get('region'), '부산광역시');
    assert.equal(page.hashtags().length, 1);
    assert.equal(page.elements.get('[data-tab-count="eligible"]').textContent, '(61)');
  }
  const withoutRegion = harness({ profile: { sidoName: null } });
  withoutRegion.enter();
  await settle();
  assert.equal(withoutRegion.select('region').value, '');
  assert.equal(params(withoutRegion.recommended()[0].url).has('region'), false);
  assert.equal(params(withoutRegion.hashtags()[0].url).has('region'), false);
});

test('tab cycle preserves region, field, hashtag, sort and response counts', async () => {
  const page = harness();
  await page.hooks.loadProfileRegionDefault();
  await settle();
  page.hooks.queryState.field = '주거';
  page.hooks.queryState.hashtag = '청년';
  page.hooks.queryState.sort = 'DEADLINE';
  for (const tab of ['conditional', 'near-miss', 'eligible']) {
    page.hooks.activateTab(tab);
    await settle();
  }
  assert.deepEqual(page.recommended().map(({ url }) => params(url).get('tab')),
    ['ELIGIBLE', 'CONDITIONAL', 'NEAR_MISS', 'ELIGIBLE']);
  for (const { url } of page.recommended().slice(1)) {
    const query = params(url);
    assert.equal(query.get('region'), '부산광역시');
    assert.equal(query.get('field'), '주거');
    assert.equal(query.get('hashtag'), '청년');
    assert.equal(query.get('sort'), 'DEADLINE');
    assert.equal(query.get('page'), '0');
  }
  assert.equal(page.select('region').value, '부산광역시');
  assert.equal(page.select('category').value, '주거');
  assert.equal(page.select('sort').value, 'deadline');
  assert.equal(page.elements.get('[data-tab-count="conditional"]').textContent, '(52)');
});

test('manual region and field changes survive tabs, including all regions', async () => {
  const page = harness();
  page.hooks.setupFilters();
  await page.hooks.loadProfileRegionDefault();
  await settle();
  page.select('region').value = '부산광역시';
  page.select('region').dispatch('change');
  await settle();
  page.select('category').value = '주거';
  page.select('category').dispatch('change');
  await settle();
  page.hooks.activateTab('conditional');
  await settle();
  let query = params(page.recommended().at(-1).url);
  assert.equal(query.get('region'), '부산광역시');
  assert.equal(query.get('field'), '주거');
  page.select('region').value = '';
  page.select('region').dispatch('change');
  await settle();
  page.hooks.activateTab('near-miss');
  await settle();
  query = params(page.recommended().at(-1).url);
  assert.equal(query.has('region'), false);
  assert.equal(query.get('field'), '주거');
});

test('region, field and clicked hashtag remain combined across tabs', async () => {
  const page = harness({ tags: [{ name: '청년', eligibleCount: 2, conditionalCount: 1, totalCount: 3 }] });
  page.hooks.setupFilters();
  await page.hooks.loadProfileRegionDefault();
  await page.hooks.loadHashtags();
  await settle();
  page.select('category').value = '주거';
  page.select('category').dispatch('change');
  await settle();
  page.elements.get('[data-hashtag-list]').children[0].dispatch('click');
  await settle();
  page.hooks.activateTab('conditional');
  await settle();
  page.hooks.activateTab('near-miss');
  await settle();
  for (const { url } of page.recommended().slice(-3)) {
    const query = params(url);
    assert.equal(query.get('region'), '부산광역시');
    assert.equal(query.get('field'), '주거');
    assert.equal(query.get('hashtag'), '청년');
  }
  assert.equal(page.hashtags().length, 2);
  assert.equal(params(page.hashtags()[1].url).get('field'), '주거');
  assert.equal(params(page.hashtags()[1].url).has('hashtag'), false);
  assert.equal(page.elements.get('[data-hashtag-list]').children[0].attributes.get('aria-pressed'), 'true');
});

test('missing tab options keep selected filters and zero-result state', async () => {
  const counts = { ELIGIBLE: 3, CONDITIONAL: 0, NEAR_MISS: 1 };
  const page = harness({ reply: (url) => ok(payload(params(url).get('tab'), counts, { regions: [], fields: [] })) });
  await page.hooks.loadProfileRegionDefault();
  await settle();
  page.hooks.queryState.field = '주거';
  page.hooks.activateTab('conditional');
  await settle();
  assert.equal(page.select('region').value, '부산광역시');
  assert.equal(page.select('category').value, '주거');
  assert.equal(page.select('region').options.some((option) => option.value === '부산광역시'), true);
  assert.equal(page.select('category').options.some((option) => option.value === '주거'), true);
  assert.equal(page.elements.get('[data-result-count]').textContent, '0');
  assert.equal(page.elements.get('[data-recommend-list]').children[0].children[0].textContent,
    '현재 확인이 필요한 조건부 혜택이 없어요.');
  page.hooks.activateTab('near-miss');
  await settle();
  assert.equal(params(page.recommended().at(-1).url).get('field'), '주거');
  assert.equal(page.elements.get('[data-tab-count="eligible"]').textContent, '(3)');
});

test('later tab response wins when requests resolve in reverse order', async () => {
  const pending = new Map();
  const page = harness({ reply: (url) => new Promise((resolve) => pending.set(params(url).get('tab'), resolve)) });
  page.hooks.activateTab('conditional');
  page.hooks.activateTab('near-miss');
  pending.get('NEAR_MISS')(ok(payload('NEAR_MISS', { ELIGIBLE: 4, CONDITIONAL: 2, NEAR_MISS: 1 })));
  await settle();
  pending.get('CONDITIONAL')(ok(payload('CONDITIONAL', { ELIGIBLE: 900, CONDITIONAL: 800, NEAR_MISS: 700 })));
  await settle();
  assert.equal(page.elements.get('[data-tab-count="eligible"]').textContent, '(4)');
  assert.equal(page.elements.get('[data-tab-count="near-miss"]').textContent, '(1)');
  assert.equal(page.hooks.queryState.tab, 'NEAR_MISS');
});

test('pagination and sort changes keep filters while resetting page appropriately', async () => {
  const page = harness({ reply: (url) => {
    const tab = params(url).get('tab');
    const result = payload(tab, { ELIGIBLE: 13, CONDITIONAL: 8, NEAR_MISS: 7 });
    result.page = Number(params(url).get('page'));
    return ok(result);
  } });
  page.hooks.setupFilters();
  await page.hooks.loadProfileRegionDefault();
  await settle();
  page.hooks.movePage(1);
  await settle();
  assert.equal(params(page.recommended().at(-1).url).get('page'), '1');
  page.hooks.activateTab('conditional');
  await settle();
  assert.equal(params(page.recommended().at(-1).url).get('page'), '0');
  page.select('sort').value = 'amount';
  page.select('sort').dispatch('change');
  await settle();
  const query = params(page.recommended().at(-1).url);
  assert.equal(query.get('sort'), 'AMOUNT');
  assert.equal(page.select('sort').value, 'amount');
  assert.equal(query.get('page'), '0');
  assert.equal(query.get('region'), '부산광역시');
});

test('saving an additional answer refreshes counts with the current filters', async () => {
  let saved = false;
  const page = harness({ reply: (url, options) => {
    if (url === '/api/me/answers') {
      saved = true;
      return ok({ answers: { housing_check: 'Y' }, benefit: null });
    }
    const counts = saved
      ? { ELIGIBLE: 62, CONDITIONAL: 51, NEAR_MISS: 10 }
      : { ELIGIBLE: 61, CONDITIONAL: 52, NEAR_MISS: 10 };
    return ok(payload(params(url).get('tab'), counts));
  } });
  await page.hooks.loadProfileRegionDefault();
  await settle();
  page.hooks.activateTab('conditional');
  await settle();
  const item = { benefitId: 17, checks: [{ type: 'QUESTION', questionKey: 'housing_check', text: '해당하나요?' }] };
  page.hooks.questionSelections.set('17:housing_check:0', 'Y');
  await page.hooks.submitSelectedAnswers(item, 0, { status: new Element(), update() {} });
  await settle();
  const answerRequest = page.requests.find(({ url }) => url === '/api/me/answers');
  assert.deepEqual(JSON.parse(answerRequest.options.body), { answers: { housing_check: 'Y' }, benefitId: 17 });
  assert.equal(params(page.recommended().at(-1).url).get('region'), '부산광역시');
  assert.equal(params(page.recommended().at(-1).url).get('tab'), 'CONDITIONAL');
  assert.equal(page.elements.get('[data-tab-count="eligible"]').textContent, '(62)');
  assert.equal(page.elements.get('[data-tab-count="conditional"]').textContent, '(51)');
  assert.equal(page.hashtags().length, 2);
});

test('personal totals show 29 plus 2 as 31; zero tags remain clickable in near-miss', async () => {
  const page = harness({ tags: [
    { name: '주거', eligibleCount: 29, conditionalCount: 2, totalCount: 31 },
    { name: '교통', eligibleCount: 0, conditionalCount: 0, totalCount: 0 }
  ] });
  page.enter();
  await settle();
  assert.deepEqual(chips(page).map((chip) => chip.textContent), ['#주거 31', '#교통']);
  assert.equal(chips(page)[0].attributes.get('aria-label'), '#주거, 나의 맞춤 혜택 31건');
  chips(page)[1].dispatch('click');
  await settle();
  page.hooks.activateTab('near-miss');
  await settle();
  assert.equal(params(page.recommended().at(-1).url).get('hashtag'), '교통');
  assert.equal(params(page.recommended().at(-1).url).get('tab'), 'NEAR_MISS');
  assert.equal(chips(page)[1].attributes.get('aria-pressed'), 'true');
  assert.equal(page.hashtags().length, 1);
});

test('region and field refresh counts; tab, hashtag, sort and page do not', async () => {
  const page = harness({ tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 1, totalCount: 2 }] });
  page.enter();
  await settle();
  page.select('region').append(Object.assign(new Element('option'), { value: '서울특별시' }));
  page.select('region').value = '서울특별시';
  page.select('region').dispatch('change');
  await settle();
  page.select('category').value = '주거';
  page.select('category').dispatch('change');
  await settle();
  assert.equal(page.hashtags().length, 3);
  assert.deepEqual([...params(page.hashtags().at(-1).url).entries()], [
    ['region', '서울특별시'], ['field', '주거']
  ]);
  const countRequests = page.hashtags().length;
  page.hooks.activateTab('conditional');
  await settle();
  chips(page)[0].dispatch('click');
  await settle();
  chips(page)[0].dispatch('click');
  await settle();
  page.select('sort').value = 'amount';
  page.select('sort').dispatch('change');
  await settle();
  page.hooks.movePage(1);
  await settle();
  assert.equal(page.hashtags().length, countRequests);
  assert.equal(chips(page)[0].textContent, '#주거 2');
  page.select('region').value = '';
  page.select('region').dispatch('change');
  await settle();
  page.select('category').value = '';
  page.select('category').dispatch('change');
  await settle();
  assert.deepEqual([...params(page.hashtags().at(-1).url).entries()], []);
});

test('duplicate requests are skipped and an older filter response cannot overwrite newer counts', async () => {
  const pending = new Map();
  const page = harness({ hashtagReply: (url) => new Promise((resolve) => pending.set(url, resolve)) });
  const first = page.hooks.loadHashtags();
  await page.hooks.loadHashtags();
  assert.equal(page.hashtags().length, 1);
  page.hooks.queryState.region = '부산광역시';
  const second = page.hooks.loadHashtags();
  const newer = page.hashtags().at(-1).url;
  pending.get(newer)(ok({ updating: false, tags: [
    { name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }
  ] }));
  await second;
  pending.get(page.hashtags()[0].url)(ok({ updating: false, tags: [
    { name: '주거', eligibleCount: 99, conditionalCount: 0, totalCount: 99 }
  ] }));
  await first;
  assert.equal(chips(page)[0].textContent, '#주거 1');
  assert.equal(page.hashtags().length, 2);
});

test('updating shows provisional counts and automatically loads finalized counts', async () => {
  let updating = true;
  const page = harness({
    hashtagReply: () => ok({ updating, tags: [{ name: '주거', eligibleCount: 29, conditionalCount: 2, totalCount: 31 }] }),
    reply: (url) => ok({ ...payload(params(url).get('tab'),
      { ELIGIBLE: 1, CONDITIONAL: 1, NEAR_MISS: 0 }), updating })
  });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 31');
  const status = page.elements.get('[data-recommend-update-status]');
  assert.equal(status.hidden, false);
  assert.match(status.children[0].textContent, /잠정적인 집계예요/);
  assert.equal(status.children.length, 1);
  assert.equal(page.elements.get('[data-hashtag-list]').children.length, 1);
  updating = false;
  await page.tick();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 31');
  assert.equal(page.hashtags().length, 2);
  assert.equal(page.recommended().length, 2);
  assert.equal(status.hidden, true);
});

test('manual refresh reports network failure and allows another attempt', async () => {
  let failRefresh = false;
  let updating = true;
  const page = harness({
    tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }],
    reply: (url) => failRefresh
      ? Promise.reject(new Error('network'))
      : ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 1, CONDITIONAL: 0, NEAR_MISS: 0 }), updating })
  });
  page.enter();
  await settle();
  const status = page.elements.get('[data-recommend-update-status]');
  for (let i = 0; i < 10; i++) await page.tick();
  const button = status.children[1];
  failRefresh = true;
  button.dispatch('click');
  button.dispatch('click');
  await settle();
  assert.equal(page.recommended().length, 12);
  assert.match(status.children[0].textContent, /네트워크 상태를 확인하고 다시 시도해 주세요/);
  assert.equal(status.children[1].textContent, '다시 확인');
  assert.equal(status.hidden, false);
  failRefresh = false;
  updating = false;
  status.children[1].dispatch('click');
  await settle();
  assert.equal(status.hidden, true);
});

test('hashtag updating alone keeps chips and uses the shared status area', async () => {
  const page = harness({
    hashtagReply: () => ok({ updating: true, tags: [
      { name: '주거', eligibleCount: 2, conditionalCount: 0, totalCount: 2 }
    ] }),
    reply: (url) => ok(payload(params(url).get('tab'), { ELIGIBLE: 2, CONDITIONAL: 0, NEAR_MISS: 0 }))
  });
  page.enter();
  await settle();
  const status = page.elements.get('[data-recommend-update-status]');
  assert.equal(status.hidden, false);
  assert.match(status.children[0].textContent, /잠정적인 집계예요/);
  assert.equal(status.children.length, 1);
  assert.deepEqual(chips(page).map((chip) => chip.textContent), ['#주거 2']);
  assert.equal(page.elements.get('[data-hashtag-list]').children.length, 1);
});

test('a later recommendation updating response preserves finalized hashtag counts', async () => {
  let resolveRecommendation;
  const page = harness({
    tags: [{ name: '주거', eligibleCount: 3, conditionalCount: 3, totalCount: 6 }],
    reply: () => new Promise((resolve) => { resolveRecommendation = resolve; })
  });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  resolveRecommendation(ok({ ...payload('ELIGIBLE', { ELIGIBLE: 3, CONDITIONAL: 3, NEAR_MISS: 0 }), updating: true }));
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  const notice = page.elements.get('[data-recommend-update-status]').children[0].textContent;
  assert.match(notice, /맞춤 혜택을 업데이트하고 있어요/);
  assert.doesNotMatch(notice, /해시태그 건수/);
});

test('a later finalized hashtag response shows counts while recommendations update', async () => {
  let resolveHashtags;
  const page = harness({
    hashtagReply: () => new Promise((resolve) => { resolveHashtags = resolve; }),
    reply: (url) => ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 3, CONDITIONAL: 3, NEAR_MISS: 0 }), updating: true })
  });
  page.enter();
  await settle();
  resolveHashtags(ok({ updating: false, tags: [
    { name: '주거', eligibleCount: 3, conditionalCount: 3, totalCount: 6 }
  ] }));
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  assert.doesNotMatch(page.elements.get('[data-recommend-update-status]').children[0].textContent,
    /해시태그 건수/);
});

test('ready counts do not start automatic checks', async () => {
  const page = harness({ tags: [{ name: '주거', eligibleCount: 3, conditionalCount: 3, totalCount: 6 }] });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  assert.equal(page.timers.size, 0);
  assert.equal(page.elements.get('[data-recommend-update-status]').hidden, true);
});

test('an updating zero-count hashtag remains clickable without a number', async () => {
  const page = harness({ hashtagReply: () => ok({ updating: true, tags: [
    { name: '주거', eligibleCount: 0, conditionalCount: 0, totalCount: 0 }
  ] }) });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거');
  chips(page)[0].dispatch('click');
  await settle();
  assert.equal(params(page.recommended().at(-1).url).get('hashtag'), '주거');
});

test('automatic checks show finalized counts and refresh the current list once', async () => {
  let updating = true;
  const page = harness({
    hashtagReply: () => ok({ updating, tags: [{ name: '주거', eligibleCount: 3, conditionalCount: 3, totalCount: 6 }] }),
    reply: (url) => ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 3, CONDITIONAL: 3, NEAR_MISS: 0 }), updating })
  });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  assert.equal([...page.timers.values()][0].delay, 3000);
  updating = false;
  await page.tick();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  assert.equal(page.hashtags().length, 2);
  assert.equal(page.recommended().length, 2);
  assert.equal(page.timers.size, 0);
  assert.equal(page.elements.get('[data-recommend-update-status]').hidden, true);
});

test('a finalized recommendation still waits for finalized hashtag counts', async () => {
  let hashtagUpdating = true;
  const page = harness({
    hashtagReply: () => ok({ updating: hashtagUpdating, tags: [{ name: '주거', eligibleCount: 2, conditionalCount: 0, totalCount: 2 }] }),
    reply: (url) => ok(payload(params(url).get('tab'), { ELIGIBLE: 2, CONDITIONAL: 0, NEAR_MISS: 0 }))
  });
  page.enter();
  await settle();
  await page.tick();
  assert.equal(chips(page)[0].textContent, '#주거 2');
  assert.equal(page.recommended().length, 1);
  hashtagUpdating = false;
  await page.tick();
  assert.equal(chips(page)[0].textContent, '#주거 2');
  assert.equal(page.recommended().length, 2);
});

test('automatic checks stop after ten attempts and leave manual refresh available', async () => {
  const page = harness({
    hashtagReply: () => ok({ updating: true, tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }] })
  });
  page.enter();
  await settle();
  const initialRequests = page.hashtags().length;
  for (let i = 0; i < 10; i++) await page.tick();
  assert.equal(page.hashtags().length, initialRequests + 10);
  assert.equal(page.timers.size, 0);
  assert.equal(chips(page)[0].textContent, '#주거 1');
  assert.match(page.elements.get('[data-recommend-update-status]').children[0].textContent,
    /최신 혜택 정보를 아직 확인하지 못했어요/);
  assert.equal(page.elements.get('[data-recommend-update-status]').children[1].textContent, '다시 확인');
});

test('a failed automatic check stops and does not turn failure into zero counts', async () => {
  let calls = 0;
  const page = harness({
    hashtagReply: () => ++calls === 1
      ? ok({ updating: true, tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }] })
      : { ok: false, status: 503 },
    reply: (url) => ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 1, CONDITIONAL: 0, NEAR_MISS: 0 }), updating: true })
  });
  page.enter();
  await settle();
  const initialRequests = page.hashtags().length;
  await page.tick();
  assert.equal(page.timers.size, 0);
  assert.equal(page.hashtags().length, initialRequests + 1);
  assert.equal(chips(page)[0].textContent, '#주거');
  assert.match(page.elements.get('[data-recommend-update-status]').children[0].textContent, /불러오지 못했어요/);
});

test('recommendation-only updating checks the recommendation without duplicate hashtag requests', async () => {
  let updating = true;
  const page = harness({
    tags: [{ name: '주거', eligibleCount: 3, conditionalCount: 3, totalCount: 6 }],
    reply: (url) => ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 3, CONDITIONAL: 3, NEAR_MISS: 0 }), updating })
  });
  page.enter();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 6');
  await page.tick();
  assert.equal(page.hashtags().length, 1);
  assert.equal(page.recommended().length, 2);
  assert.equal(chips(page)[0].textContent, '#주거 6');
  updating = false;
  await page.tick();
  assert.equal(page.hashtags().length, 2);
  assert.equal(chips(page)[0].textContent, '#주거 6');
  assert.equal(page.timers.size, 0);
});

test('filter changes, logout and page exit cancel prior checks', async () => {
  const page = harness({ hashtagReply: () => ok({ updating: true, tags: [
    { name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }
  ] }) });
  page.enter();
  await settle();
  assert.equal(page.timers.size, 1);
  page.select('category').value = '주거';
  page.select('category').dispatch('change');
  await settle();
  assert.equal(page.timers.size, 1);
  assert.equal(params(page.hashtags().at(-1).url).get('field'), '주거');
  page.authEvent('unauthenticated');
  assert.equal(page.timers.size, 0);
  page.authEvent('authenticated', true);
  await settle();
  assert.equal(page.timers.size, 1);
  page.pageHide();
  assert.equal(page.timers.size, 0);
});

test('manual refresh cancels the scheduled check and keeps current filters', async () => {
  let updating = true;
  const page = harness({
    hashtagReply: () => ok({ updating, tags: [{ name: '주거', eligibleCount: 2, conditionalCount: 1, totalCount: 3 }] }),
    reply: (url) => ok({ ...payload(params(url).get('tab'), { ELIGIBLE: 2, CONDITIONAL: 1, NEAR_MISS: 0 }), updating })
  });
  page.enter();
  await settle();
  page.hooks.activateTab('conditional');
  await settle();
  page.select('sort').value = 'amount';
  page.select('sort').dispatch('change');
  await settle();
  for (let i = 0; i < 10; i++) await page.tick();
  updating = false;
  page.elements.get('[data-recommend-update-status]').children[1].dispatch('click');
  await settle();
  assert.equal(page.timers.size, 0);
  assert.equal(chips(page)[0].textContent, '#주거 3');
  assert.equal(params(page.recommended().at(-1).url).get('tab'), 'CONDITIONAL');
  assert.equal(params(page.recommended().at(-1).url).get('sort'), 'AMOUNT');
});

test('an old automatic response cannot replace a newer filter response', async () => {
  let resolveOld;
  let oldStarted = false;
  const page = harness({
    hashtagReply: (url) => {
      if (params(url).get('region') === '부산광역시' && !oldStarted) {
        oldStarted = true;
        return ok({ updating: true, tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }] });
      }
      if (params(url).get('region') === '부산광역시') return new Promise((resolve) => { resolveOld = resolve; });
      return ok({ updating: false, tags: [{ name: '서울', eligibleCount: 2, conditionalCount: 0, totalCount: 2 }] });
    },
    reply: (url) => ok({ ...payload(params(url).get('tab'),
      { ELIGIBLE: 1, CONDITIONAL: 0, NEAR_MISS: 0 }),
      updating: params(url).get('region') === '부산광역시' })
  });
  page.enter();
  await settle();
  const check = page.tick();
  await settle();
  assert.equal(chips(page)[0].textContent, '#주거 1');
  page.select('region').append(Object.assign(new Element('option'), { value: '서울특별시' }));
  page.select('region').value = '서울특별시';
  page.select('region').dispatch('change');
  await settle();
  resolveOld(ok({ updating: false, tags: [{ name: '옛 지역', eligibleCount: 99, conditionalCount: 0, totalCount: 99 }] }));
  await check;
  assert.deepEqual(chips(page).map((chip) => chip.textContent), ['#서울 2']);
  assert.equal(page.timers.size, 0);
});

test('loading, failure, malformed data and empty tags are distinct from a known zero', async () => {
  let resolveFirst;
  let outcome = () => new Promise((resolve) => { resolveFirst = resolve; });
  const page = harness({ hashtagReply: () => outcome() });
  const first = page.hooks.loadHashtags();
  const status = page.elements.get('[data-recommend-update-status]');
  assert.match(status.children[0].textContent, /불러오는 중/);
  assert.equal(page.elements.get('[data-hashtag-list]').children.length, 0);
  resolveFirst({ ok: false, status: 503 });
  await first;
  assert.match(status.children[0].textContent, /불러오지 못했어요/);
  assert.equal(chips(page).length, 0);
  outcome = () => ok({ updating: false, tags: [
    { name: '주거', eligibleCount: 1, conditionalCount: 1, totalCount: 99 }
  ] });
  await page.hooks.loadHashtags({ force: true });
  assert.match(status.children[0].textContent, /응답을 확인하지 못했어요/);
  outcome = () => ok({ updating: false, tags: [] });
  await page.hooks.loadHashtags({ force: true });
  assert.equal(status.hidden, true);
  assert.match(page.elements.get('[data-hashtag-list]').children[0].textContent, /사용할 수 있는 해시태그가 없어요/);
});

test('logout clears personal counts and an old account response cannot overwrite a new account', async () => {
  let firstResolve;
  let nextAccount = false;
  const page = harness({ hashtagReply: () => nextAccount
    ? ok({ updating: false, tags: [{ name: '새 계정', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }] })
    : new Promise((resolve) => { firstResolve = resolve; }) });
  page.enter();
  await settle();
  assert.equal(page.hashtags().length, 1);
  page.authEvent('unauthenticated');
  assert.equal(page.elements.get('.recommend-hashtags').hidden, true);
  assert.equal(page.elements.get('[data-hashtag-list]').children.length, 0);
  nextAccount = true;
  page.authEvent('authenticated', true);
  await settle();
  firstResolve(ok({ updating: false, tags: [
    { name: '옛 계정', eligibleCount: 99, conditionalCount: 0, totalCount: 99 }
  ] }));
  await settle();
  assert.deepEqual(chips(page).map((chip) => chip.textContent), ['#새 계정 1']);
  assert.equal(page.hashtags().length, 2);
});

test('returning from a profile page refreshes the profile region and personal counts', async () => {
  const profile = { sidoName: '부산광역시' };
  const page = harness({ profile, tags: [{ name: '주거', eligibleCount: 1, conditionalCount: 0, totalCount: 1 }] });
  page.enter();
  await settle();
  profile.sidoName = '서울특별시';
  page.pageShow();
  await settle();
  assert.equal(page.select('region').value, '서울특별시');
  assert.equal(params(page.hashtags().at(-1).url).get('region'), '서울특별시');
  assert.equal(params(page.recommended().at(-1).url).get('region'), '서울특별시');
  assert.equal(page.hashtags().length, 2);
});

test('answer save invalidates a same-filter count request that started before the answer', async () => {
  let resolveOld;
  let calls = 0;
  const page = harness({
    hashtagReply: () => ++calls === 1
      ? new Promise((resolve) => { resolveOld = resolve; })
      : ok({ updating: false, tags: [
        { name: '주거', eligibleCount: 2, conditionalCount: 1, totalCount: 3 }
      ] }),
    reply: (url) => url === '/api/me/answers'
      ? ok({ answers: { housing_check: 'Y' }, benefit: null })
      : ok(payload(params(url).get('tab'), { ELIGIBLE: 2, CONDITIONAL: 1, NEAR_MISS: 0 }))
  });
  page.enter();
  await settle();
  page.hooks.activateTab('conditional');
  await settle();
  const item = { benefitId: 17, checks: [{ type: 'QUESTION', questionKey: 'housing_check', text: '해당하나요?' }] };
  page.hooks.questionSelections.set('17:housing_check:0', 'Y');
  await page.hooks.submitSelectedAnswers(item, 0, { status: new Element(), update() {} });
  await settle();
  resolveOld(ok({ updating: false, tags: [
    { name: '주거', eligibleCount: 90, conditionalCount: 0, totalCount: 90 }
  ] }));
  await settle();
  assert.equal(page.hashtags().length, 2);
  assert.equal(chips(page)[0].textContent, '#주거 3');
});
