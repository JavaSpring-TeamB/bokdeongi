package com.bokdeongi.backend.home.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * HOME-01 중복 수급 제한 그룹 조회 Repository
 */
@Repository
public class HomeExclusionRepository {

    private final JdbcTemplate jdbcTemplate;

    public HomeExclusionRepository(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 해당 혜택과 관련된 중복 수급 제한 그룹을 조회한다.
     *
     * 관련 그룹의 전체 구성원을 조회하여
     * 중복 수급 제한 관계를 확인할 수 있도록 한다.
     */
    public List<ExclusionMemberRow> findExclusionMembers(
            List<Long> benefitIds
    ) {

        if (benefitIds == null || benefitIds.isEmpty()) {
            return List.of();
        }

        List<Long> distinctIds = benefitIds.stream()
                .distinct()
                .toList();

        String placeholders = String.join(
                ",",
                Collections.nCopies(distinctIds.size(), "?")
        );

        String sql = """
                SELECT
                    g.id AS group_id,
                    g.group_name,
                    g.source_quote,
                    g.max_select_count,
                    m.benefit_id
                FROM benefit_exclusion_groups g
                JOIN benefit_exclusion_members m
                    ON g.id = m.group_id
                WHERE EXISTS (
                    SELECT 1
                    FROM benefit_exclusion_members target
                    WHERE target.group_id = g.id
                      AND target.benefit_id IN (%s)
                )
                ORDER BY g.id, m.benefit_id
                """.formatted(placeholders);

        List<Object> parameters =
                new ArrayList<>(distinctIds);

        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new ExclusionMemberRow(
                        rs.getLong("group_id"),
                        rs.getString("group_name"),
                        rs.getString("source_quote"),
                        rs.getInt("max_select_count"),
                        rs.getLong("benefit_id")
                ),
                parameters.toArray()
        );
    }

    /**
     * 중복 수급 그룹과 소속 혜택 조회 결과
     */
    public record ExclusionMemberRow(
            Long groupId,
            String groupName,
            String sourceQuote,
            int maxSelectCount,
            Long benefitId
    ) {
    }
}