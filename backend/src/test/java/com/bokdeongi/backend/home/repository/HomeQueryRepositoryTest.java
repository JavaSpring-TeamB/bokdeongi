package com.bokdeongi.backend.home.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class HomeQueryRepositoryTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbcTemplate;
    private HomeQueryRepository repository;

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .build();

        jdbcTemplate = new JdbcTemplate(database);
        repository = new HomeQueryRepository(jdbcTemplate);

        jdbcTemplate.execute("""
                CREATE TABLE users (
                    id BIGINT PRIMARY KEY,
                    profile_version INT NOT NULL
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE benefits (
                    id BIGINT PRIMARY KEY,
                    status VARCHAR(30) NOT NULL,
                    title VARCHAR(255),
                    max_amount BIGINT,
                    annual_amount BIGINT,
                    amount_period VARCHAR(30),
                    apply_end DATE,
                    exclusions VARCHAR(4000),
                    amount_confidence DECIMAL(5, 2),
                    amount_source_quote VARCHAR(4000),
                    support_type VARCHAR(255),
                    amount_detail VARCHAR(4000),
                    rules_status VARCHAR(20) DEFAULT 'PENDING',
                    code_conflict BOOLEAN NOT NULL DEFAULT FALSE,
                    unparsed_conditions VARCHAR(4000),
                    target_scope VARCHAR(10),
                    target_text VARCHAR(65535)
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE eligibility_results (
                    user_id BIGINT NOT NULL,
                    benefit_id BIGINT NOT NULL,
                    profile_version INT NOT NULL,
                    result VARCHAR(30) NOT NULL,
                    near_miss BOOLEAN DEFAULT FALSE
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE sync_logs (
                    id BIGINT PRIMARY KEY,
                    operation VARCHAR(30),
                    status VARCHAR(30),
                    finished_at TIMESTAMP
                )
                """);
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    @Test
    void 현재_프로필의_활성_혜택만_집계한다() {

        jdbcTemplate.update("""
                INSERT INTO users VALUES (1, 2), (2, 1)
                """);

        jdbcTemplate.update("""
                INSERT INTO benefits (id, status) VALUES
                    (1, 'ACTIVE'),
                    (2, 'ACTIVE'),
                    (3, 'ACTIVE'),
                    (4, 'ACTIVE'),
                    (5, 'ACTIVE'),
                    (6, 'INACTIVE'),
                    (7, 'ACTIVE'),
                    (8, 'ACTIVE')
                """);

        jdbcTemplate.update("""
                INSERT INTO eligibility_results VALUES
                    (1, 1, 2, 'ELIGIBLE', FALSE),
                    (1, 2, 2, 'CONDITIONAL', FALSE),
                    (1, 3, 2, 'INELIGIBLE', FALSE),
                    (1, 4, 2, 'INELIGIBLE', TRUE),
                    (1, 5, 1, 'ELIGIBLE', FALSE),
                    (1, 6, 2, 'ELIGIBLE', FALSE),
                    (2, 7, 1, 'ELIGIBLE', FALSE)
                """);

        var result = repository.findEligibilityCounts(1L);

        assertThat(result.totalCount()).isEqualTo(4L);
        assertThat(result.eligibleCount()).isEqualTo(1L);
        assertThat(result.conditionalCount()).isEqualTo(1L);
        assertThat(result.ineligibleCount()).isEqualTo(2L);
    }

    @Test
    void 판정_결과가_없으면_모든_건수가_0이다() {

        jdbcTemplate.update("""
                INSERT INTO users VALUES (1, 1)
                """);

        var result = repository.findEligibilityCounts(1L);

        assertThat(result.totalCount()).isZero();
        assertThat(result.eligibleCount()).isZero();
        assertThat(result.conditionalCount()).isZero();
        assertThat(result.ineligibleCount()).isZero();
    }

    @Test
    void 마지막_SERVICE_LIST_성공_시각을_반환한다() {

        jdbcTemplate.update("""
                INSERT INTO sync_logs VALUES
                    (1, 'SERVICE_LIST', 'SUCCESS',
                        '2026-11-20 10:00:00'),
                    (2, 'SERVICE_LIST', 'SUCCESS',
                        '2026-11-21 10:00:00'),
                    (3, 'SERVICE_LIST', 'PARTIAL',
                        '2026-11-22 10:00:00'),
                    (4, 'SERVICE_LIST', 'FAILED',
                        '2026-11-23 10:00:00'),
                    (5, 'OTHER', 'SUCCESS',
                        '2026-11-24 10:00:00')
                """);

        LocalDateTime result =
                repository.findBenefitDataUpdatedAt();

        assertThat(result).isEqualTo(
                LocalDateTime.of(2026, 11, 21, 10, 0)
        );
    }

    @Test
    void 정상_동기화_이력이_없으면_null을_반환한다() {

        jdbcTemplate.update("""
                INSERT INTO sync_logs VALUES
                    (1, 'SERVICE_LIST', 'PARTIAL',
                        '2026-11-22 10:00:00'),
                    (2, 'SERVICE_LIST', 'FAILED',
                        '2026-11-23 10:00:00')
                """);

        assertThat(repository.findBenefitDataUpdatedAt())
                .isNull();
    }

    @Test
    void 현재_프로필의_적격_혜택과_금액_정보를_조회한다() {

        jdbcTemplate.update("""
                INSERT INTO users VALUES (1, 2), (2, 1)
                """);

        jdbcTemplate.update("""
                INSERT INTO benefits (
                    id,
                    status,
                    title,
                    max_amount,
                    annual_amount,
                    amount_period,
                    apply_end,
                    exclusions,
                    amount_confidence,
                    amount_source_quote,
                    support_type,
                    target_scope,
                    target_text
                ) VALUES (
                    1,
                    'ACTIVE',
                    '테스트 지원금',
                    100000,
                    1200000,
                    'MONTH',
                    '2026-12-31',
                    '[]',
                    0.80,
                    '월 10만원 지급',
                    '현금',
                    'PERSONAL',
                    '개인 생활지원 대상'
                )
                """);

        jdbcTemplate.update("""
                INSERT INTO benefits (id, status) VALUES
                    (2, 'ACTIVE'),
                    (3, 'ACTIVE'),
                    (4, 'INACTIVE'),
                    (5, 'ACTIVE'),
                    (6, 'ACTIVE')
                """);

        jdbcTemplate.update("""
                INSERT INTO eligibility_results VALUES
                    (1, 1, 2, 'ELIGIBLE', FALSE),
                    (1, 2, 2, 'CONDITIONAL', FALSE),
                    (1, 3, 1, 'ELIGIBLE', FALSE),
                    (1, 4, 2, 'ELIGIBLE', FALSE),
                    (2, 5, 1, 'ELIGIBLE', FALSE),
                    (1, 6, 2, 'INELIGIBLE', FALSE)
                """);

        var result = repository.findEligibleBenefits(1L);

        assertThat(result).hasSize(1);

        var benefit = result.get(0);

        assertThat(benefit.benefitId()).isEqualTo(1L);
        assertThat(benefit.title()).isEqualTo("테스트 지원금");
        assertThat(benefit.maxAmount()).isEqualTo(100000L);
        assertThat(benefit.annualAmount()).isEqualTo(1200000L);
        assertThat(benefit.amountPeriod()).isEqualTo("MONTH");

        assertThat(benefit.applyEnd())
                .isEqualTo(LocalDate.of(2026, 12, 31));

        assertThat(benefit.exclusions()).isEqualTo("[]");

        assertThat(benefit.amountConfidence())
                .isEqualByComparingTo(new BigDecimal("0.80"));

        assertThat(benefit.amountSourceQuote())
                .isEqualTo("월 10만원 지급");

        assertThat(benefit.supportType()).isEqualTo("현금");
        assertThat(benefit.amountDetail()).isNull();
        assertThat(benefit.rulesStatus()).isEqualTo("PENDING");
        assertThat(benefit.codeConflict()).isFalse();
        assertThat(benefit.unparsedConditions()).isNull();

        assertThat(benefit.targetScope()).isEqualTo("PERSONAL");
        assertThat(benefit.targetText()).isEqualTo("개인 생활지원 대상");
    }

    @Test
    void 금액_정보가_없는_적격_혜택도_조회한다() {

        jdbcTemplate.update("""
                INSERT INTO users VALUES (1, 1)
                """);

        jdbcTemplate.update("""
                INSERT INTO benefits (id, status, title)
                VALUES (1, 'ACTIVE', '금액 미확인 혜택')
                """);

        jdbcTemplate.update("""
                INSERT INTO eligibility_results VALUES
                    (1, 1, 1, 'ELIGIBLE', FALSE)
                """);

        var result = repository.findEligibleBenefits(1L);

        assertThat(result).hasSize(1);

        var benefit = result.get(0);

        assertThat(benefit.benefitId()).isEqualTo(1L);
        assertThat(benefit.title()).isEqualTo("금액 미확인 혜택");

        assertThat(benefit.maxAmount()).isNull();
        assertThat(benefit.annualAmount()).isNull();
        assertThat(benefit.amountPeriod()).isNull();
        assertThat(benefit.amountConfidence()).isNull();
        assertThat(benefit.amountSourceQuote()).isNull();
        assertThat(benefit.supportType()).isNull();
        assertThat(benefit.exclusions()).isNull();
        assertThat(benefit.amountDetail()).isNull();
        assertThat(benefit.rulesStatus()).isEqualTo("PENDING");
        assertThat(benefit.codeConflict()).isFalse();
        assertThat(benefit.unparsedConditions()).isNull();

        assertThat(benefit.targetScope()).isNull();
        assertThat(benefit.targetText()).isNull();
    }

    @Test
    void 정액_지급_규칙을_조회한다() {

        jdbcTemplate.update("""
                INSERT INTO users VALUES (1, 1)
                """);

        String amountDetail = """
                {
                    "paymentType": "FIXED",
                    "paymentAmount": 100000,
                    "annualPaymentCount": 12,
                    "verified": true,
                    "sourceQuote": "매월 10만원 지급"
                }
                """;

        jdbcTemplate.update("""
                INSERT INTO benefits (
                    id,
                    status,
                    title,
                    max_amount,
                    annual_amount,
                    amount_period,
                    support_type,
                    amount_detail,
                    rules_status,
                    code_conflict,
                    unparsed_conditions
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                1L,
                "ACTIVE",
                "테스트 정액 지원금",
                100000L,
                1200000L,
                "MONTH",
                "현금",
                amountDetail,
                "DONE",
                false,
                "[]"
        );

        jdbcTemplate.update("""
                INSERT INTO eligibility_results VALUES
                    (1, 1, 1, 'ELIGIBLE', FALSE)
                """);

        var result = repository.findEligibleBenefits(1L);

        assertThat(result).hasSize(1);

        var benefit = result.get(0);

        assertThat(benefit.amountDetail())
                .isEqualTo(amountDetail);

        assertThat(benefit.rulesStatus())
                .isEqualTo("DONE");

        assertThat(benefit.codeConflict())
                .isFalse();

        assertThat(benefit.unparsedConditions())
                .isEqualTo("[]");
    }
}