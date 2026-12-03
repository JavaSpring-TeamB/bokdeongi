const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(
  path.resolve(__dirname, '../js/signup-account.js'),
  'utf8'
);
const homeSource = fs.readFileSync(path.resolve(__dirname, '../js/home.js'), 'utf8');
const signupHtml = fs.readFileSync(path.resolve(__dirname, '../signup-account.html'), 'utf8');

class FakeElement {
  constructor() {
    this.hidden = false;
    this.disabled = false;
    this.textContent = '';
    this.attributes = new Map();
    this.classList = { add() {}, remove() {}, toggle() {} };
  }

  focus() {}
  setAttribute(name, value) { this.attributes.set(name, String(value)); }
  removeAttribute(name) { this.attributes.delete(name); }
  querySelector() { return null; }
}

function createHarness(responses, locationSearch = '?kakaoSignup=true', refreshedStatus = 'authenticated', options = {}) {
  const elements = new Map();
  const completeStep = new FakeElement();
  completeStep.hidden = true;
  const getElement = (selector) => {
    if (!elements.has(selector)) elements.set(selector, new FakeElement());
    return elements.get(selector);
  };

  const document = {
    body: new FakeElement(),
    title: '복덩이',
    addEventListener() {},
    querySelector(selector) {
      if (selector === '[data-signup-step="complete"]') return completeStep;
      return getElement(selector);
    },
    querySelectorAll(selector) {
      return selector === '[data-signup-step]' ? [completeStep] : [];
    }
  };

  const requests = [];
  const authCalls = [];
  const queue = [...responses];
  const context = {
    URLSearchParams,
    document,
    fetch: async (url, options = {}) => {
      requests.push({ url, options });
      const response = queue.shift();
      if (response instanceof Error) throw response;
      return response;
    },
    window: {
      location: { search: locationSearch, pathname: '/signup-account.html', hash: '', assign() {}, replace(url) { this.replaced = url; } },
      history: { replaceState() {} },
      addEventListener() {}
    },
    console: { log() {}, warn() {}, error() {} }
  };
  context.window.BokdeongiAuth = {
    getApiUrl: (requestPath) => `http://backend.test${requestPath}`,
    getAuthenticationState: () => 'unauthenticated',
    async refreshAuthentication() {
      authCalls.push('refresh');
      if (options.refreshResult instanceof Error) throw options.refreshResult;
      return options.refreshResult ?? refreshedStatus;
    },
    async authenticatedFetch(requestPath) {
      authCalls.push(requestPath);
      const result = options.profileResult ?? jsonResponse(200, { userId: 1, profileCompleted: false, profileStep: 0 });
      if (result instanceof Error) throw result;
      return result;
    }
  };
  context.globalThis = context;

  vm.createContext(context);
  vm.runInContext(
    `${source}\n;globalThis.__testHooks={kakaoSignup,kakaoReconsent,signupState,submitKakaoSignup,submitKakaoReconsent,activateKakaoSignupMode,setKakaoSignupSubmitting,showKakaoSignupFailure};`,
    context
  );

  document.querySelector('[data-signup-step="consent"] [data-consent-type="TERMS"]').checked = true;
  document.querySelector('[data-signup-step="consent"] [data-consent-type="PRIVACY"]').checked = true;

  context.__testHooks.kakaoSignup.active = true;
  context.__testHooks.signupState.consents = [
    { consentType: 'TERMS', docVersion: '1.0', agreed: true },
    { consentType: 'PRIVACY', docVersion: '1.0', agreed: true },
    { consentType: 'OPTIONAL_INFO', docVersion: '1.0', agreed: false },
    { consentType: 'SENSITIVE', docVersion: '1.0', agreed: false }
  ];

  return { context, elements, requests, authCalls };
}

function jsonResponse(status, payload) {
  return { status, ok: status >= 200 && status < 300, json: async () => payload };
}

test('keeps email completion and Kakao error recovery without a Kakao relogin completion screen', () => {
  assert.match(signupHtml, /id="email-signup-complete-content"/);
  assert.match(signupHtml, /id="kakao-signup-restart"/);
  assert.match(signupHtml, /data-signup-next="profile">다음 단계로/);
  assert.match(signupHtml, /id="signup-complete-submit"[^>]*>회원가입 완료/);
  assert.doesNotMatch(signupHtml, /id="kakao-signup-complete-content"|id="kakao-signup-relogin"/);
});

