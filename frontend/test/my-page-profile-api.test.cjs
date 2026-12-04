const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

function createHooks() {
  const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'my-page.js'), 'utf8');
  const document = {
    addEventListener() {},
    querySelector() { return null; },
    querySelectorAll() { return []; },
    body: { contains() { return true; } }
  };
  const window = {};
  const context = vm.createContext({
    console,
    document,
    window,
    sessionStorage: { getItem() { return null; }, setItem() {}, removeItem() {} },
    setTimeout() {}
  });

  vm.runInContext(`${source}\nglobalThis.__profileApiHooks = { applyProfileResponse, buildProfileDraft, changedProfileSteps, profileStepRequests, sensitiveProfileRequest, saveProfile, renderProfileEditor, uniqueProfileCodes, putProfileStep, formatIncomeAmount, renderProfile, renderProfileView, loadProfile, resetMyPageUserData, handleMyPageAuthenticationChange, myPageData, window, get profileEditorState() { return profileEditorState; }, get profileResponse() { return profileResponse; }, get profileLoadState() { return profileLoadState; }, setCurrentSection(value) { currentSection = value; }, openSensitiveEditor() { currentSection = "profile"; profileMode = "edit"; return loadSensitiveProfile(); }, setSensitiveConsent(agreed = true) { consentLoadState = 'loaded'; consentState.SENSITIVE = { agreed, consentId: 12, docVersion: 'v1' }; }, stubUi(toasts) { renderSection = () => {}; showToast = (message) => toasts.push(message); } };`, context);
  return context.__profileApiHooks;
}

function profile(overrides = {}) {
  return {
    name: '복덩이',
    birthDate: '2000-01-01',
    gender: 'F',
    regionCode: '11110',
    sidoName: '서울특별시',
    sigunguName: '종로구',
    householdSize: 1,
    incomeInputType: 'MONTHLY',
    incomeAmount: 2000000,
    medianIncomePct: 50,
    housingType: 'MONTHLY',
    hasHouse: false,
    householdTypeCodes: ['JA0404'],
    statusCodes: ['JA0320'],
    maritalStatus: 'SINGLE',
    childrenCount: 0,
    youngestChildBirthYear: null,
    welfareStatus: 'NONE',
    ...overrides
  };
}

function apiResponse(status, payload) {
  return { ok: status >= 200 && status < 300, status, async json() { return payload; } };
}

function renderedForm(hooks, values = {}) {
  const markup = hooks.renderProfileEditor();
  const inputs = [...markup.matchAll(/<input type="checkbox"([^>]*)>/g)].map(([, attributes]) => ({
    name: attributes.match(/\bname="([^"]+)"/)?.[1] || '',
    value: attributes.match(/\bvalue="([^"]+)"/)?.[1] || '',
    checked: /\bchecked\b/.test(attributes),
    disabled: /\bdisabled\b/.test(attributes)
  }));
  const error = { textContent: '', focus() {} };
  const submit = { disabled: false, textContent: '저장' };
  const fields = {
    birthDate: '2000-01-01', gender: 'F', regionCode: '11110', sido: '서울특별시',
    householdSize: '1', incomeInputType: hooks.profileEditorState.incomeInputType,
    incomeAmount: hooks.profileEditorState.incomeAmount, medianIncomePct: hooks.profileEditorState.medianIncomePct,
    housingType: 'MONTHLY', hasHouse: 'false', maritalStatus: 'SINGLE', childrenCount: '0',
    youngestYear: '', welfareStatus: 'NONE', ...values
  };
  const form = {
    elements: Object.fromEntries(Object.entries(fields).map(([name, value]) => [name, { value }])),
    querySelectorAll(selector) {
      if (selector === 'input, select, button') return [...inputs, submit];
      const match = /^\[name="([^"]+)"\](?::checked)?$/.exec(selector);
      return match ? inputs.filter((input) => input.name === match[1] && (!selector.endsWith(':checked') || input.checked)) : [];
    },
    querySelector(selector) {
      if (selector === '[data-profile-form-error]') return error;
      if (selector === '[data-profile-save]') return submit;
      return null;
    }
  };
  form.elements.regionCode.selectedOptions = [{ textContent: '종로구' }];
  return { markup, inputs, form, error, submit };
}

