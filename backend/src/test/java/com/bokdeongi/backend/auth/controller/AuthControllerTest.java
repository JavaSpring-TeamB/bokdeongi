package com.bokdeongi.backend.auth.controller;

import com.bokdeongi.backend.auth.dto.request.KakaoReconsentRequest;
import com.bokdeongi.backend.auth.dto.response.KakaoReconsentResponse;
import com.bokdeongi.backend.auth.dto.response.LoginResponse;
import com.bokdeongi.backend.auth.dto.response.LoginResult;
import com.bokdeongi.backend.auth.entity.User;
import com.bokdeongi.backend.auth.service.AuthService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bokdeongi.backend.auth.dto.request.KakaoSignupRequest;
import com.bokdeongi.backend.auth.dto.response.KakaoSignupResult;
import com.bokdeongi.backend.auth.dto.response.SignupResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class AuthControllerTest {

    @Mock
    private AuthService authService;

    @InjectMocks
    private AuthController authController;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        ReflectionTestUtils.setField(
                authController,
                "refreshTokenExpiration",
                604800000L
        );
    }

    @Test
    void 카카오_재동의에_성공하면_인증_쿠키와_온보딩_정보를_반환한다() {
        User user = mock(User.class);

        when(user.getId()).thenReturn(1L);
        when(user.getProfileCompletedAt()).thenReturn(null);

        KakaoReconsentRequest request =
                mock(KakaoReconsentRequest.class);

        MockHttpServletRequest httpRequest =
                new MockHttpServletRequest();

        MockHttpSession session = new MockHttpSession();

        session.setAttribute("KAKAO_RECONSENT_ID", "12345");
        session.setAttribute(
                "KAKAO_RECONSENT_CREATED_AT",
                System.currentTimeMillis()
        );

        httpRequest.setSession(session);

        when(authService.kakaoReconsent(request, httpRequest))
                .thenReturn(user);

        LoginResult loginResult = new LoginResult(
                new LoginResponse(
                        "test-access-token",
                        "Bearer",
                        1800L
                ),
                "test-refresh-token"
        );

        when(authService.issueTokens(1L))
                .thenReturn(loginResult);

        ResponseEntity<KakaoReconsentResponse> response =
                authController.kakaoReconsent(
                        request, httpRequest
                );

        // HTTP 응답 상태 확인
        assertEquals(HttpStatus.OK, response.getStatusCode());

        // 응답 데이터 확인
        KakaoReconsentResponse body = response.getBody();

        assertNotNull(body);
        assertEquals(1L, body.userId());
        assertTrue(body.profileOnboarding());

        // 인증 쿠키 확인
        List<String> cookies =
                response.getHeaders().get(HttpHeaders.SET_COOKIE);

        assertNotNull(cookies);
        assertEquals(2, cookies.size());

        assertTrue(cookies.stream().anyMatch(
                cookie -> cookie.startsWith(
                        "accessToken=test-access-token"
                )
        ));

        assertTrue(cookies.stream().anyMatch(
                cookie -> cookie.startsWith(
                        "refreshToken=test-refresh-token"
                )
        ));

        // 재동의 임시 세션 제거 확인
        assertTrue(session.isInvalid());

        // JWT 발급 확인
        verify(authService).issueTokens(1L);
    }

    @Test
    void 카카오_신규_가입에_성공하면_인증_쿠키를_반환한다() {
        KakaoSignupRequest request =
                mock(KakaoSignupRequest.class);

        MockHttpServletRequest httpRequest =
                new MockHttpServletRequest();

        MockHttpSession session = new MockHttpSession();

        session.setAttribute("KAKAO_SIGNUP_ID", "12345");

        session.setAttribute(
                "KAKAO_SIGNUP_CREATED_AT",
                System.currentTimeMillis()
        );

        httpRequest.setSession(session);

        SignupResponse signupResponse = new SignupResponse(
                1L,
                "kakao@example.com",
                "카카오 회원가입이 완료되었습니다."
        );

        LoginResult loginResult = new LoginResult(
                new LoginResponse(
                        "test-access-token",
                        "Bearer",
                        1800L
                ),
                "test-refresh-token"
        );

        when(authService.kakaoSignupAndLogin(
                request, httpRequest
        )).thenReturn(
                new KakaoSignupResult(
                        signupResponse,
                        loginResult
                )
        );

        SecurityContextHolder.getContext().setAuthentication(
                mock(org.springframework.security.core.Authentication.class)
        );

        try {
            ResponseEntity<SignupResponse> response =
                    authController.kakaoSignup(
                            request, httpRequest
                    );

            // 기존 HTTP 상태 코드 및 응답 구조 유지
            assertEquals(
                    HttpStatus.CREATED,
                    response.getStatusCode()
            );

            assertEquals(signupResponse, response.getBody());

            // 인증 쿠키 확인
            List<String> cookies =
                    response.getHeaders().get(HttpHeaders.SET_COOKIE);

            assertNotNull(cookies);
            assertEquals(2, cookies.size());

            assertTrue(cookies.stream().anyMatch(
                    cookie -> cookie.startsWith(
                            "accessToken=test-access-token"
                    ) && cookie.contains("HttpOnly")
            ));

            assertTrue(cookies.stream().anyMatch(
                    cookie -> cookie.startsWith(
                            "refreshToken=test-refresh-token"
                    ) && cookie.contains("HttpOnly")
            ));

            // 임시 가입 세션 제거 확인
            assertTrue(session.isInvalid());

            // 기존 OAuth2 인증 컨텍스트 정리 확인
            assertNull(
                    SecurityContextHolder.getContext()
                            .getAuthentication()
            );

            verify(authService).kakaoSignupAndLogin(
                    request, httpRequest
            );

        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void 카카오_신규_가입에_실패하면_임시_세션을_유지한다() {
        KakaoSignupRequest request =
                mock(KakaoSignupRequest.class);

        MockHttpServletRequest httpRequest =
                new MockHttpServletRequest();

        MockHttpSession session = new MockHttpSession();

        session.setAttribute("KAKAO_SIGNUP_ID", "12345");

        httpRequest.setSession(session);

        when(authService.kakaoSignupAndLogin(
                request, httpRequest
        )).thenThrow(
                new IllegalArgumentException("회원가입 실패")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> authController.kakaoSignup(
                        request, httpRequest
                )
        );

        // 실패한 요청에서 Controller가 세션을 삭제하지 않는지 확인
        assertFalse(session.isInvalid());

        verify(authService).kakaoSignupAndLogin(
                request, httpRequest
        );
    }
}