test('shows the profile-entry label only in Kakao signup mode and restores it after failure', () => {
  const harness = createHarness([]);
  const button = harness.context.document.querySelector('[data-signup-step="consent"] [data-signup-next="profile"]');
  harness.context.__testHooks.kakaoSignup.active = false;
  assert.equal(button.textContent, '');
  harness.context.__testHooks.activateKakaoSignupMode();
  assert.equal(button.textContent, '프로필 입력으로 넘어가기');
  harness.context.__testHooks.setKakaoSignupSubmitting(true);
  assert.equal(button.textContent, '카카오 가입 처리 중…');
  assert.equal(button.disabled, true);
  harness.context.__testHooks.showKakaoSignupFailure('가입 처리 실패');
  assert.equal(button.textContent, '프로필 입력으로 넘어가기');
  assert.equal(button.disabled, true);
});

test('uses Kakao CSRF and sends only consents on a successful signup', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'test-csrf' }),
    jsonResponse(201, { userId: 1, email: null, message: 'ok' })
  ]);

  await harness.context.__testHooks.submitKakaoSignup();

  assert.equal(harness.requests.length, 2);
  assert.equal(harness.requests[0].url, 'http://backend.test/api/auth/kakao/csrf');
  assert.equal(harness.requests[0].options.credentials, 'include');
  assert.equal(harness.requests[1].url, 'http://backend.test/api/auth/kakao/signup');
  assert.equal(harness.requests[1].options.credentials, 'include');
  assert.equal(harness.requests[1].options.headers['X-XSRF-TOKEN'], 'test-csrf');
  assert.equal(harness.requests[1].options.headers.Authorization, undefined);
  assert.deepEqual(
    JSON.parse(harness.requests[1].options.body),
    { consents: harness.context.__testHooks.signupState.consents }
  );
  assert.equal(harness.context.__testHooks.kakaoSignup.completed, true);
  assert.deepEqual(harness.authCalls, ['refresh', '/api/me/profile']);
  assert.equal(harness.context.window.location.replaced, 'signup-account.html?profileOnboarding=true');
  assert.equal(harness.context.document.querySelector('[data-signup-step="complete"]').hidden, true);
});

test('does not authenticate or redirect when Kakao signup fails', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(400, { code: 'COMMON_001' })
  ]);
  await harness.context.__testHooks.submitKakaoSignup();
  assert.deepEqual(harness.authCalls, []);
  assert.equal(harness.context.window.location.replaced, undefined);
});

test('rejects missing or unsafe signup user IDs without retrying the POST', async () => {
  for (const userId of [null, 0, -1, '1', Number.MAX_SAFE_INTEGER + 1]) {
    const harness = createHarness([
      jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
      jsonResponse(201, { userId })
    ]);
    await harness.context.__testHooks.submitKakaoSignup();
    await harness.context.__testHooks.submitKakaoSignup();
    assert.equal(harness.requests.length, 2);
    assert.deepEqual(harness.authCalls, []);
    assert.equal(harness.context.__testHooks.kakaoSignup.outcomeUnknown, true);
  }
});

test('keeps signup locked and offers Kakao recovery when authentication fails after account creation', async () => {
  for (const refreshResult of ['unauthenticated', 'error', new Error('network')]) {
    const harness = createHarness([
      jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
      jsonResponse(201, { userId: 1 })
    ], '?kakaoSignup=true', 'authenticated', { refreshResult });
    await harness.context.__testHooks.submitKakaoSignup();
    await harness.context.__testHooks.submitKakaoSignup();
    assert.equal(harness.requests.length, 2);
    assert.deepEqual(harness.authCalls, ['refresh']);
    assert.equal(harness.context.window.location.replaced, undefined);
    assert.equal(harness.elements.get('#kakao-signup-restart').hidden, false);
    assert.equal(harness.context.__testHooks.kakaoSignup.completed, true);
    assert.equal(harness.elements.get('[data-signup-step="consent"] [data-signup-next="profile"]').disabled, true);
  }
});