function choose(inputs, name, value) {
  const group = inputs.filter((input) => input.name === name);
  assert.ok(group.length, `rendered ${name} inputs`);
  for (const input of group) input.checked = input.value === value;
}

test('household type appears with required Step 2 fields, before housing, and not in additional information', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile());
  const { markup, inputs } = renderedForm(hooks);
  const household = markup.match(/<section class="my-page__profile-accordion" data-profile-accordion="household">([\s\S]*?)<\/section>/)?.[1];
  const additional = markup.match(/<section class="my-page__profile-accordion" data-profile-accordion="additional">([\s\S]*?)<\/section>/)?.[1];

  assert.ok(household);
  assert.ok(additional);
  assert.ok(household.indexOf('가구원 수') < household.indexOf('data-exclusive-group="householdTypes"'));
  assert.ok(household.indexOf('data-exclusive-group="householdTypes"') < household.indexOf('주거 형태'));
  assert.match(household, /<legend>가구 유형 <em aria-hidden="true">\*<\/em><\/legend>/);
  assert.doesNotMatch(additional, /가구 유형|data-exclusive-group="householdTypes"/);
  assert.ok(inputs.some((input) => input.name === 'householdTypes' && input.value === 'JA0404' && input.checked));
});

test('starts with neutral profile state and shows loading instead of example user data', () => {
  const hooks = createHooks();
  const markup = hooks.renderProfile();

  assert.deepEqual(JSON.parse(JSON.stringify(hooks.myPageData.profile)), { basics: [], settings: [] });
  assert.equal(hooks.profileResponse, null);
  assert.equal(hooks.profileEditorState.sido, '');
  assert.equal(hooks.profileEditorState.householdSize, '');
  assert.equal(hooks.profileEditorState.housingType, '');
  assert.match(markup, /프로필을 불러오는 중/);
  assert.doesNotMatch(markup, /김복덩|bokdeongi@email\.com|2004\.11\.04|중위소득 150%/);
});

test('maps only the actual profile response while retaining null, empty arrays, false, and zero', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile({
    name: '실제 사용자', email: 'actual@example.com', birthDate: null,
    householdSize: 0, incomeInputType: 'BRACKET', medianIncomePct: 0,
    housingType: null, hasHouse: false, householdTypeCodes: [], statusCodes: [],
    maritalStatus: null, childrenCount: 0, welfareStatus: null, profileCompleted: false
  }));

  const basics = hooks.myPageData.profile.basics;
  const settings = hooks.myPageData.profile.settings;
  const markup = hooks.renderProfileView();
  assert.equal(basics.find(([, label]) => label === '이름')[2], '실제 사용자');
  assert.equal(settings.find(([, label]) => label === '가구 형태')[2], '0인 가구');
  assert.equal(settings.find(([, label]) => label === '소득 정보')[2], '중위소득 0%');
  assert.equal(settings.find(([, label]) => label === '혼인 여부')[2], '미입력');
  assert.equal(hooks.profileEditorState.hasHouse, 'false');
  assert.equal(hooks.profileEditorState.childrenCount, '0');
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.profileEditorState.householdTypes)), []);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.profileEditorState.statusCodes)), []);
  assert.match(markup, /미입력/);
  assert.doesNotMatch(markup, /undefined|null/);
});

test('marital status follows the latest profile response in the fourth settings cell', () => {
  const hooks = createHooks();
  for (const [code, label] of [['SINGLE', '미혼'], ['MARRIED', '기혼'], ['ETC', '기타'], [null, '미입력']]) {
    hooks.applyProfileResponse(profile({ maritalStatus: code }));
    const settings = hooks.myPageData.profile.settings;
    assert.deepEqual(Array.from(settings, ([, name]) => name), ['가구 형태', '주거 형태', '소득 정보', '혼인 여부']);
    assert.equal(settings[3][2], label);
    assert.match(hooks.renderProfileView(), new RegExp('혼인 여부[\\s\\S]*?' + label));
  }
});

test('clears profile and favorite data when authentication becomes unauthenticated', () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  hooks.applyProfileResponse(profile());
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'unauthenticated' } });

  assert.equal(hooks.profileResponse, null);
  assert.equal(hooks.profileLoadState, 'unauthenticated');
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.myPageData.profile)), { basics: [], settings: [] });
});

