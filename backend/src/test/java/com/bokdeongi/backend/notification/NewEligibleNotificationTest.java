package com.bokdeongi.backend.notification;

import com.bokdeongi.backend.common.crypto.FieldEncryptionService;
import com.bokdeongi.backend.eligibility.EligibilityJudge;
import com.bokdeongi.backend.eligibility.service.EligibilityBatch;
import com.bokdeongi.backend.eligibility.service.EligibilityService;
import com.bokdeongi.backend.eligibility.store.BenefitTarget;
import com.bokdeongi.backend.eligibility.store.EligibilityStore;
import com.bokdeongi.backend.eligibility.store.ProfileRow;
import com.bokdeongi.backend.eligibility.store.ResultRow;
import com.bokdeongi.backend.eligibility.store.RuleRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.json.JsonCompareMode.STRICT;

class NewEligibleNotificationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final LocalDateTime FIRST = TODAY.atTime(6, 37, 38);
    private static final BenefitTarget BASE = benefit(1);
    private static final BenefitTarget PREGNANCY = benefit(2);
    private static final Map<Long, List<RuleRow>> RULES = Map.of(2L, List.of(
            new RuleRow(1, 2, 0, "SENSITIVE", "IN", "[\"JA0302\"]", "CODE", "임산부", null)));

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private EligibilityStore store;
    private TransactionTemplate transaction;
    private NotificationService notifications;
    private final EligibilityBatch batch = new EligibilityBatch(new EligibilityJudge());

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        jdbc = new JdbcTemplate(database);
        jdbc.execute("SET MODE MySQL");
        jdbc.execute("""
                CREATE TABLE users (
                    id BIGINT PRIMARY KEY, profile_version INT NOT NULL, profile_completed_version INT,
                    profile_completed_at TIMESTAMP, birth_date DATE, gender VARCHAR, sido_name VARCHAR,
                    sigungu_name VARCHAR, median_income_pct DECIMAL, household_size INT, household_type_codes VARCHAR,
                    status_codes VARCHAR, housing_type VARCHAR, has_house BOOLEAN, marital_status VARCHAR,
                    children_count INT, youngest_child_birth_year INT, welfare_status VARCHAR, answers VARCHAR,
                    sensitive_enc VARBINARY
                )
                """);
        jdbc.execute("""
                CREATE TABLE eligibility_results (
                    user_id BIGINT, benefit_id BIGINT, result VARCHAR NOT NULL, previous_result VARCHAR,
                    near_miss BOOLEAN, near_miss_reason VARCHAR, missing_fields VARCHAR, trace VARCHAR,
                    profile_version INT NOT NULL, new_eligible_notification BOOLEAN,
                    first_eligible_at TIMESTAMP(6), evaluated_at TIMESTAMP(6), seen_at TIMESTAMP(6),
                    PRIMARY KEY (user_id, benefit_id)
                )
                """);
        jdbc.execute("CREATE TABLE benefits (id BIGINT PRIMARY KEY, title VARCHAR, apply_end DATE, status VARCHAR)");
        jdbc.execute("CREATE TABLE user_benefits (user_id BIGINT, benefit_id BIGINT, app_status VARCHAR)");
        jdbc.update("INSERT INTO users (id, profile_version) VALUES (1, 1)");
        jdbc.update("INSERT INTO benefits VALUES (1, '기본 혜택', NULL, 'ACTIVE'), (2, '임산부 혜택', NULL, 'ACTIVE')");
        store = new EligibilityStore(jdbc);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database));
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T06:40:00Z"), ZoneId.of("Asia/Seoul"));
        notifications = new NotificationService(new NotificationRepository(new NamedParameterJdbcTemplate(jdbc)), clock);
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    @Test
    void pregnancyBecomesNewWithinOneHourAndKeepsItsFirstClassification() throws Exception {
        judge(FIRST);
        assertThat(store.loadResults(1).get(2L).result()).isEqualTo("CONDITIONAL");
        assertThat(notifications.getNotifications(1).items()).isEmpty();

        edit(2, "[]");
        judge(FIRST.plusSeconds(2));
        assertThat(store.loadResults(1).get(2L).result()).isEqualTo("INELIGIBLE");
        assertThat(notifications.getNotifications(1).items()).isEmpty();

        completeProfile(3);
        judge(FIRST.plusSeconds(4));
        assertThat(notifications.getNotifications(1).items()).isEmpty();

        edit(4, "[\"JA0302\"]");
        judge(FIRST.plusSeconds(7));
        var firstResponse = notifications.getNotifications(1);
        assertThat(firstResponse.items()).extracting(NotificationResponse.Item::id).containsExactly("NEW_ELIGIBLE-2");
        assertThat(firstResponse.unreadCount()).isEqualTo(1);

        judge(FIRST.plusMinutes(1));
        assertThat(notifications.getNotifications(1)).isEqualTo(firstResponse);
        assertThat(notifications.getNotifications(1)).isEqualTo(firstResponse);

        MockMvcBuilders.standaloneSetup(new NotificationController(notifications)).build()
                .perform(get("/api/notifications").principal(new TestingAuthenticationToken("1", null)))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"unreadCount":1,"popup":{"newEligibleCount":1,"closingSoonCount":0},"items":[{
                          "id":"NEW_ELIGIBLE-2","type":"NEW_ELIGIBLE","benefitId":2,"title":"임산부 혜택",
                          "applyEnd":null,"dDay":null,"read":false,"occurredAt":"2026-12-04T15:37:45+09:00"
                        }]}
                        """, STRICT));

        edit(5, "[]");
        judge(FIRST.plusMinutes(2));
        assertThat(notifications.getNotifications(1).items()).isEmpty();

        edit(6, "[\"JA0302\"]");
        judge(FIRST.plusMinutes(3));
        assertThat(notifications.getNotifications(1)).isEqualTo(firstResponse);

        jdbc.update("UPDATE eligibility_results SET seen_at = ? WHERE user_id = 1 AND benefit_id = 2",
                FIRST.plusMinutes(3));
        judge(FIRST.plusMinutes(4));
        var readResponse = notifications.getNotifications(1);
        assertThat(readResponse.items()).hasSize(1).allMatch(NotificationResponse.Item::read);
        assertThat(readResponse.unreadCount()).isZero();
        assertThat(readResponse.popup().newEligibleCount()).isZero();
    }

    @Test
    void rejectsAnOlderSnapshotAndSuppressesBenefitsFirstEligibleAtCompletion() {
        judge(FIRST);
        ProfileRow beforeCompletion = profile();
        List<ResultRow> staleRows = calculate(beforeCompletion, FIRST.plusSeconds(2));

        completeProfile(2);
        edit(2, "[\"JA0302\"]");
        ProfileRow completion = profile();
        assertThat(beforeCompletion.afterProfileCompletion()).isFalse();
        assertThat(completion.afterProfileCompletion()).isFalse();
        judge(FIRST.plusSeconds(4));
        assertThat(save(beforeCompletion, staleRows)).isFalse();
        assertThat(store.loadResults(1).get(2L).result()).isEqualTo("ELIGIBLE");
        assertThat(notifications.getNotifications(1).items()).isEmpty();

        edit(3, "[]");
        judge(FIRST.plusSeconds(8));
        edit(4, "[\"JA0302\"]");
        judge(FIRST.plusHours(2));
        assertThat(notifications.getNotifications(1).items()).isEmpty();
    }

    @Test
    void conditionalCanBecomeNewWhenTheEditOverlapsCompletionAndWritesKeepTheFirstTimestamp() {
        judge(FIRST);
        completeProfile(2);
        ProfileRow completion = profile();
        List<ResultRow> completionRows = calculate(completion, FIRST.plusSeconds(1));
        assertThat(store.loadResults(1).get(2L).result()).isEqualTo("CONDITIONAL");

        edit(3, "[\"JA0302\"]");
        ProfileRow edited = profile();
        assertThat(edited.afterProfileCompletion()).isTrue();
        List<ResultRow> first = calculate(edited, FIRST.plusSeconds(3));
        List<ResultRow> overlapping = calculate(edited, FIRST.plusSeconds(5));
        assertThat(save(edited, first)).isTrue();
        var expected = notifications.getNotifications(1);
        assertThat(expected.items()).extracting(NotificationResponse.Item::id).containsExactly("NEW_ELIGIBLE-2");
        assertThat(save(edited, overlapping)).isTrue();
        assertThat(save(completion, completionRows)).isFalse();
        assertThat(notifications.getNotifications(1)).isEqualTo(expected);
    }

    @Test
    void legacyClassificationKeepsTheExistingTimeWindowAndClosingSoonCounts() {
        jdbc.update("UPDATE users SET profile_completed_at = ?", FIRST);
        jdbc.update("UPDATE benefits SET apply_end = ? WHERE id = 1", TODAY.plusDays(7));
        jdbc.update("""
                INSERT INTO eligibility_results (user_id, benefit_id, result, profile_version, first_eligible_at)
                VALUES (1, 1, 'ELIGIBLE', 1, ?), (1, 2, 'ELIGIBLE', 1, ?)
                """, FIRST, FIRST.plusSeconds(7));
        edit(2, "[\"JA0302\"]");
        judge(FIRST.plusMinutes(1));

        var response = notifications.getNotifications(1);
        assertThat(response.items()).extracting(NotificationResponse.Item::id).containsExactly("CLOSING_SOON-1");
        assertThat(response.popup()).isEqualTo(new NotificationResponse.Popup(0, 1));
        assertThat(response.unreadCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM eligibility_results WHERE new_eligible_notification IS NULL",
                Integer.class)).isEqualTo(2);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logsBatchTimingsOnlyAfterTheTransactionCompletes(CapturedOutput output) {
        EligibilityStore measuredStore = spy(store);
        doReturn(List.of(BASE, PREGNANCY)).when(measuredStore).loadActiveBenefits();
        doReturn(RULES).when(measuredStore).loadRulesOfActiveBenefits();
        doReturn(Map.of()).when(measuredStore).loadRegionNames();
        EligibilityService service = new EligibilityService(measuredStore, mock(FieldEncryptionService.class));

        transaction.executeWithoutResult(status -> {
            assertThat(service.judgeUser(1)).isEqualTo(2);
            assertThat(output.getOut()).doesNotContain("재판정 회원 1:");
        });

        assertThat(output.getOut()).containsPattern(
                "재판정 회원 1: 공고 2건 → 결과 2건\\(새로 2, 갱신 0\\) · 읽기 \\d+ms, 판정 \\d+ms, 저장 \\d+ms"
                        + " \\(인자 준비 \\d+ms, 잠금 조회 \\d+ms\\(대기 포함\\), INSERT \\d+ms, UPDATE 0ms\\)"
                        + ", 저장 후 트랜잭션 완료까지 \\d+ms\\(커밋 포함 근사\\), 합계 \\d+ms");
    }

    private static BenefitTarget benefit(long id) {
        return new BenefitTarget(id, null, "PERSONAL", "PARSED", null, null, "ALWAYS");
    }

    private ProfileRow profile() {
        return store.loadProfile(1, bytes -> new String(bytes, StandardCharsets.UTF_8)).orElseThrow();
    }

    private void completeProfile(int version) {
        jdbc.update("UPDATE users SET profile_version = ?, profile_completed_version = ?, profile_completed_at = ?",
                version, version, FIRST);
    }

    private void edit(int version, String sensitiveCodes) {
        jdbc.update("UPDATE users SET profile_version = ?, sensitive_enc = ?",
                version, sensitiveCodes.getBytes(StandardCharsets.UTF_8));
    }

    private List<ResultRow> calculate(ProfileRow profile, LocalDateTime at) {
        return batch.judgeAll(profile, List.of(BASE, PREGNANCY), RULES, Map.of(), store.loadResults(1), TODAY, at);
    }

    private void judge(LocalDateTime at) {
        ProfileRow profile = profile();
        assertThat(save(profile, calculate(profile, at))).isTrue();
    }

    private boolean save(ProfileRow profile, List<ResultRow> rows) {
        return Boolean.TRUE.equals(transaction.execute(
                status -> store.saveResults(1, profile.profileVersion(), rows).saved()));
    }
}
