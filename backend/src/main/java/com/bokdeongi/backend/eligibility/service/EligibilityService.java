package com.bokdeongi.backend.eligibility.service;

import com.bokdeongi.backend.common.crypto.FieldEncryptionService;
import com.bokdeongi.backend.eligibility.EligibilityJudge;
import com.bokdeongi.backend.eligibility.store.BenefitTarget;
import com.bokdeongi.backend.eligibility.store.EligibilityStore;
import com.bokdeongi.backend.eligibility.store.EligibilityStore.SaveResult;
import com.bokdeongi.backend.eligibility.store.ProfileRow;
import com.bokdeongi.backend.eligibility.store.ResultRow;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 회원 한 명의 혜택 전체를 판정해 eligibility_results에 저장한다 (ELIG-01, PROF-05 재매칭).
 *
 * <p>보통은 프로필이 저장된 뒤 {@link ProfileChangedEvent}로 비동기 호출된다. 이전 결과는 previous_result로,
 * 처음 해당된 시각은 first_eligible_at으로 이어받는다. 민감 항목은 sensitive_enc를 복호화해 판정에만 쓰고 저장하지 않는다.
 */
@Service
public class EligibilityService {

    private static final Logger log = LoggerFactory.getLogger(EligibilityService.class);

    /** 신청 마감·나이 계산은 한국 날짜 기준 */
    static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final EligibilityStore store;
    private final FieldEncryptionService encryption;
    private final EligibilityBatch batch;
    private final Clock clock;

    // 생성자가 하나여야 스프링이 자동 주입한다. 판정 계산은 EligibilityBatch 단위 테스트로 검증한다
    public EligibilityService(EligibilityStore store, FieldEncryptionService encryption) {
        this.store = store;
        this.encryption = encryption;
        this.batch = new EligibilityBatch(new EligibilityJudge());
        this.clock = Clock.systemUTC();
    }

    /**
     * @return 저장한 결과 수. 회원이 없거나 판정 중 프로필 버전이 바뀌었으면 0
     */
    @Transactional
    public int judgeUser(long userId) {
        long start = System.nanoTime();
        ProfileRow profile = store.loadProfile(userId, this::decryptSensitive).orElse(null);
        if (profile == null) {
            return 0;
        }
        List<BenefitTarget> benefits = store.loadActiveBenefits();
        var rules = store.loadRulesOfActiveBenefits();
        var regions = store.loadRegionNames();
        var existing = store.loadResults(userId);
        long loaded = System.nanoTime();
        List<ResultRow> rows = batch.judgeAll(profile, benefits, rules, regions, existing, today(), now());
        long judged = System.nanoTime();
        long updates = rows.stream().filter(ResultRow::exists).count();
        SaveResult save = store.saveResults(userId, profile.profileVersion(), rows);
        if (!save.saved()) {
            return 0;
        }
        long saved = System.nanoTime();
        int benefitCount = benefits.size();
        int resultCount = rows.size();
        // JDBC commit() 자체 대신 트랜잭션의 완료 콜백까지 걸린 시간을 측정한다.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    long completed = System.nanoTime();
                    log.info("재판정 회원 {}: 공고 {}건 → 결과 {}건(새로 {}, 갱신 {}) · 읽기 {}ms, 판정 {}ms, 저장 {}ms"
                                    + " (인자 준비 {}ms, 잠금 조회 {}ms(대기 포함), INSERT {}ms, UPDATE {}ms)"
                                    + ", 저장 후 트랜잭션 완료까지 {}ms(커밋 포함 근사), 합계 {}ms",
                            userId, benefitCount, resultCount, resultCount - updates, updates,
                            ms(loaded - start), ms(judged - loaded), ms(saved - judged),
                            ms(save.preparationNanos()), ms(save.lockQueryNanos()),
                            ms(save.insertNanos()), ms(save.updateNanos()),
                            ms(completed - saved), ms(completed - start));
                }
            }
        });
        return resultCount;
    }

    private static long ms(long nanos) {
        return nanos / 1_000_000;
    }

    /**
     * 혜택 한 건만 바로 다시 판정해 저장한다. 조건부 카드에서 추가 질문에 답했을 때 배지를 즉시 바꾸는 용도 (BEN-04).
     *
     * @return 저장한 결과. 회원·혜택이 없거나 개인 추천 대상이 아니면 비어 있다
     */
    @Transactional
    public Optional<ResultRow> judgeUserBenefit(long userId, long benefitId) {
        Optional<ProfileRow> profile = store.loadProfile(userId, this::decryptSensitive);
        Optional<BenefitTarget> benefit = store.loadActiveBenefit(benefitId);
        if (profile.isEmpty() || benefit.isEmpty()) {
            return Optional.empty();
        }
        List<ResultRow> rows = batch.judgeAll(profile.get(), List.of(benefit.get()),
                Map.of(benefitId, store.loadRules(benefitId)), store.loadRegionNames(), store.loadResults(userId),
                today(), now());
        // 조회용 판정은 그대로 반환하되, 그 사이 변경된 프로필의 결과는 덮어쓰지 않는다.
        store.saveResults(userId, profile.get().profileVersion(), rows);
        return rows.stream().findFirst();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(KOREA));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)); // DB 시각은 UTC로 저장 (D-72)
    }

    /** 복호화에 실패하면(키 변경 등) 민감 항목을 '모름'으로 두고 판정은 계속한다 */
    private String decryptSensitive(byte[] encrypted) {
        try {
            return encryption.decrypt(encrypted);
        } catch (RuntimeException e) {
            log.warn("민감정보 복호화 실패: 민감 조건은 조건부로 판정합니다 ({})", e.getClass().getSimpleName());
            return null;
        }
    }
}
