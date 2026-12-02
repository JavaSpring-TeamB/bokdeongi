package com.bokdeongi.backend.home.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HomeCalendarRepositoryTest {

    private JdbcTemplate jdbcTemplate;
    private HomeCalendarRepository repository;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        repository = new HomeCalendarRepository(jdbcTemplate);
    }

    @Test
    void upcomingDeadlinesShouldFilterDayPrecision() {
        LocalDate startDate = LocalDate.of(2026, 11, 19);
        LocalDate endDate = LocalDate.of(2026, 11, 30);

        repository.findUpcomingDeadlines(startDate, endDate);

        var sqlCaptor =
                org.mockito.ArgumentCaptor.forClass(String.class);

        verify(jdbcTemplate).query(
                sqlCaptor.capture(),
                any(org.springframework.jdbc.core.RowMapper.class),
                org.mockito.ArgumentMatchers.eq(startDate),
                org.mockito.ArgumentMatchers.eq(endDate)
        );

        String sql = sqlCaptor.getValue();

        assertThat(sql).contains("b.date_precision = 'DAY'");
        assertThat(sql).contains("b.date_status = 'PARSED'");
        assertThat(sql).contains("LIMIT 10");
    }

    /**
     * 현재 사용자 프로필 기준 적격 마감 혜택의
     * SQL 조회 조건을 검증한다.
     */
    @Test
    void eligibleUpcomingDeadlinesShouldFilterCurrentProfile() {
        long userId = 137L;
        LocalDate startDate = LocalDate.of(2026, 11, 19);
        LocalDate endDate = LocalDate.of(2026, 11, 30);

        repository.findEligibleUpcomingDeadlines(
                userId,
                startDate,
                endDate
        );

        var sqlCaptor =
                org.mockito.ArgumentCaptor.forClass(String.class);

        verify(jdbcTemplate).query(
                sqlCaptor.capture(),
                any(org.springframework.jdbc.core.RowMapper.class),
                eq(userId),
                eq(startDate),
                eq(endDate)
        );

        String sql = sqlCaptor.getValue();

        assertThat(sql)
                .contains("FROM eligibility_results er")
                .contains("JOIN users u ON u.id = er.user_id")
                .contains("JOIN benefits b ON b.id = er.benefit_id")
                .contains("er.user_id = ?")
                .contains("er.profile_version = u.profile_version")
                .contains("er.result = 'ELIGIBLE'")
                .contains("b.status = 'ACTIVE'")
                .contains("b.apply_end BETWEEN ? AND ?")
                .contains("b.date_status = 'PARSED'")
                .contains("b.date_precision = 'DAY'")
                .contains("ORDER BY b.apply_end ASC, b.id ASC")
                .contains("LIMIT 10");
    }
}