test('loads My Page profile from the authenticated API and renders that account response', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  const actualProfile = profile({ name: '서버 사용자', email: 'server@example.com' });
  const requested = [];
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    async authenticatedFetch(url) {
      requested.push(url);
      return url === '/api/me/profile' ? apiResponse(200, actualProfile) : apiResponse(503, {});
    }
  };

  await hooks.loadProfile();

  assert.deepEqual(requested, ['/api/auth/consents', '/api/me/profile']);
  assert.equal(hooks.profileLoadState, 'loaded');
  assert.match(hooks.renderProfileView(), /서버 사용자/);
  assert.match(hooks.renderProfileView(), /server@example\.com/);
});

test('does not substitute profile examples when the profile API fails', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    async authenticatedFetch() { return apiResponse(503, {}); }
  };

  await hooks.loadProfile();

  assert.equal(hooks.profileLoadState, 'error');
  assert.equal(hooks.profileResponse, null);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.myPageData.profile)), { basics: [], settings: [] });
  assert.match(hooks.renderProfile(), /프로필 정보를 불러오지 못했어요/);
  assert.doesNotMatch(hooks.renderProfile(), /김복덩|bokdeongi@email\.com/);
});

test('ignores a late profile response after the authenticated account has logged out', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  let resolveProfile;
  let notifyProfileRequest;
  const profileRequestStarted = new Promise((resolve) => { notifyProfileRequest = resolve; });
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    authenticatedFetch(url) {
      if (url === '/api/auth/consents') return Promise.resolve(apiResponse(200, { consents: [] }));
      notifyProfileRequest();
      return new Promise((resolve) => { resolveProfile = resolve; });
    }
  };

  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  const pendingLoad = hooks.loadProfile();
  await profileRequestStarted;
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'unauthenticated' } });
  resolveProfile(apiResponse(200, profile({ name: '이전 계정 사용자' })));
  await pendingLoad;

  assert.equal(hooks.profileLoadState, 'unauthenticated');
  assert.equal(hooks.profileResponse, null);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.myPageData.profile)), { basics: [], settings: [] });
});

test('temporary authentication checking preserves a loaded profile without another request', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  let profileRequests = 0;
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    async authenticatedFetch(url) {
      if (url === '/api/me/profile') { profileRequests += 1; return apiResponse(200, profile()); }
      return apiResponse(200, { consents: [] });
    }
  };
  await hooks.loadProfile();
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'checking' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.setCurrentSection('bookmarks');
  hooks.setCurrentSection('profile');

  assert.equal(hooks.profileLoadState, 'loaded');
  assert.match(hooks.renderProfile(), /프로필 수정하기/);
  assert.equal(profileRequests, 1);
});

test('authenticated event starts one initial profile request when none is active', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  let profileRequests = 0;
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    async authenticatedFetch(url) {
      if (url === '/api/me/profile') { profileRequests += 1; return apiResponse(200, profile()); }
      return apiResponse(200, { consents: [] });
    }
  };
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  await new Promise(setImmediate);

  assert.equal(profileRequests, 1);
  assert.equal(hooks.profileLoadState, 'loaded');
});

test('temporary checking keeps an in-flight profile response valid', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  let resolveProfile;
  let profileRequests = 0;
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    authenticatedFetch(url) {
      if (url === '/api/me/profile') {
        profileRequests += 1;
        return new Promise((resolve) => { resolveProfile = resolve; });
      }
      return Promise.resolve(apiResponse(200, { consents: [] }));
    }
  };
  const pending = hooks.loadProfile();
  await new Promise(setImmediate);
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'checking' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  resolveProfile(apiResponse(200, profile({ name: '진행 중인 사용자' })));
  await pending;

  assert.equal(profileRequests, 1);
  assert.equal(hooks.profileLoadState, 'loaded');
  assert.match(hooks.renderProfileView(), /진행 중인 사용자/);
});

