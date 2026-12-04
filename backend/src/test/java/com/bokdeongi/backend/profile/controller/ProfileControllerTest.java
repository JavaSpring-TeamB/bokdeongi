package com.bokdeongi.backend.profile.controller;

import com.bokdeongi.backend.profile.dto.request.ProfileStep1Request;
import com.bokdeongi.backend.profile.dto.request.ProfileStep2Request;
import com.bokdeongi.backend.profile.dto.request.ProfileStep3Request;
import com.bokdeongi.backend.profile.dto.request.ProfileStep4Request;
import com.bokdeongi.backend.profile.dto.response.ProfileResponse;
import com.bokdeongi.backend.profile.service.ProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import com.bokdeongi.backend.profile.dto.response.ProfileSensitiveResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * PROF-05 프로필 조회 및 수정 응답 보호 테스트.
 */
class ProfileControllerTest {

    private static final Long USER_ID = 1L;

    private ProfileService profileService;
    private ProfileController profileController;
    private Authentication authentication;

    @BeforeEach
    void setUp() {

        profileService = mock(ProfileService.class);

        profileController =
                new ProfileController(profileService);

        authentication = mock(Authentication.class);

        when(authentication.isAuthenticated())
                .thenReturn(true);

        when(authentication.getName())
                .thenReturn(USER_ID.toString());
    }

    /**
     * 테스트용 프로필 응답 생성.
     */
    private ProfileResponse createProfileResponse() {

        return new ProfileResponse(
                USER_ID,
                "테스트",
                "test@example.com",
                "01012345678",

                LocalDate.of(2000, 1, 1),
                "M",
                "11140",
                "서울특별시",
                "중구",

                (short) 2,
                "MONTHLY",
                new BigDecimal("3000000"),
                (short) 2026,
                new BigDecimal("70.0"),
                "JEONSE",
                false,
                List.of(),

                List.of(),
                "SINGLE",
                (short) 0,
                null,
                "UNKNOWN",

                1,
                (short) 4,
                true,
                null
        );
    }