test('does not redirect when the authenticated profile cannot be verified', async () => {
  const results = [
    jsonResponse(401, null),
    jsonResponse(403, null),
    jsonResponse(200, { userId: 1, profileCompleted: false }),
    jsonResponse(200, { userId: 1, profileCompleted: false, profileStep: null }),
    jsonResponse(200, { userId: '1', profileCompleted: false, profileStep: 0 }),
    new Error('network')
  ];
  for (const profileResult of results) {
    const harness = createHarness([
      jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
      jsonResponse(201, { userId: 1 })
    ], '?kakaoSignup=true', 'authenticated', { profileResult });
    await harness.context.__testHooks.submitKakaoSignup();
    assert.deepEqual(harness.authCalls, ['refresh', '/api/me/profile']);
    assert.equal(harness.context.window.location.replaced, undefined);
    assert.equal(harness.elements.get('#kakao-signup-restart').hidden, false);
  }
});

test('blocks onboarding when the authenticated user differs from the new signup user', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(201, { userId: 1 })
  ], '?kakaoSignup=true', 'authenticated', {
    profileResult: jsonResponse(200, { userId: 2, profileCompleted: false, profileStep: 0 })
  });
  await harness.context.__testHooks.submitKakaoSignup();
  assert.equal(harness.context.window.location.replaced, undefined);
  assert.match(harness.elements.get('#consent-error').textContent, /가입한 계정과 달라/);
  assert.equal(harness.elements.get('#kakao-signup-restart').hidden, false);
});

test('routes an already completed matching profile to home', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(201, { userId: 1 })
  ], '?kakaoSignup=true', 'authenticated', {
    profileResult: jsonResponse(200, { userId: 1, profileCompleted: true, profileStep: 3 })
  });
  await harness.context.__testHooks.submitKakaoSignup();
  assert.equal(harness.context.window.location.replaced, 'index.html');
});

test('blocks a second signup request while authentication is still being checked', async () => {
  let finishRefresh;
  const refreshResult = new Promise((resolve) => { finishRefresh = resolve; });
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(201, { userId: 1 })
  ], '?kakaoSignup=true', 'authenticated', { refreshResult });
  const first = harness.context.__testHooks.submitKakaoSignup();
  await new Promise(setImmediate);
  await harness.context.__testHooks.submitKakaoSignup();
  assert.equal(harness.requests.length, 2);
  assert.equal(harness.context.__testHooks.kakaoSignup.submitting, true);
  assert.equal(harness.elements.get('[data-signup-step="consent"] [data-signup-next="profile"]').disabled, true);
  finishRefresh('authenticated');
  await first;
  assert.equal(harness.context.window.location.replaced, 'signup-account.html?profileOnboarding=true');
});

test('blocks another POST after a CSRF-protected signup failure', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'test-csrf' }),
    jsonResponse(403, { code: 'COMMON_001' })
  ]);

  await harness.context.__testHooks.submitKakaoSignup();
  await harness.context.__testHooks.submitKakaoSignup();

  assert.equal(harness.requests.length, 2);
  assert.equal(harness.context.__testHooks.kakaoSignup.retryRequired, true);
  assert.equal(harness.elements.get('#kakao-signup-restart').hidden, false);
});

test('does not send a POST when Kakao CSRF issuance fails', async () => {
  const harness = createHarness([jsonResponse(403, { code: 'COMMON_001' })]);

  await harness.context.__testHooks.submitKakaoSignup();

  assert.equal(harness.requests.length, 1);
  assert.equal(harness.context.__testHooks.kakaoSignup.retryRequired, true);
});

test('does not retry a signup POST whose network outcome is unknown', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'test-csrf' }),
    new Error('network')
  ]);

  await harness.context.__testHooks.submitKakaoSignup();
  await harness.context.__testHooks.submitKakaoSignup();

  assert.equal(harness.requests.length, 2);
  assert.equal(harness.context.__testHooks.kakaoSignup.outcomeUnknown, true);
});