test('authentication after logout starts one new profile load and rejects the old response', async () => {
  const hooks = createHooks();
  hooks.setCurrentSection('legal');
  let resolveOldProfile;
  let profileRequests = 0;
  hooks.window.BokdeongiAuth = {
    async refreshAuthentication() { return 'authenticated'; },
    getAuthenticationState() { return 'authenticated'; },
    authenticatedFetch(url) {
      if (url !== '/api/me/profile') return Promise.resolve(apiResponse(200, { consents: [] }));
      profileRequests += 1;
      return profileRequests === 1
        ? new Promise((resolve) => { resolveOldProfile = resolve; })
        : Promise.resolve(apiResponse(200, profile({ name: '새 계정' })));
    }
  };
  const oldLoad = hooks.loadProfile();
  await new Promise(setImmediate);
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'unauthenticated' } });
  assert.equal(hooks.profileResponse, null);
  hooks.handleMyPageAuthenticationChange({ detail: { status: 'authenticated' } });
  await new Promise(setImmediate);
  resolveOldProfile(apiResponse(200, profile({ name: '이전 계정' })));
  await oldLoad;
  await new Promise(setImmediate);

  assert.equal(profileRequests, 2);
  assert.equal(hooks.profileLoadState, 'loaded');
  assert.match(hooks.renderProfileView(), /새 계정/);
  assert.doesNotMatch(hooks.renderProfileView(), /이전 계정/);
});

function draft(overrides = {}) {
  return {
    birthDate: '2000-01-01',
    gender: 'F',
    regionCode: '11110',
    sidoName: '서울특별시',
    sigunguName: '종로구',
    householdSize: 1,
    incomeInputType: 'MONTHLY',
    incomeAmountText: '2000000',
    medianIncomePctText: '50',
    housingType: 'MONTHLY',
    hasHouse: 'false',
    householdTypeCodes: ['JA0404'],
    maritalStatus: 'SINGLE',
    childrenCount: 0,
    youngestChildBirthYear: null,
    statusCodes: ['JA0320'],
    welfareStatus: 'NONE',
    ...overrides
  };
}

test('builds only the changed Step 1 request with the current DTO field names', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile());
  const changes = hooks.changedProfileSteps(draft({ gender: 'M' }));
  const requests = hooks.profileStepRequests(draft({ gender: 'M' }), changes);

  assert.equal(changes.step1, true);
  assert.equal(changes.step2, false);
  assert.equal(changes.step3, false);
  assert.deepEqual(JSON.parse(JSON.stringify(requests)), [{
    step: 1,
    body: {
      birthDate: '2000-01-01', gender: 'M', regionCode: '11110',
      sidoName: '서울특별시', sigunguName: '종로구', name: '복덩이'
    }
  }]);
});

test('maps hasHouse to the inverse noHouse field and sends changed income', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile());
  const changedDraft = draft({ housingType: 'JEONSE', incomeAmountText: '3000000' });
  const requests = hooks.profileStepRequests(changedDraft, hooks.changedProfileSteps(changedDraft));

  assert.deepEqual(JSON.parse(JSON.stringify(requests)), [{
    step: 2,
    body: {
      householdSize: 1, incomeInputType: 'MONTHLY', incomeAmount: 3000000,
      medianIncomePct: null, incomeChanged: true, housingType: 'JEONSE', noHouse: true,
      householdTypeCodes: ['JA0404']
    }
  }]);
});

test('uses BRACKET medianIncomePct and deduplicates status codes before Step 3 storage', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null }));
  const changedDraft = draft({
    incomeInputType: 'BRACKET', incomeAmountText: '', medianIncomePctText: '78',
    statusCodes: ['JA0320', 'JA0320', 'JA0327']
  });
  const changes = hooks.changedProfileSteps(changedDraft);
  const requests = hooks.profileStepRequests(changedDraft, changes);

  assert.deepEqual(JSON.parse(JSON.stringify(requests)), [
    {
      step: 2,
      body: {
        householdSize: 1, incomeInputType: 'BRACKET', incomeAmount: null,
        medianIncomePct: 78, incomeChanged: true, housingType: 'MONTHLY', noHouse: true,
        householdTypeCodes: ['JA0404']
      }
    },
    {
      step: 3,
      body: {
        statusCodes: ['JA0320', 'JA0327'], maritalStatus: 'SINGLE', childrenCount: 0,
        youngestChildBirthYear: null, welfareStatus: 'NONE'
      }
    }
  ]);
});