    /**
     * 공통 응답 상태 및 캐시 방지 헤더 검증.
     */
    private void assertProtectedResponse(
            ResponseEntity<ProfileResponse> response
    ) {

        assertEquals(
                HttpStatus.OK,
                response.getStatusCode()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        assertNotNull(response.getBody());

        assertEquals(
                USER_ID,
                response.getBody().userId()
        );
    }

    /**
     * 본인 프로필 조회 시 기존 소득 금액을 반환한다.
     */
    @Test
    void shouldReturnIncomeAmountForAuthenticatedUser() {

        when(profileService.getProfile(USER_ID))
                .thenReturn(createProfileResponse());

        var response =
                profileController.getProfile(authentication);

        assertProtectedResponse(response);

        assertEquals(
                new BigDecimal("3000000"),
                response.getBody().incomeAmount()
        );

        assertEquals(
                "MONTHLY",
                response.getBody().incomeInputType()
        );

        verify(profileService).getProfile(USER_ID);
    }

    /**
     * 인증 정보가 없는 요청은 거부한다.
     */
    @Test
    void shouldRejectRequestWithoutAuthentication() {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getProfile(null)
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    /**
     * 인증되지 않은 사용자의 조회 요청은 거부한다.
     */
    @Test
    void shouldRejectUnauthenticatedUser() {

        when(authentication.isAuthenticated())
                .thenReturn(false);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getProfile(
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    /**
     * 잘못된 회원 인증 정보는 거부한다.
     */
    @Test
    void shouldRejectInvalidAuthenticatedUserId() {

        when(authentication.getName())
                .thenReturn("anonymousUser");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getProfile(
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    /**
     * 프로필 1단계 수정 응답의 캐싱을 방지한다.
     */
    @Test
    void shouldPreventCachingForStep1Response() {

        ProfileStep1Request request = new ProfileStep1Request(
                LocalDate.of(2000, 1, 1),
                "M",
                "11140",
                "서울특별시",
                "중구",
                null
        );

        when(profileService.saveProfileStep1(
                USER_ID,
                request
        )).thenReturn(createProfileResponse());

        var response = profileController.saveProfileStep1(
                authentication,
                request
        );

        assertProtectedResponse(response);

        verify(profileService)
                .saveProfileStep1(USER_ID, request);
    }

    /**
     * 프로필 2단계 수정 응답의 캐싱을 방지한다.
     */
    @Test
    void shouldPreventCachingForStep2Response() {

        ProfileStep2Request request = new ProfileStep2Request(
                (short) 3,
                "MONTHLY",
                null,
                null,
                "JEONSE",
                true,
                List.of(),
                false
        );

        when(profileService.saveProfileStep2(
                USER_ID,
                request
        )).thenReturn(createProfileResponse());

        var response = profileController.saveProfileStep2(
                authentication,
                request
        );

        assertProtectedResponse(response);

        assertEquals(
                new BigDecimal("3000000"),
                response.getBody().incomeAmount()
        );

        verify(profileService)
                .saveProfileStep2(USER_ID, request);
    }

    /**
     * 프로필 3단계 수정 응답의 캐싱을 방지한다.
     */
    @Test
    void shouldPreventCachingForStep3Response() {

        ProfileStep3Request request =
                mock(ProfileStep3Request.class);

        when(profileService.saveProfileStep3(
                USER_ID,
                request
        )).thenReturn(createProfileResponse());

        var response = profileController.saveProfileStep3(
                authentication,
                request
        );

        assertProtectedResponse(response);

        verify(profileService)
                .saveProfileStep3(USER_ID, request);
    }

    /**
     * 프로필 4단계 수정 응답의 캐싱을 방지한다.
     */
    @Test
    void shouldPreventCachingForStep4Response() {

        ProfileStep4Request request = new ProfileStep4Request(
                true,
                "v1.0",
                null,
                null
        );

        when(profileService.saveProfileStep4(
                USER_ID,
                request
        )).thenReturn(createProfileResponse());

        var response = profileController.saveProfileStep4(
                authentication,
                request
        );

        assertProtectedResponse(response);

        verify(profileService)
                .saveProfileStep4(USER_ID, request);
    }

    /**
     * 프로필 완료 응답의 캐싱을 방지한다.
     */
    @Test
    void shouldPreventCachingForCompleteProfileResponse() {

        when(profileService.completeProfile(USER_ID))
                .thenReturn(createProfileResponse());

        var response = profileController.completeProfile(
                authentication
        );

        assertProtectedResponse(response);

        verify(profileService).completeProfile(USER_ID);
    }

    /**
     * 인증 정보가 없는 프로필 수정 요청은 거부한다.
     */
    @Test
    void shouldRejectUnauthenticatedProfileUpdate() {

        ProfileStep2Request request = new ProfileStep2Request(
                (short) 3,
                "MONTHLY",
                null,
                null,
                "JEONSE",
                true,
                List.of(),
                false
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.saveProfileStep2(
                        null,
                        request
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    @Test
    void shouldReturnSensitiveProfileForAuthenticatedUser() {
        var expected = new ProfileSensitiveResponse(
                true,
                List.of("JA0302")
        );

        when(profileService.getSensitiveProfile(USER_ID))
                .thenReturn(expected);

        var response = profileController.getSensitiveProfile(
                authentication
        );

        assertEquals(
                HttpStatus.OK,
                response.getStatusCode()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        assertEquals(expected, response.getBody());

        verify(profileService)
                .getSensitiveProfile(USER_ID);
    }

    @Test
    void shouldReturnNoSensitiveCodesWhenNotAgreed() {
        var expected = new ProfileSensitiveResponse(
                false,
                null
        );

        when(profileService.getSensitiveProfile(USER_ID))
                .thenReturn(expected);

        var response = profileController.getSensitiveProfile(
                authentication
        );

        assertEquals(
                HttpStatus.OK,
                response.getStatusCode()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        assertNotNull(response.getBody());
        assertFalse(response.getBody().sensitiveAgreed());
        assertNull(response.getBody().sensitiveCodes());
    }

    @Test
    void shouldRejectSensitiveProfileWithoutAuthentication() {
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getSensitiveProfile(null)
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    @Test
    void shouldRejectUnauthenticatedSensitiveProfileRequest() {
        when(authentication.isAuthenticated())
                .thenReturn(false);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getSensitiveProfile(
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }

    @Test
    void shouldRejectInvalidSensitiveProfileUserId() {
        when(authentication.getName())
                .thenReturn("anonymousUser");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> profileController.getSensitiveProfile(
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(profileService);
    }
}