test('posts only required consent DTOs to the separate reconsent API with CSRF and refreshes authentication', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'reconsent-csrf' }),
    jsonResponse(200, { userId: 42, profileOnboarding: false, message: 'ok' })
  ], '?kakaoReconsent=true');
  harness.context.__testHooks.kakaoReconsent.active = true;
  await harness.context.__testHooks.submitKakaoReconsent();
  assert.equal(harness.requests.length, 2);
  assert.equal(harness.requests[0].url, 'http://backend.test/api/auth/kakao/csrf');
  assert.equal(harness.requests[0].options.credentials, 'include');
  assert.equal(harness.requests[1].url, 'http://backend.test/api/auth/kakao/reconsent');
  assert.equal(harness.requests[1].options.method, 'POST');
  assert.equal(harness.requests[1].options.credentials, 'include');
  assert.equal(harness.requests[1].options.headers['X-XSRF-TOKEN'], 'reconsent-csrf');
  assert.deepEqual(JSON.parse(harness.requests[1].options.body), { consents: [
    { consentType: 'TERMS', docVersion: '1.0', agreed: true },
    { consentType: 'PRIVACY', docVersion: '1.0', agreed: true }
  ] });
  assert.equal(harness.context.__testHooks.kakaoReconsent.completed, true);
  assert.equal(harness.context.window.location.replaced, 'index.html');
});

test('blocks reconsent when required terms are unchecked and does not send network requests on session expiry', async () => {
  const incomplete = createHarness([], '?kakaoReconsent=true');
  incomplete.context.__testHooks.kakaoReconsent.active = true;
  const terms = incomplete.context.document.querySelector('[data-signup-step="consent"] [data-consent-type="TERMS"]');
  const privacy = incomplete.context.document.querySelector('[data-signup-step="consent"] [data-consent-type="PRIVACY"]');
  terms.checked = false; privacy.checked = true;
  await incomplete.context.__testHooks.submitKakaoReconsent();
  assert.equal(incomplete.requests.length, 0);

  const expired = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'reconsent-csrf' }),
    jsonResponse(401, { message: 'expired' })
  ], '?kakaoReconsent=true');
  expired.context.__testHooks.kakaoReconsent.active = true;
  await expired.context.__testHooks.submitKakaoReconsent();
  assert.equal(expired.context.__testHooks.kakaoReconsent.retryRequired, true);
  assert.equal(expired.context.__testHooks.kakaoReconsent.completed, false);
});

test('routes reconsent success to profile onboarding only when backend says profileOnboarding true', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(200, { userId: 42, profileOnboarding: true, message: 'ok' })
  ], '?kakaoReconsent=true');
  harness.context.__testHooks.kakaoReconsent.active = true;
  await harness.context.__testHooks.submitKakaoReconsent();
  assert.equal(harness.context.window.location.replaced, 'signup-account.html?profileOnboarding=true');
});

test('routes kakaoReconsent OAuth callback to the shared account consent page without changing new signup routing', () => {
  assert.match(homeSource, /kakaoReconsentRequested:.*get\('kakaoReconsent'\) === 'true'/);
  assert.match(homeSource, /function handleKakaoReconsentRedirect\(\)/);
  assert.match(homeSource, /signup-account\.html\?kakaoReconsent=true/);
  assert.match(homeSource, /handleKakaoSignupRedirect\(\);[\s\S]*handleKakaoReconsentRedirect\(\);/);
  assert.match(source, /api\/auth\/kakao\/signup/);
  assert.match(source, /api\/auth\/kakao\/reconsent/);
  assert.match(source, /input\.closest\('\.signup-consent__item'\)\.hidden=true/);
  assert.match(source, /REQUIRED_CONSENTS\.includes\(input\.dataset\.consentType\)/);
});

test('does not duplicate a reconsent request after a server failure', async () => {
  const harness = createHarness([
    jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf' }),
    jsonResponse(500, { message: 'failure' })
  ], '?kakaoReconsent=true');
  harness.context.__testHooks.kakaoReconsent.active = true;
  await harness.context.__testHooks.submitKakaoReconsent();
  await harness.context.__testHooks.submitKakaoReconsent();
  assert.equal(harness.requests.length, 2);
  assert.equal(harness.context.__testHooks.kakaoReconsent.retryRequired, true);
});
