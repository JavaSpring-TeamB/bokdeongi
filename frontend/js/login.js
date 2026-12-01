const $ = (selector) => document.querySelector(selector);
let isSubmitting = false;
let isKakaoLoginStarting = false;
const PASSWORD_CHANGE_NOTICE_STORAGE_KEY = 'bokdeongi-authentication-notice';
const NOTIFICATION_LOGIN_ENTRY_KEY = 'bokdeongi-notification-login-entry';

function recordNotificationLoginEntry(method) {
    try {
        sessionStorage.setItem(NOTIFICATION_LOGIN_ENTRY_KEY, JSON.stringify({
            method, id: `${Date.now()}-${Math.random().toString(36).slice(2)}`, createdAt: Date.now()
        }));
    } catch { /* 저장소를 사용할 수 없으면 자동 팝업을 건너뛴다. */ }
}

function clearNotificationLoginEntry() {
    try { sessionStorage.removeItem(NOTIFICATION_LOGIN_ENTRY_KEY); } catch { /* 저장소 접근 불가 */ }
}

class LoginHttpError extends Error {
    constructor(status, code, request) {
        super('Login request failed.');
        this.status = status;
        this.code = code;
        this.request = request;
    }
}

function setMessage(message) { const target = $('#login-form-message'); target.textContent = message; if (message) target.focus(); }
function setSubmitting(submitting) { const button = $('#login-submit'); button.disabled = submitting; button.textContent = submitting ? '로그인 확인 중…' : '로그인'; }
function setKakaoLoginStarting(starting) {
    const button = $('[data-kakao-login]');
    if (!button) return;
    button.disabled = starting;
    button.setAttribute('aria-busy', String(starting));
    const label = button.querySelector('span');
    if (label) label.textContent = starting ? '카카오 로그인으로 이동 중…' : '카카오로 시작하기';
}
function clearPassword() { $('#login-password').value = ''; }

function showPasswordChangeNotice() {
    try {
        const notice = sessionStorage.getItem(PASSWORD_CHANGE_NOTICE_STORAGE_KEY);
        sessionStorage.removeItem(PASSWORD_CHANGE_NOTICE_STORAGE_KEY);
        if (notice === '비밀번호가 변경되었습니다. 새 비밀번호로 다시 로그인해 주세요.' || notice === '로그인 정보가 만료되었어요. 다시 로그인해 주세요.' || notice === '회원 탈퇴가 완료되었습니다. 다시 이용하려면 회원가입해 주세요.') {
            setMessage(notice);
        }
    } catch {
        // 저장소를 사용할 수 없는 환경에서는 로그인 화면의 안내만 생략한다.
    }
}

function validateLogin() {
    const email = $('#login-email');
    const password = $('#login-password');
    if (!email.value.trim()) { setMessage('이메일을 입력해 주세요.'); email.focus(); return false; }
    if (!email.validity.valid) { setMessage('이메일 형식을 확인해 주세요.'); email.focus(); return false; }
    if (!password.value) { setMessage('비밀번호를 입력해 주세요.'); password.focus(); return false; }
    setMessage('');
    return true;
}

async function readJson(response) {
    try {
        return await response.json();
    } catch {
        return null;
    }
}

async function requestLogin(email, password) {
    const auth = window.BokdeongiAuth;
    if (!auth) throw new LoginHttpError(0, null, 'configuration');

    let csrf;
    try {
        csrf = await auth.getCsrfToken();
    } catch (error) {
        throw new LoginHttpError(0, null, error && error.type === 'configuration' ? 'configuration' : 'csrf');
    }

    let response;
    try {
        response = await fetch(auth.getApiUrl('/api/auth/login'), {
            method: 'POST',
            credentials: 'include',
            headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
            body: JSON.stringify({ email, password })
        });
    } catch {
        throw new LoginHttpError(0, null, 'login');
    }

    const payload = await readJson(response);
    if (!response.ok) throw new LoginHttpError(response.status, payload && payload.code, 'login');
    if (!auth.completeLogin(payload)) throw new LoginHttpError(response.status, null, 'response');
}

