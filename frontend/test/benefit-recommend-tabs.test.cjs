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

function harness({ profile = { sidoName: '부산광역시' }, tags = [], reply } = {}) {
  const elements = new Map();
  const requests = [];
  const domListeners = new Map();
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
    getAuthenticationState() { return 'authenticated'; },
    async getCsrfToken() { return { headerName: 'X-CSRF', token: 'test' }; },
    async authenticatedFetch(url, options) {
      requests.push({ url, options });
      if (url === '/api/me/profile') return ok(profile);
      if (url === '/api/me/profile/answers') return ok([]);
      if (url === '/api/hashtags') return ok({ tags, untaggedCount: 0 });
      if (reply) return reply(url, options);
      return ok(payload(params(url).get('tab'), counts));
    }
  };
  const window = { BokdeongiAuth: auth, addEventListener() {}, setTimeout };
  const instrumented = source.replace(/\}\)\(\);\s*$/, `
    createCard = () => document.createElement('article');
    globalThis.__hooks = { queryState, activateTab, loadSelectedTab, loadProfileRegionDefault,
      loadHashtags, setupFilters, movePage, submitSelectedAnswers, questionSelections, requestKey };
  })();`);
  const context = vm.createContext({ console, document, window, URLSearchParams, Set, Map, Object, Number, Array });
  vm.runInContext(instrumented, context);
  return {
    elements, requests, hooks: context.__hooks,
    select: (key) => elements.get(`[data-filter="${key}"]`),
    recommended: () => requests.filter((request) => request.url.startsWith('/api/benefits/recommended?')),
    enter() { domListeners.get('DOMContentLoaded')(); }
  };
}

test('initial profile region is shown and sent; a fresh page applies it again', async () => {
  for (let i = 0; i < 2; i++) {
    const page = harness();
    page.enter();
    await settle();
    assert.equal(page.select('region').value, '부산광역시');
    assert.equal(params(page.recommended()[0].url).get('region'), '부산광역시');
    assert.equal(page.elements.get('[data-tab-count="eligible"]').textContent, '(61)');
  }
  const withoutRegion = harness({ profile: { sidoName: null } });
  withoutRegion.enter();
  await settle();
  assert.equal(withoutRegion.select('region').value, '');
  assert.equal(params(withoutRegion.recommended()[0].url).has('region'), false);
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
  const page = harness({ tags: [{ name: '청년', category: '대상', description: '', count: 300 }] });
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
});
