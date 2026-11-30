package com.bokdeongi.backend.home.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HomeExclusionRepositoryTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbcTemplate;
    private HomeExclusionRepository repository;

    @BeforeEach
    void setUp() {

        database = new EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .build();

        jdbcTemplate = new JdbcTemplate(database);
        repository = new HomeExclusionRepository(jdbcTemplate);

        jdbcTemplate.execute("""
                CREATE TABLE benefits (
                    id BIGINT PRIMARY KEY
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE benefit_exclusion_groups (
                    id BIGINT PRIMARY KEY,
                    group_name VARCHAR(255) NOT NULL UNIQUE,
                    source_quote VARCHAR(4000) NOT NULL,
                    max_select_count INT NOT NULL,
                    CHECK (max_select_count >= 1)
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE benefit_exclusion_members (
                    group_id BIGINT NOT NULL,
                    benefit_id BIGINT NOT NULL,

                    PRIMARY KEY (group_id, benefit_id),

                    FOREIGN KEY (group_id)
                        REFERENCES benefit_exclusion_groups(id)
                        ON DELETE CASCADE,

                    FOREIGN KEY (benefit_id)
                        REFERENCES benefits(id)
                        ON DELETE CASCADE
                )
                """);

        jdbcTemplate.update("""
                INSERT INTO benefits (id) VALUES
                    (1), (2), (3), (4), (5), (6)
                """);

        jdbcTemplate.update("""
                INSERT INTO benefit_exclusion_groups (
                    id,
                    group_name,
                    source_quote,
                    max_select_count
                ) VALUES
                    (1, '테스트 중복 그룹 A', '택1, 중복 불가', 1),
                    (2, '테스트 중복 그룹 B', '최대 2개 선택', 2),
                    (3, '테스트 중복 그룹 C', '택1, 중복 불가', 1)
                """);

        jdbcTemplate.update("""
                INSERT INTO benefit_exclusion_members (
                    group_id,
                    benefit_id
                ) VALUES
                    (1, 1),
                    (1, 2),
                    (1, 3),
                    (2, 3),
                    (2, 4),
                    (2, 5),
                    (3, 6)
                """);
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    @Test
    void 관련_그룹의_전체_구성원을_조회한다() {

        var result = repository.findExclusionMembers(
                List.of(1L)
        );

        assertThat(result).hasSize(3);

        assertThat(result)
                .extracting(row -> row.benefitId())
                .containsExactly(1L, 2L, 3L);

        assertThat(result)
                .allSatisfy(row -> {
                    assertThat(row.groupId()).isEqualTo(1L);
                    assertThat(row.groupName())
                            .isEqualTo("테스트 중복 그룹 A");
                    assertThat(row.sourceQuote())
                            .isEqualTo("택1, 중복 불가");
                    assertThat(row.maxSelectCount())
                            .isEqualTo(1);
                });
    }

    @Test
    void 여러_혜택의_관련_그룹을_조회한다() {

        var result = repository.findExclusionMembers(
                List.of(1L, 4L)
        );

        assertThat(result).hasSize(6);

        assertThat(result)
                .extracting(row -> row.groupId())
                .containsExactly(
                        1L, 1L, 1L,
                        2L, 2L, 2L
                );

        assertThat(result)
                .filteredOn(row -> row.groupId().equals(2L))
                .allSatisfy(row ->
                        assertThat(row.maxSelectCount())
                                .isEqualTo(2)
                );
    }

    @Test
    void 하나의_혜택이_여러_그룹에_속하면_모두_조회한다() {

        var result = repository.findExclusionMembers(
                List.of(3L)
        );

        assertThat(result).hasSize(6);

        assertThat(result)
                .extracting(row -> row.groupId())
                .containsExactly(
                        1L, 1L, 1L,
                        2L, 2L, 2L
                );
    }

    @Test
    void 동일한_혜택_ID가_중복되어도_결과는_중복되지_않는다() {

        var result = repository.findExclusionMembers(
                List.of(1L, 1L, 2L, 2L)
        );

        assertThat(result).hasSize(3);

        assertThat(result)
                .extracting(row -> row.benefitId())
                .containsExactly(1L, 2L, 3L);
    }

    @Test
    void 관련_그룹이_없으면_빈_리스트를_반환한다() {

        var result = repository.findExclusionMembers(
                List.of(999L)
        );

        assertThat(result).isEmpty();
    }

    @Test
    void 혜택_ID_목록이_비어있으면_빈_리스트를_반환한다() {

        var result = repository.findExclusionMembers(
                List.of()
        );

        assertThat(result).isEmpty();
    }

    @Test
    void 혜택_ID_목록이_null이면_빈_리스트를_반환한다() {

        var result = repository.findExclusionMembers(null);

        assertThat(result).isEmpty();
    }
}