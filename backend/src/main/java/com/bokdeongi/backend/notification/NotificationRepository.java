package com.bokdeongi.backend.notification;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 알림 조회·읽음 처리 Repository.
 *
 * 새 테이블 없이 eligibility_results의 first_eligible_at(처음 해당된 시각)과
 * seen_at(확인한 시각)을 그대로 쓴다. seen_at은 HOME-02 확인 처리와 같은 칸이다.
 * 두 칸 모두 UTC다 (D-72).
 */
@Repository
public class NotificationRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public NotificationRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 현재 프로필 버전에서 '해당' 판정을 받은 혜택과 신청 상태를 조회한다.
     */
    public List<CandidateRow> findCandidates(long userId) {
        String sql = """
                SELECT
                    b.id AS benefit_id,
                    b.title,
                    b.apply_end,
                    er.first_eligible_at,
                    er.new_eligible_notification,
                    er.seen_at,
                    ub.app_status
                FROM eligibility_results er
                JOIN users u ON u.id = er.user_id
                JOIN benefits b ON b.id = er.benefit_id
                LEFT JOIN user_benefits ub
                       ON ub.user_id = er.user_id
                      AND ub.benefit_id = er.benefit_id
                WHERE er.user_id = :userId
                  AND er.profile_version = u.profile_version
                  AND er.result = 'ELIGIBLE'
                  AND b.status = 'ACTIVE'
                ORDER BY b.id
                """;

        return jdbcTemplate.query(
                sql,
                new MapSqlParameterSource("userId", userId),
                (rs, rowNum) -> new CandidateRow(
                        rs.getLong("benefit_id"),
                        rs.getString("title"),
                        rs.getObject("apply_end", LocalDate.class),
                        rs.getObject("first_eligible_at", LocalDateTime.class),
                        rs.getObject("seen_at", LocalDateTime.class),
                        rs.getString("app_status"),
                        rs.getObject("new_eligible_notification", Boolean.class)
                ));
    }

    /**
     * 기존 미분류 판정의 신규 여부를 판단할 때 쓰는 회원별 최초 해당 시각.
     */
    public LocalDateTime findFirstEligibleAt(long userId) {
        String sql = """
                SELECT MIN(first_eligible_at) AS first_at
                FROM eligibility_results
                WHERE user_id = :userId
                """;

        return jdbcTemplate.queryForObject(
                sql,
                new MapSqlParameterSource("userId", userId),
                (rs, rowNum) -> rs.getObject("first_at", LocalDateTime.class));
    }

    /**
     * 혜택 알림을 읽음 처리한다. 이미 확인한 혜택도 시각을 새로 기록한다
     * (마감 임박 알림은 마감 7일 전 이후에 확인했는지로 읽음을 판단하기 때문).
     *
     * @return 갱신된 행 수
     */
    public int markRead(long userId, Collection<Long> benefitIds, LocalDateTime readAtUtc) {
        if (benefitIds.isEmpty()) {
            return 0;
        }

        String sql = """
                UPDATE eligibility_results er
                JOIN users u ON u.id = er.user_id
                SET er.seen_at = :readAt
                WHERE er.user_id = :userId
                  AND er.benefit_id IN (:benefitIds)
                  AND er.profile_version = u.profile_version
                  AND er.result = 'ELIGIBLE'
                """;

        return jdbcTemplate.update(sql, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("benefitIds", benefitIds)
                .addValue("readAt", readAtUtc));
    }

    /**
     * 알림 후보 혜택.
     *
     * @param appStatus 신청 상태 (user_benefits), 신청 기록이 없으면 null
     */
    public record CandidateRow(
            long benefitId,
            String title,
            LocalDate applyEnd,
            LocalDateTime firstEligibleAt,
            LocalDateTime seenAt,
            String appStatus,
            Boolean newEligibleNotification
    ) {
    }
}
