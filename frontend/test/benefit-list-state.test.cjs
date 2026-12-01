const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'benefit-list.js'), 'utf8');

function payload(keyword = '', ids = []) {
  return {
    keyword, items: ids.map((id) => ({ id, title: `혜택 ${id}` })),
    totalElements: ids.length, totalPages: ids.length ? 1 : 0,
    page: 0, size: 6, hasNext: false, suggestedHashtags: []
  };
}

function response(status, body) {
  return { ok: status >= 200 && status < 300, status, json: async () => body };
}

function createHarness(fetchImplementation = (url) => response(200, payload(new URL(url).searchParams.get('q') || ''))) {
  const inputEvents = {};
  const documentEvents = {};
  const windowEvents = {};
  const requests = [];
  const history = [];
  const element = () => ({
    value: '', innerHTML: '', textContent: '', hidden: false,
    addEventListener(name, handler) { inputEvents[name] = handler; },
    setAttribute() {}
  });
  const elements = Object.fromEntries([
    '#toast', '#result-summary', '#result-area', '#benefit-search-input',
    '#search-message', '#filter-groups', '#filter-reset', '#sort-order',
    '#benefit-search-form', '#hashtag-suggestions'
  ].map((selector) => [selector, element()]));
  const window = {
    location: { search: '', pathname: '/benefit-list.html' },
    history: {
      pushState(_state, _title, url) { history.push(url); window.location.search = new URL(url, 'http://test').search; },
      replaceState(_state, _title, url) { history.push(url); window.location.search = new URL(url, 'http://test').search; }
    },
    BokdeongiAuth: {
      getApiUrl: (requestPath) => `http://backend.test${requestPath}`,
      authenticatedFetch: async () => { throw new Error('unexpected authenticated request'); },
      refreshAuthentication: async () => 'unauthenticated'
    },
    addEventListener(name, handler) { windowEvents[name] = handler; }
  };
  const context = {
    AbortController, Array, JSON, Map, Number, Object, Set, String, URLSearchParams,
    console: { error() {} }, setTimeout, clearTimeout, window,
    document: {
      addEventListener(name, handler) { documentEvents[name] = handler; },
      querySelector: (selector) => elements[selector] || null
    },
    fetch: async (url, options) => {
      requests.push({ url, options });
      return fetchImplementation(url, options);
    }
  };
  context.globalThis = context;
  vm.createContext(context);
  vm.runInContext(`${source}\n;globalThis.hooks = { setup, state, runSearch, requestBenefits };`, context);
  context.hooks.setup();

  const searchInput = elements['#benefit-search-input'];
  const flush = () => new Promise((resolve) => setImmediate(resolve));
  const params = (index = requests.length - 1) => new URL(requests[index].url).searchParams;
  const submit = (value) => {
    searchInput.value = value;
    inputEvents.submit({ preventDefault() {} });
  };
  const type = (value) => {
    searchInput.value = value;
    inputEvents.input({ target: searchInput });
  };
  const changeFilter = (group, value, checked) => {
    const target = {
      dataset: { filterGroup: group }, value, checked,
      matches: () => false,
      closest: (selector) => selector === '[data-filter-group]' ? target : null
    };
    documentEvents.change({ target });
  };
  const clickReset = () => documentEvents.click({ target: {
    closest: (selector) => selector === '#filter-reset' ? {} : null
  } });
  return { elements, history, hooks: context.hooks, requests, window, windowEvents,
    documentEvents, flush, params, submit, type, changeFilter, clickReset };
}

test('combines the current keyword with target filters and resets to page one', async () => {
  const h = createHarness((url) => {
    const p = new URL(url).searchParams;
    return response(200, payload(p.get('q') || '', p.getAll('target').length ? [11] : [11, 12]));
  });
  h.submit('아동');
  await h.flush();
  h.hooks.state.currentPage = 3;
  h.changeFilter('target', '대학생', true);
  await h.flush();
  assert.equal(h.params().get('q'), '아동');
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
  assert.equal(h.params().get('page'), '0');
  assert.equal(h.hooks.state.currentPage, 1);
  assert.match(h.elements['#result-summary'].textContent, /1건/);
  assert.doesNotMatch(h.elements['#result-area'].innerHTML, /혜택 12/);

  h.type('여성');
  h.changeFilter('target', '청년', true);
  await h.flush();
  assert.equal(h.params().get('q'), '여성');
  assert.deepEqual(h.params().getAll('target'), ['대학생', '청년']);
});

test('deleting a keyword immediately requests filters alone, including whitespace', async () => {
  const h = createHarness();
  h.submit('아동');
  h.changeFilter('target', '대학생', true);
  await h.flush();
  h.type('   ');
  await h.flush();
  assert.equal(h.hooks.state.query, '');
  assert.equal(h.params().has('q'), false);
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
  assert.equal(h.elements['#benefit-search-input'].value, '');
  assert.doesNotMatch(h.window.location.search, /[?&]q=/);
});