function showLoginError(error) {
    if (window.BokdeongiAuth) window.BokdeongiAuth.clearAuthentication();
    clearPassword();
    if (!(error instanceof LoginHttpError)) { setMessage('로그인 처리 중 문제가 발생했습니다. 잠시 후 다시 시도해 주세요.'); return; }
    if (error.request === 'configuration') { setMessage('인증 서버 설정을 확인해 주세요.'); return; }
    if (error.request === 'csrf') { setMessage(error.status === 0 ? '서버에 연결할 수 없습니다. 연결 상태를 확인해 주세요.' : '보안 확인에 실패했습니다. 잠시 후 다시 시도해 주세요.'); return; }
    if (error.status === 0) setMessage('서버에 연결할 수 없습니다. 연결 상태를 확인해 주세요.');
    else if (error.status === 401) setMessage('이메일 또는 비밀번호를 확인해 주세요.');
    else if (error.status === 423 || error.code === 'AUTH_005') setMessage('로그인을 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.');
    else if (error.status === 400) setMessage('입력한 이메일과 비밀번호를 확인해 주세요.');
    else if (error.status === 403) setMessage('보안 확인에 실패했습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요.');
    else if (error.status >= 500) setMessage('서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.');
    else setMessage('로그인 처리 중 문제가 발생했습니다. 잠시 후 다시 시도해 주세요.');
}

function startKakaoLogin() {
    if (isKakaoLoginStarting) return;

    const auth = window.BokdeongiAuth;
    if (!auth) {
        setMessage('인증 서버 설정을 확인해 주세요.');
        return;
    }

    let authorizationUrl;
    try {
        authorizationUrl = auth.getApiUrl('/oauth2/authorization/kakao');
    } catch {
        setMessage('인증 서버 설정을 확인해 주세요.');
        return;
    }

    isKakaoLoginStarting = true;
    setKakaoLoginStarting(true);
    recordNotificationLoginEntry('kakao');
    try {
        window.location.assign(authorizationUrl);
    } catch {
        clearNotificationLoginEntry();
        isKakaoLoginStarting = false;
        setKakaoLoginStarting(false);
        setMessage('카카오 로그인을 시작하지 못했습니다. 다시 시도해 주세요.');
    }
}

function setupLoginForm() {
    $('#login-form').addEventListener('input', () => setMessage(''));
    $('#login-form').addEventListener('submit', async (event) => {
        event.preventDefault();
        if (isSubmitting || !validateLogin()) return;

        const email = $('#login-email').value.trim();
        const password = $('#login-password').value;
        isSubmitting = true;
        setSubmitting(true);
        if (window.BokdeongiAuth) window.BokdeongiAuth.clearAuthentication();
        try {
            await requestLogin(email, password);
            recordNotificationLoginEntry('email');
            window.location.assign('index.html');
        } catch (error) {
            clearNotificationLoginEntry();
            showLoginError(error);
        } finally {
            isSubmitting = false;
            setSubmitting(false);
        }
    });
    document.addEventListener('click', (event) => {
        const toggle = event.target.closest('[data-password-toggle]');
        if (toggle) {
            const input = $('#' + toggle.dataset.passwordToggle);
            const visible = input.type === 'text';
            input.type = visible ? 'password' : 'text';
            toggle.setAttribute('aria-pressed', String(!visible));
            toggle.setAttribute('aria-label', visible ? '비밀번호 표시' : '비밀번호 숨기기');
            return;
        }
        if (event.target.closest('[data-kakao-login]')) startKakaoLogin();
    });
}
function setupHeaderInteractions() {}
document.addEventListener('DOMContentLoaded', () => { setupHeaderInteractions(); setupLoginForm(); showPasswordChangeNotice(); });