test('formats income amount without sending separators to the DTO request', () => {
  const hooks = createHooks();
  const input = {
    value: '2500000',
    selectionStart: 7,
    setSelectionRange(start) { this.selectionStart = start; }
  };

  hooks.formatIncomeAmount(input);

  assert.equal(input.value, '2,500,000');
  assert.equal(input.selectionStart, 9);
});

test('restores annual income and preserves it when only household information changes', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile({ incomeInputType: 'ANNUAL', incomeAmount: 30000000, medianIncomePct: 75 }));
  const { markup, form } = renderedForm(hooks);
  assert.match(markup, /name="incomeAmount"[^>]*value="30,000,000"/);

  const unchangedIncome = hooks.buildProfileDraft(form);
  assert.equal(unchangedIncome.incomeAmountText, '30000000');
  assert.equal(hooks.changedProfileSteps(unchangedIncome).step2, false);

  form.elements.householdSize.value = '2';
  const householdDraft = hooks.buildProfileDraft(form);
  const request = hooks.profileStepRequests(householdDraft, hooks.changedProfileSteps(householdDraft))[0];
  assert.equal(request.body.householdSize, 2);
  assert.equal(request.body.incomeInputType, 'ANNUAL');
  assert.equal(request.body.incomeChanged, false);
  assert.equal(request.body.incomeAmount, null);
  assert.equal(request.body.medianIncomePct, null);
});

test('saves changed annual income, reloads server-calculated percentage, and restores the new amount', async () => {
  const hooks = createHooks();
  hooks.stubUi([]);
  let stored = profile({ incomeInputType: 'ANNUAL', incomeAmount: 30000000, medianIncomePct: 75 });
  hooks.applyProfileResponse(stored);
  const { form } = renderedForm(hooks);
  form.elements.incomeAmount.value = '60,000,000';
  const calls = [];
  const refreshes = [];
  hooks.window.BokdeongiNotifications = { store: { refreshAfterProfileSave() { refreshes.push([...calls]); } } };
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url, options) => {
      calls.push(url);
      if (url.endsWith('/step2')) {
        const body = JSON.parse(options.body);
        assert.equal(body.incomeChanged, true);
        assert.equal(body.incomeAmount, 60000000);
        stored = { ...stored, incomeAmount: body.incomeAmount, medianIncomePct: 150 };
      }
      return apiResponse(200, stored);
    }
  };

  await hooks.saveProfile(form);
  assert.deepEqual(calls, ['/api/me/profile/step2', '/api/me/profile']);
  assert.deepEqual(refreshes, [calls]);
  assert.equal(hooks.profileEditorState.incomeAmount, '60,000,000');
  assert.equal(hooks.profileEditorState.medianIncomePct, '150');
  assert.match(renderedForm(hooks).markup, /name="incomeAmount"[^>]*value="60,000,000"/);
});

test('income type changes send only the matching income field', () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile());
  for (const [type, amount, percentage] of [
    ['ANNUAL', '30000000', ''], ['BRACKET', '', '80'], ['UNKNOWN', '', '']
  ]) {
    const changedDraft = draft({ incomeInputType: type, incomeAmountText: amount, medianIncomePctText: percentage });
    const [request] = hooks.profileStepRequests(changedDraft, hooks.changedProfileSteps(changedDraft));
    assert.equal(request.body.incomeChanged, true);
    assert.equal(request.body.incomeAmount, amount ? Number(amount) : null);
    assert.equal(request.body.medianIncomePct, percentage ? Number(percentage) : null);
  }
});

test('clearing a restored income amount is rejected without overwriting the saved amount', async () => {
  const hooks = createHooks();
  hooks.applyProfileResponse(profile({ incomeInputType: 'ANNUAL', incomeAmount: 30000000 }));
  const { form, error } = renderedForm(hooks);
  form.elements.incomeAmount.value = '';
  assert.equal(hooks.changedProfileSteps(hooks.buildProfileDraft(form)).step2, true);

  await hooks.saveProfile(form);
  assert.match(error.textContent, /소득 금액/);
  assert.equal(hooks.profileResponse.incomeAmount, 30000000);
});