test('empty submission searches with filters and restores the initial state without them', async () => {
  const h = createHarness();
  h.changeFilter('target', '대학생', true);
  h.submit('  ');
  await h.flush();
  assert.equal(h.params().has('q'), false);
  assert.deepEqual(h.params().getAll('target'), ['대학생']);

  h.changeFilter('target', '대학생', false);
  await h.flush();
  const count = h.requests.length;
  h.submit('');
  assert.equal(h.requests.length, count);
  assert.equal(h.hooks.state.screen, 'INITIAL');
  assert.equal(h.hooks.state.response, null);
  assert.match(h.elements['#result-area'].innerHTML, /아직 검색 결과가 없어요/);
});

test('invalid draft never silently reuses the previous keyword on filter change', async () => {
  const h = createHarness();
  h.submit('아동');
  await h.flush();
  const count = h.requests.length;
  h.type('가');
  h.changeFilter('target', '대학생', true);
  assert.equal(h.requests.length, count);
  assert.equal(h.hooks.state.screen, 'INITIAL');
  assert.equal(h.hooks.state.query, '');
  assert.match(h.elements['#search-message'].textContent, /두 글자 이상/);
  assert.doesNotMatch(h.window.location.search, /[?&]q=/);
  h.submit('여성');
  await h.flush();
  assert.equal(h.params().get('q'), '여성');
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
});

test('filter reset preserves the current keyword and unchecking reapplies it', async () => {
  const h = createHarness();
  h.submit('아동');
  h.changeFilter('target', '대학생', true);
  h.changeFilter('target', '대학생', false);
  await h.flush();
  assert.equal(h.params().get('q'), '아동');
  assert.equal(h.params().has('target'), false);
  h.changeFilter('field', '교육', true);
  h.clickReset();
  await h.flush();
  assert.equal(h.params().get('q'), '아동');
  assert.equal(h.params().has('field'), false);
  assert.equal(h.elements['#benefit-search-input'].value, '아동');
});

test('an empty result still re-queries when a filter changes and distinguishes API failure', async () => {
  let fail = false;
  const h = createHarness((url) => fail
    ? response(500, { message: '서버 오류' })
    : response(200, payload(new URL(url).searchParams.get('q') || '')));
  h.submit('똥똥');
  await h.flush();
  assert.match(h.elements['#result-summary'].textContent, /0건/);
  h.changeFilter('target', '대학생', true);
  await h.flush();
  assert.equal(h.requests.length, 2);
  assert.match(h.elements['#result-area'].innerHTML, /검색 결과가 나오지 않아요/);
  fail = true;
  h.changeFilter('target', '청년', true);
  await h.flush();
  assert.equal(h.hooks.state.screen, 'ERROR');
  assert.match(h.elements['#result-area'].innerHTML, /서버 오류/);
});

test('sort and page requests keep the applied keyword and filters', async () => {
  const h = createHarness();
  h.submit('여성');
  h.changeFilter('target', '대학생', true);
  h.documentEvents.change({ target: { value: 'deadline', matches: (selector) => selector === '#sort-order' } });
  await h.flush();
  assert.equal(h.params().get('sort'), 'deadline');
  assert.equal(h.params().get('q'), '여성');
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
  await h.hooks.requestBenefits(2);
  assert.equal(h.params().get('page'), '1');
  assert.equal(h.params().get('q'), '여성');
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
});

test('popstate restores URL conditions and late results cannot replace the initial screen', async () => {
  let resolvePending;
  const pending = new Promise((resolve) => { resolvePending = resolve; });
  const h = createHarness(() => pending);
  h.window.location.search = '?q=아동&target=대학생';
  h.windowEvents.popstate();
  assert.equal(h.params().get('q'), '아동');
  assert.deepEqual(h.params().getAll('target'), ['대학생']);
  assert.equal(h.elements['#benefit-search-input'].value, '아동');
  h.window.location.search = '';
  h.windowEvents.popstate();
  assert.equal(h.hooks.state.screen, 'INITIAL');
  resolvePending(response(200, payload('아동', [99])));
  await h.flush();
  assert.equal(h.hooks.state.response, null);
  assert.doesNotMatch(h.elements['#result-area'].innerHTML, /혜택 99/);
});

test('clearing the only keyword cancels a pending result and makes no empty search request', async () => {
  let resolvePending;
  const pending = new Promise((resolve) => { resolvePending = resolve; });
  const h = createHarness(() => pending);
  h.submit('아동');
  h.type('');
  assert.equal(h.requests.length, 1);
  assert.equal(h.hooks.state.screen, 'INITIAL');
  assert.equal(h.hooks.state.query, '');
  resolvePending(response(200, payload('아동', [99])));
  await h.flush();
  assert.equal(h.hooks.state.response, null);
  assert.match(h.elements['#result-area'].innerHTML, /아직 검색 결과가 없어요/);
});
