package com.bokdeongi.backend.benefit.recommend;

import com.bokdeongi.backend.benefit.recommend.RecommendHashtagResponse.HashtagCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RecommendControllerTest {

    private RecommendService service;
    private RecommendController controller;
    private Authentication authentication;

    private static final long USER_ID = 137L;

    @BeforeEach
    void setUp() {
        service = mock(RecommendService.class);
        controller = new RecommendController(service);
        authentication = mock(Authentication.class);

        when(authentication.isAuthenticated())
                .thenReturn(true);

        when(authentication.getName())
                .thenReturn(String.valueOf(USER_ID));
    }

    /**
     * 로그인 사용자 ID와 지역·분야 필터를 전달한다.
     */
    @Test
    void shouldReturnHashtagCountsForAuthenticatedUser() {
        RecommendHashtagResponse expected =
                new RecommendHashtagResponse(
                        false,
                        List.of(
                                new HashtagCount("주거", 3L, 3L, 6L),
                                new HashtagCount("청년", 0L, 0L, 0L)
                        )
                );

        when(service.hashtagCounts(
                USER_ID, "부산광역시", "주거"
        )).thenReturn(expected);

        ResponseEntity<RecommendHashtagResponse> response =
                controller.recommendedHashtags(
                        authentication,
                        "부산광역시",
                        "주거"
                );

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(response.getBody())
                .isEqualTo(expected);

        verify(service).hashtagCounts(
                USER_ID, "부산광역시", "주거"
        );
    }

    /**
     * 지역과 분야를 선택하지 않아도 조회할 수 있다.
     */
    @Test
    void shouldAllowMissingFilters() {
        RecommendHashtagResponse expected =
                new RecommendHashtagResponse(false, List.of());

        when(service.hashtagCounts(USER_ID, null, null))
                .thenReturn(expected);

        ResponseEntity<RecommendHashtagResponse> response =
                controller.recommendedHashtags(
                        authentication, null, null
                );

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(response.getBody())
                .isEqualTo(expected);

        verify(service).hashtagCounts(
                USER_ID, null, null
        );
    }

    /**
     * 로그인하지 않은 사용자의 요청은 거부한다.
     */
    @Test
    void shouldRejectUnauthenticatedRequest() {
        assertThatThrownBy(() ->
                controller.recommendedHashtags(null, null, null)
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(exception.getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        verifyNoInteractions(service);
    }

    /**
     * 인증되지 않은 사용자 요청은 거부한다.
     */
    @Test
    void shouldRejectInvalidAuthentication() {
        when(authentication.isAuthenticated())
                .thenReturn(false);

        assertThatThrownBy(() ->
                controller.recommendedHashtags(
                        authentication, null, null
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(exception.getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        verifyNoInteractions(service);
    }

    /**
     * 사용자 ID가 올바르지 않으면 요청을 거부한다.
     */
    @Test
    void shouldRejectInvalidUserId() {
        when(authentication.getName())
                .thenReturn("invalid-user");

        assertThatThrownBy(() ->
                controller.recommendedHashtags(
                        authentication, null, null
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(exception.getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        verifyNoInteractions(service);
    }
}