test('reissues a profile PUT once with a fresh CSRF token after a 403 response', async () => {
  const hooks = createHooks();
  const headers = [];
  let csrfCalls = 0;
  let putCalls = 0;
  const auth = {
    async getCsrfToken() {
      csrfCalls += 1;
      return { headerName: 'X-XSRF-TOKEN', token: 'csrf-' + csrfCalls };
    },
    async authenticatedFetch(url, init) {
      putCalls += 1;
      headers.push(init.headers['X-XSRF-TOKEN']);
      return {
        status: putCalls === 1 ? 403 : 200,
        ok: putCalls !== 1,
        async json() { return { profileCompleted: false }; }
      };
    }
  };

  const result = await hooks.putProfileStep(auth, { step: 2, body: { incomeInputType: 'UNKNOWN' } });

  assert.equal(result.response.ok, true);
  assert.equal(csrfCalls, 2);
  assert.deepEqual(headers, ['csrf-1', 'csrf-2']);
});

test('rendered household, education, employment and occupation checks reach Step 2 and 3 and survive reload', async () => {
  const hooks = createHooks();
  const toasts = [];
  hooks.stubUi(toasts);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: [], statusCodes: [] });
  hooks.applyProfileResponse(original);
  const { inputs, form } = renderedForm(hooks);
  for (const name of ['householdTypes', 'education-status', 'employment-status', 'occupation-industry']) {
    assert.ok(inputs.some((input) => input.name === name));
  }
  choose(inputs, 'householdTypes', 'JA0404');
  choose(inputs, 'education-status', 'JA0320');
  choose(inputs, 'employment-status', 'JA0327');
  choose(inputs, 'occupation-industry', 'JA0313');
  const draft = hooks.buildProfileDraft(form);
  assert.deepEqual(JSON.parse(JSON.stringify(draft.householdTypeCodes)), ['JA0404']);
  assert.deepEqual(JSON.parse(JSON.stringify(draft.statusCodes)), ['JA0320', 'JA0327', 'JA0313']);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.changedProfileSteps(draft))), { step1: false, step2: true, step3: true });

  const calls = [];
  let stored = { ...original };
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url, options) => {
      calls.push(url);
      if (url.endsWith('/step2')) stored = { ...stored, householdTypeCodes: JSON.parse(options.body).householdTypeCodes };
      if (url.endsWith('/step3')) stored = { ...stored, statusCodes: JSON.parse(options.body).statusCodes };
      return apiResponse(200, stored);
    }
  };
  await hooks.saveProfile(form);
  assert.deepEqual(calls, ['/api/me/profile/step2', '/api/me/profile/step3', '/api/me/profile']);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.profileResponse.statusCodes)), ['JA0320', 'JA0327', 'JA0313']);
  hooks.applyProfileResponse(stored);
  const reloaded = renderedForm(hooks).inputs;
  assert.ok(reloaded.some((input) => input.name === 'householdTypes' && input.value === 'JA0404' && input.checked));
  assert.ok(reloaded.some((input) => input.name === 'education-status' && input.value === 'JA0320' && input.checked));
  assert.match(toasts.at(-1), /저장했어요/);
});

test('rendered checks preserve existing codes on an unrelated edit and allow education to change to none', async () => {
  const hooks = createHooks();
  hooks.stubUi([]);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: ['JA0404'], statusCodes: ['JA0320'] });
  hooks.applyProfileResponse(original);
  const existing = renderedForm(hooks, { gender: 'M' });
  const draft = hooks.buildProfileDraft(existing.form);
  assert.deepEqual(JSON.parse(JSON.stringify(draft.householdTypeCodes)), ['JA0404']);
  assert.deepEqual(JSON.parse(JSON.stringify(draft.statusCodes)), ['JA0320']);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.changedProfileSteps(draft))), { step1: true, step2: false, step3: false });
  const calls = [];
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url) => {
      calls.push(url);
      return apiResponse(200, { ...original, gender: 'M', statusCodes: url.endsWith('/step3') || calls.includes('/api/me/profile/step3') ? [] : ['JA0320'] });
    }
  };
  await hooks.saveProfile(existing.form);
  assert.deepEqual(calls, ['/api/me/profile/step1', '/api/me/profile']);

  choose(existing.inputs, 'education-status', 'NONE');
  const cleared = hooks.buildProfileDraft(existing.form);
  assert.deepEqual(JSON.parse(JSON.stringify(cleared.statusCodes)), []);
  assert.equal(hooks.changedProfileSteps(cleared).step3, true);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.profileStepRequests(cleared, hooks.changedProfileSteps(cleared)).at(-1).body.statusCodes)), []);
  await hooks.saveProfile(existing.form);
  assert.deepEqual(calls, ['/api/me/profile/step1', '/api/me/profile', '/api/me/profile/step3', '/api/me/profile']);
  assert.deepEqual(JSON.parse(JSON.stringify(hooks.profileResponse.statusCodes)), []);
});

