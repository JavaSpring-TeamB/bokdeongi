package com.bokdeongi.backend.benefit.recommend;

import com.bokdeongi.backend.benefit.recommend.RecommendQuery.Filter;
import com.bokdeongi.backend.benefit.recommend.RecommendQuery.HashtagRow;
import com.bokdeongi.backend.benefit.recommend.RecommendHashtagResponse.HashtagCount;
import com.bokdeongi.backend.eligibility.service.EligibilityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RecommendServiceTest {

    private RecommendQuery query;
    private EligibilityService eligibility;
    private RecommendService service;

    private static final long USER_ID = 137L;

    @BeforeEach
    void setUp() {
        query = mock(RecommendQuery.class);
        eligibility = mock(EligibilityService.class);
        service = new RecommendService(query, eligibility);

        RecommendQuery.Freshness fresh =
                mock(RecommendQuery.Freshness.class);

        when(fresh.resultCount()).thenAnswer(invocation ->
                ((Number) invocation.callRealMethod()).longValue());

        doReturn(1L).when(fresh).resultCount();

        when(query.freshness(USER_ID))
                .thenReturn(fresh);
    }

    /**
     * 해당·조건부 혜택만 합산하고
     * 아깝게 탈락 혜택은 집계하지 않는다.
     */
    @Test
    void shouldCountEligibleAndConditionalOnly() {
        Filter filter = new Filter(null, null, null);

        when(query.hashtagNames())
                .thenReturn(List.of("주거", "청년"));

        when(query.hashtagRows(USER_ID, filter))
                .thenReturn(List.of(
                        new HashtagRow(1L, "ELIGIBLE", "[\"주거\"]"),
                        new HashtagRow(2L, "ELIGIBLE", "[\"주거\"]"),
                        new HashtagRow(3L, "ELIGIBLE", "[\"주거\"]"),
                        new HashtagRow(4L, "CONDITIONAL", "[\"주거\"]"),
                        new HashtagRow(5L, "CONDITIONAL", "[\"주거\"]"),
                        new HashtagRow(6L, "CONDITIONAL", "[\"주거\"]"),
                        new HashtagRow(7L, "NEAR_MISS", "[\"주거\"]"),
                        new HashtagRow(8L, "NEAR_MISS", "[\"주거\"]")
                ));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.tags()).containsExactly(
                new HashtagCount("주거", 3L, 3L, 6L),
                new HashtagCount("청년", 0L, 0L, 0L)
        );
    }

    /**
     * 지역과 분야 필터를 정상적으로 전달한다.
     */
    @Test
    void shouldApplyRegionAndFieldFilters() {
        Filter filter = new Filter(
                "부산광역시", "주거", null
        );

        when(query.hashtagNames())
                .thenReturn(List.of("주거"));

        when(query.hashtagRows(USER_ID, filter))
                .thenReturn(List.of());

        service.hashtagCounts(
                USER_ID, "부산광역시", "주거"
        );

        verify(query).hashtagRows(USER_ID, filter);
    }

    /**
     * 전체 선택과 빈 문자열을 필터 없음으로 처리한다.
     */
    @Test
    void shouldNormalizeEmptyFilters() {
        Filter filter = new Filter(null, null, null);

        service.hashtagCounts(USER_ID, "all", " ");

        verify(query).hashtagRows(USER_ID, filter);
    }

    /**
     * 집계 대상 혜택이 없어도 활성 해시태그를
     * 모두 0건으로 반환한다.
     */
    @Test
    void shouldIncludeZeroCountHashtags() {
        when(query.hashtagNames())
                .thenReturn(List.of("주거", "청년", "교육"));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.tags()).containsExactly(
                new HashtagCount("주거", 0L, 0L, 0L),
                new HashtagCount("청년", 0L, 0L, 0L),
                new HashtagCount("교육", 0L, 0L, 0L)
        );
    }

    /**
     * 동일 혜택의 중복 해시태그는 한 번만 집계한다.
     */
    @Test
    void shouldNotCountDuplicateHashtags() {
        Filter filter = new Filter(null, null, null);

        when(query.hashtagNames())
                .thenReturn(List.of("주거", "청년"));

        when(query.hashtagRows(USER_ID, filter))
                .thenReturn(List.of(
                        new HashtagRow(
                                1L,
                                "ELIGIBLE",
                                "[\"주거\", \"주거\", \"청년\"]"
                        )
                ));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.tags()).containsExactly(
                new HashtagCount("주거", 1L, 0L, 1L),
                new HashtagCount("청년", 1L, 0L, 1L)
        );
    }

    /**
     * 활성 해시태그 사전에 없는 값은 집계하지 않는다.
     */
    @Test
    void shouldIgnoreUnknownHashtags() {
        Filter filter = new Filter(null, null, null);

        when(query.hashtagNames())
                .thenReturn(List.of("주거"));

        when(query.hashtagRows(USER_ID, filter))
                .thenReturn(List.of(
                        new HashtagRow(
                                1L,
                                "ELIGIBLE",
                                "[\"주거\", \"비활성태그\"]"
                        )
                ));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.tags()).containsExactly(
                new HashtagCount("주거", 1L, 0L, 1L)
        );
    }

    /**
     * 이전 프로필 버전의 판정 결과가 남아 있으면
     * 자격 재판정 진행 중으로 반환한다.
     */
    @Test
    void shouldReturnUpdatingWhenResultsAreOutdated() {
        when(query.freshness(USER_ID))
                .thenReturn(new RecommendQuery.Freshness(
                        3, 2, 10L
                ));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.updating()).isTrue();

        verify(eligibility, never()).judgeUser(USER_ID);
    }

    /**
     * 현재 프로필 버전과 판정 결과 버전이 같으면
     * 자격 재판정 완료 상태로 반환한다.
     */
    @Test
    void shouldReturnNotUpdatingWhenResultsAreCurrent() {
        when(query.freshness(USER_ID))
                .thenReturn(new RecommendQuery.Freshness(
                        3, 3, 10L
                ));

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.updating()).isFalse();

        verify(eligibility, never()).judgeUser(USER_ID);
    }

    /**
     * 저장된 판정 결과가 없으면 최초 자격 판정을 수행한다.
     */
    @Test
    void shouldJudgeUserWhenNoResultsExist() {
        when(query.freshness(USER_ID))
                .thenReturn(
                        new RecommendQuery.Freshness(1, null, 0L),
                        new RecommendQuery.Freshness(1, 1, 10L)
                );

        RecommendHashtagResponse response =
                service.hashtagCounts(USER_ID, null, null);

        assertThat(response.updating()).isFalse();

        verify(eligibility).judgeUser(USER_ID);
        verify(query, times(2)).freshness(USER_ID);
    }
}