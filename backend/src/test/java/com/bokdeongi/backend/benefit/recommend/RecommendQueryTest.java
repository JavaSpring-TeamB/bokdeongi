package com.bokdeongi.backend.benefit.recommend;

import com.bokdeongi.backend.benefit.recommend.RecommendQuery.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RecommendQueryTest {

    private JdbcTemplate jdbc;
    private RecommendQuery query;

    private static final long USER_ID = 137L;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        query = new RecommendQuery(jdbc);
    }

    /**
     * 로그인 사용자의 해당·조건부 혜택만 조회한다.
     * 비활성 혜택과 기업 대상 혜택은 제외한다.
     */
    @Test
    void shouldFilterEligibleAndConditionalBenefits() {
        query.hashtagRows(
                USER_ID,
                new Filter(null, null, null)
        );

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).query(
                sqlCaptor.capture(),
                any(RowMapper.class),
                eq(USER_ID)
        );

        assertThat(sqlCaptor.getValue())
                .contains("SELECT DISTINCT b.id, e.result, b.hashtags")
                .contains("FROM eligibility_results e")
                .contains("JOIN benefits b ON b.id = e.benefit_id")
                .contains("e.user_id = ?")
                .contains("b.status = 'ACTIVE'")
                .contains("b.target_scope IS NULL OR b.target_scope <> 'CORP'")
                .contains("e.result IN ('ELIGIBLE', 'CONDITIONAL')")
                .doesNotContain("NEAR_MISS")
                .doesNotContain("LIMIT")
                .doesNotContain("OFFSET")
                .doesNotContain("ORDER BY");
    }

    /**
     * 선택한 지역·분야 필터를 적용하고
     * 선택된 해시태그는 집계 조건에서 제외한다.
     */
    @Test
    void shouldApplyRegionAndFieldButIgnoreHashtag() {
        query.hashtagRows(
                USER_ID,
                new Filter(
                        "부산광역시",
                        "주거",
                        "청년"
                )
        );

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).query(
                sqlCaptor.capture(),
                any(RowMapper.class),
                eq(USER_ID),
                eq("부산광역시"),
                eq("주거")
        );

        assertThat(sqlCaptor.getValue())
                .contains("rg.sido_name = ?")
                .contains("b.service_field = ?")
                .doesNotContain("JSON_CONTAINS")
                .doesNotContain("JSON_QUOTE")
                .doesNotContain("LIMIT")
                .doesNotContain("OFFSET");
    }

    /**
     * 전국 지역 필터는 기존 맞춤 혜택 조회와
     * 동일하게 적용한다.
     */
    @Test
    void shouldApplyNationwideRegionFilter() {
        query.hashtagRows(
                USER_ID,
                new Filter("전국", null, null)
        );

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).query(
                sqlCaptor.capture(),
                any(RowMapper.class),
                eq(USER_ID)
        );

        assertThat(sqlCaptor.getValue())
                .contains("rg.sido_name IS NULL")
                .doesNotContain("rg.sido_name = ?")
                .doesNotContain("b.service_field = ?");
    }

    /**
     * 지역·분야가 선택되지 않으면
     * 해당 필터 조건을 추가하지 않는다.
     */
    @Test
    void shouldNotApplyUnselectedFilters() {
        query.hashtagRows(
                USER_ID,
                new Filter(null, null, "주거")
        );

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).query(
                sqlCaptor.capture(),
                any(RowMapper.class),
                eq(USER_ID)
        );

        assertThat(sqlCaptor.getValue())
                .doesNotContain("rg.sido_name = ?")
                .doesNotContain("rg.sido_name IS NULL")
                .doesNotContain("b.service_field = ?")
                .doesNotContain("JSON_CONTAINS")
                .doesNotContain("LIMIT")
                .doesNotContain("OFFSET");
    }

    /**
     * 0건인 해시태그도 반환할 수 있도록
     * 활성 해시태그 사전 전체를 조회한다.
     */
    @Test
    void shouldLoadAllActiveHashtagNamesInOrder() {
        query.hashtagNames();

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).query(
                sqlCaptor.capture(),
                any(RowMapper.class)
        );

        assertThat(sqlCaptor.getValue())
                .contains("SELECT name")
                .contains("FROM hashtags")
                .contains("WHERE active = TRUE")
                .contains("ORDER BY sort_order, id")
                .doesNotContain("LIMIT")
                .doesNotContain("OFFSET");
    }
}