test('general save skips Step 4 without a sensitive selection and sends explicit none as an empty array', async () => {
  const hooks = createHooks();
  const toasts = [];
  hooks.stubUi(toasts);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: [], statusCodes: [] });
  hooks.applyProfileResponse(original);
  hooks.setSensitiveConsent();
  hooks.window.BokdeongiConsentDocuments = { versionFor: () => 'v1' };
  const calls = [];
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url, options) => {
      calls.push({ url, body: options?.body && JSON.parse(options.body) });
      return apiResponse(200, url === '/api/me/profile/sensitive'
        ? { sensitiveAgreed: true, sensitiveCodes: null } : original);
    }
  };
  assert.equal(await hooks.openSensitiveEditor(), true);
  const untouched = renderedForm(hooks, { gender: 'M' });
  assert.doesNotMatch(untouched.markup, /data-sensitive-codes-save/);
  await hooks.saveProfile(untouched.form);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/sensitive', '/api/me/profile/step1', '/api/me/profile']);

  assert.equal(await hooks.openSensitiveEditor(), true);
  calls.length = 0;
  const selected = renderedForm(hooks);
  choose(selected.inputs, 'sensitiveCodes', 'NONE');
  await hooks.saveProfile(selected.form);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/step4', '/api/me/profile']);
  assert.deepEqual(calls[0].body, { sensitiveAgreed: true, consentDocVersion: 'v1', consentId: 12, sensitiveCodes: [] });
  assert.ok(selected.inputs.filter((input) => input.name === 'sensitiveCodes').every((input) => !input.checked));
  assert.match(toasts.at(-1), /민감정보/);
});

test('Step 4 failure retains selections, reports earlier saved steps, and refreshes consent after 409', async () => {
  const hooks = createHooks();
  hooks.stubUi([]);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: [], statusCodes: [] });
  hooks.applyProfileResponse(original);
  hooks.setSensitiveConsent();
  hooks.window.BokdeongiConsentDocuments = { versionFor: () => 'v1' };
  const calls = [];
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url) => {
      calls.push(url);
      if (url === '/api/me/profile/sensitive') return apiResponse(200, { sensitiveAgreed: true, sensitiveCodes: null });
      if (url.endsWith('/step4')) return apiResponse(409, { message: 'consent changed' });
      if (url === '/api/auth/consents') return apiResponse(200, { consents: [{ consentType: 'SENSITIVE', agreed: true, docVersion: 'v2', consentId: 13 }] });
      return apiResponse(200, { ...original, gender: 'M' });
    }
  };
  assert.equal(await hooks.openSensitiveEditor(), true);
  const { inputs, form, error } = renderedForm(hooks, { gender: 'M' });
  choose(inputs, 'sensitiveCodes', 'JA0328');
  await hooks.saveProfile(form);
  assert.deepEqual(calls, ['/api/me/profile/sensitive', '/api/me/profile/step1', '/api/me/profile/step4', '/api/auth/consents']);
  assert.match(error.textContent, /1단계는 저장되었지만/);
  assert.match(error.textContent, /동의 관리에서 최신 상태/);
  assert.ok(inputs.some((input) => input.name === 'sensitiveCodes' && input.value === 'JA0328' && input.checked));
});

test('selected sensitive code saves through the general button, while lack of consent blocks it', async () => {
  const hooks = createHooks();
  const toasts = [];
  hooks.stubUi(toasts);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: [], statusCodes: [] });
  hooks.applyProfileResponse(original);
  hooks.setSensitiveConsent(false);
  hooks.window.BokdeongiConsentDocuments = { versionFor: () => 'v1' };
  const calls = [];
  let sensitiveAgreed = false;
  let sensitiveCodes = null;
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url, options) => {
      const body = options?.body && JSON.parse(options.body);
      calls.push({ url, body });
      if (url === '/api/me/profile/sensitive') return apiResponse(200, { sensitiveAgreed, sensitiveCodes });
      if (url.endsWith('/step4')) sensitiveCodes = body.sensitiveCodes;
      return apiResponse(200, original);
    }
  };
  assert.equal(await hooks.openSensitiveEditor(), true);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/sensitive']);
  calls.length = 0;
  const blocked = renderedForm(hooks);
  assert.ok(blocked.inputs.filter((input) => input.name === 'sensitiveCodes').every((input) => input.disabled));
  choose(blocked.inputs, 'sensitiveCodes', 'JA0328');
  await hooks.saveProfile(blocked.form);
  assert.deepEqual(calls, []);

  blocked.inputs.filter((input) => input.name === 'sensitiveCodes').forEach((input) => { input.checked = false; });
  blocked.form.elements.gender.value = 'M';
  await hooks.saveProfile(blocked.form);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/step1', '/api/me/profile']);
  assert.ok(blocked.inputs.filter((input) => input.name === 'sensitiveCodes').every((input) => input.disabled));
  calls.length = 0;

  hooks.setSensitiveConsent(true);
  sensitiveAgreed = true;
  assert.equal(await hooks.openSensitiveEditor(), true);
  const selected = renderedForm(hooks);
  choose(selected.inputs, 'sensitiveCodes', 'JA0328');
  await hooks.saveProfile(selected.form);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/sensitive', '/api/me/profile/step4', '/api/me/profile']);
  assert.deepEqual(calls[1].body, { sensitiveAgreed: true, consentDocVersion: 'v1', consentId: 12, sensitiveCodes: ['JA0328'] });
  assert.ok(selected.inputs.filter((input) => input.name === 'sensitiveCodes').every((input) => !input.checked));
  assert.match(toasts.at(-1), /프로필과 민감정보를 서버에 저장했어요/);

  calls.length = 0;
  assert.equal(await hooks.openSensitiveEditor(), true);
  const reopened = renderedForm(hooks);
  assert.ok(reopened.inputs.some((input) => input.name === 'sensitiveCodes' && input.value === 'JA0328'
    && input.checked && !input.disabled));
  await hooks.saveProfile(reopened.form);
  assert.deepEqual(calls.map(({ url }) => url), ['/api/me/profile/sensitive']);
});

test('Step 4 server failure keeps the selected code and does not announce overall success', async () => {
  const hooks = createHooks();
  const toasts = [];
  hooks.stubUi(toasts);
  const original = profile({ incomeInputType: 'UNKNOWN', medianIncomePct: null, householdTypeCodes: [], statusCodes: [] });
  hooks.applyProfileResponse(original);
  hooks.setSensitiveConsent();
  hooks.window.BokdeongiConsentDocuments = { versionFor: () => 'v1' };
  const calls = [];
  hooks.window.BokdeongiAuth = {
    getAuthenticationState: () => 'authenticated',
    getCsrfToken: async () => ({ headerName: 'X-XSRF-TOKEN', token: 'test' }),
    authenticatedFetch: async (url) => {
      calls.push(url);
      return url === '/api/me/profile/sensitive'
        ? apiResponse(200, { sensitiveAgreed: true, sensitiveCodes: null })
        : apiResponse(500, null);
    }
  };
  assert.equal(await hooks.openSensitiveEditor(), true);
  const { inputs, form, error } = renderedForm(hooks);
  choose(inputs, 'sensitiveCodes', 'JA0328');
  await hooks.saveProfile(form);
  assert.deepEqual(calls, ['/api/me/profile/sensitive', '/api/me/profile/step4']);
  assert.match(error.textContent, /민감정보를 저장하지 못했어요/);
  assert.ok(inputs.some((input) => input.value === 'JA0328' && input.checked));
  assert.deepEqual(toasts, []);
});
