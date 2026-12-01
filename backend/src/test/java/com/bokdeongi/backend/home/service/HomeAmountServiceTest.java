package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeExclusionRepository;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HomeAmountServiceTest {

    @Mock
    private HomeExclusionRepository homeExclusionRepository;

    private HomeAmountService service;

    @BeforeEach
    void setUp() {
        service = new HomeAmountService(
                homeExclusionRepository,
                new HomeExclusionResolver(),
                new HomeAmountRuleResolver()
        );
    }

    @Test
    void 현금성_지원의_최대_금액을_합산한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1200000L, "0.80", "현금", "[]"),
                benefit(2L, 800000L, "0.80", "현금(장학금)", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(2000000L);
        assertThat(result.annualizedAmount()).isEqualTo(2000000L);
        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.unknownAmountCount()).isZero();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 현물과_감면은_최대_수령액에서_제외한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1200000L, "0.80", "현금", "[]"),
                benefit(2L, 300000L, "0.80", "현물", "[]"),
                benefit(3L, 200000L, "0.80", "현금(감면)", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(1200000L);
        assertThat(result.annualizedAmount()).isEqualTo(1700000L);
    }

    @Test
    void 금액이_null인_혜택은_미확인_건수에_포함한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1200000L, "0.80", "현금", "[]"),
                benefit(2L, null, null, "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isEqualTo(1200000L);
        assertThat(result.unknownAmountCount()).isEqualTo(1);
        assertThat(result.maxAmount()).isNull();
    }

    @Test
    void 음수_금액은_합산하지_않는다() {

        var result = service.calculate(List.of(
                benefit(1L, -100000L, "0.80", "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isNull();
        assertThat(result.maxAmount()).isNull();
        assertThat(result.unknownAmountCount()).isEqualTo(1);
    }

    @Test
    void 자동_추출_신뢰도가_낮아도_수동_검수_금액을_사용한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1000000L, "0.50", "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isEqualTo(1000000L);
        assertThat(result.maxAmount()).isEqualTo(1000000L);
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 자동_추출_신뢰도가_없어도_수동_검수_금액을_사용한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1000000L, null, "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isEqualTo(1000000L);
        assertThat(result.maxAmount()).isEqualTo(1000000L);
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 금액_근거가_없으면_최대_수령액을_확정하지_않는다() {

        var benefit = new EligibleBenefitRow(
                1L,
                "근거 없는 지원금",
                100000L,
                1200000L,
                "MONTH",
                null,
                "[]",
                new BigDecimal("0.80"),
                null,
                "현금",
                null,
                "DONE",
                false,
                null
        );

        var result = service.calculate(List.of(benefit));

        assertThat(result.annualizedAmount()).isEqualTo(1200000L);
        assertThat(result.maxAmount()).isNull();
    }

    @Test
    void 중복_수급_제한이_불명확하면_최대_수령액은_null이다() {

        var result = service.calculate(List.of(
                benefit(
                        1L,
                        1200000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"타 사업과 중복 수혜 불가\"}]"
                ),
                benefit(2L, 800000L, "0.80", "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isEqualTo(2000000L);
        assertThat(result.maxAmount()).isNull();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 융자와_보험은_최대_수령액에서_제외한다() {

        var result = service.calculate(List.of(
                benefit(1L, 10000000L, "0.80", "현금(융자)", "[]"),
                benefit(2L, 5000000L, "0.80", "현금(보험)", "[]")
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isEqualTo(15000000L);
    }

    @Test
    void 복합_지원_유형은_최대_수령액에서_제외한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1000000L, "0.80", "현금||현물", "[]")
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isEqualTo(1000000L);
    }

    @Test
    void 해당_혜택이_없으면_금액은_null이다() {

        var result = service.calculate(List.of());

        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isNull();
        assertThat(result.unknownAmountCount()).isZero();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 자동_추출_금액이_0원이면_참고_금액만_유지한다() {

        var result = service.calculate(List.of(
                benefit(1L, 0L, "0.80", "현금", "[]")
        ));

        assertThat(result.annualizedAmount()).isZero();
        assertThat(result.maxAmount()).isNull();
        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.unknownAmountCount()).isZero();
    }

    @Test
    void 등록된_택1_그룹의_최대_금액만_합산한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1),
                member(1L, 3L, 1)
        ));

        var result = service.calculate(List.of(
                benefit(1L, 300000L, "0.80", "현금", "[]"),
                benefit(2L, 1000000L, "0.80", "현금", "[]"),
                benefit(3L, 2400000L, "0.80", "현금", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(2400000L);
        assertThat(result.annualizedAmount()).isEqualTo(3700000L);
        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 중복_제외_후_독립적인_혜택은_합산한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var result = service.calculate(List.of(
                benefit(1L, 300000L, "0.80", "현금", "[]"),
                benefit(2L, 1000000L, "0.80", "현금", "[]"),
                benefit(3L, 500000L, "0.80", "현금", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(1500000L);
        assertThat(result.annualizedAmount()).isEqualTo(1800000L);
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 등록되지_않은_중복_제한이_있으면_산정을_보류한다() {

        var result = service.calculate(List.of(
                benefit(
                        1L,
                        1000000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"유사 사업 중복 지원 불가\"}]"
                )
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isEqualTo(1000000L);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 복합_중복_그룹이_존재하면_산정을_보류한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1),
                member(2L, 2L, 1),
                member(2L, 3L, 1)
        ));

        var result = service.calculate(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 2000000L, "0.80", "현금", "[]"),
                benefit(3L, 3000000L, "0.80", "현금", "[]")
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isEqualTo(6000000L);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 동일한_혜택은_한번만_합산한다() {

        var result = service.calculate(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(1L, 1000000L, "0.80", "현금", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(1000000L);
        assertThat(result.annualizedAmount()).isEqualTo(1000000L);
        assertThat(result.unknownAmountCount()).isZero();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 해당_혜택이_없으면_중복_그룹을_조회하지_않는다() {

        var result = service.calculate(List.of());

        assertThat(result.maxAmount()).isNull();
        assertThat(result.annualizedAmount()).isNull();

        verifyNoInteractions(homeExclusionRepository);
    }

    /**
     * 기존 테스트용 혜택 데이터 생성
     *
     * 기본적으로 지급 조건 추가 확인이 필요한
     * 수동 검수 데이터를 생성한다.
     */
    private EligibleBenefitRow benefit(
            Long id,
            Long annualAmount,
            String confidence,
            String supportType,
            String exclusions
    ) {

        return verifiedBenefit(
                id,
                annualAmount,
                confidence,
                supportType,
                exclusions,
                annualAmount,
                1,
                false
        );
    }

    /**
     * 자동 추출 금액과 수동 검수 금액을
     * 독립적으로 설정할 수 있는 테스트 데이터 생성
     */
    private EligibleBenefitRow verifiedBenefit(
            Long id,
            Long annualAmount,
            String confidence,
            String supportType,
            String exclusions,
            Long paymentAmount,
            int annualPaymentCount,
            boolean eligibilityCoversPaymentConditions
    ) {

        String amountDetail = paymentAmount == null
                ? null
                : """
            {
                "paymentType": "FIXED",
                "paymentAmount": %d,
                "annualPaymentCount": %d,
                "verified": true,
                "sourceQuote": "검수된 지원금 지급 근거",
                "eligibilityCoversPaymentConditions": %b,
                "source": "MANUAL",
                "labeledOn": "2026-11-30"
            }
            """.formatted(
                paymentAmount,
                annualPaymentCount,
                eligibilityCoversPaymentConditions
        );

        return new EligibleBenefitRow(
                id,
                "테스트 혜택 " + id,
                annualAmount,
                annualAmount,
                "YEAR",
                null,
                exclusions,
                confidence == null
                        ? null
                        : new BigDecimal(confidence),
                annualAmount == null
                        ? null
                        : "자동 추출 지원금 근거",
                supportType,
                amountDetail,
                "DONE",
                false,
                null
        );
    }

    /**
     * 테스트용 중복 수급 그룹 구성원 생성
     */
    private ExclusionMemberRow member(
            Long groupId,
            Long benefitId,
            int maxSelectCount
    ) {
        return new ExclusionMemberRow(
                groupId,
                "테스트 중복 그룹 " + groupId,
                "중복 수급 제한",
                maxSelectCount,
                benefitId
        );
    }

    @Test
    void 금액이_확인된_현금성_혜택만_참고_금액에_합산한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1200000L, "0.80", "현금", "[]"),
                benefit(2L, 800000L, "0.80", "현금", "[]"),
                benefit(3L, null, null, "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(2000000L);
        assertThat(result.includedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 자동_추출_신뢰도가_낮아도_검수된_참고_금액에_포함한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 500000L, "0.50", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(1500000L);
        assertThat(result.includedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 융자와_현물은_참고_금액_산정_대상에서_제외한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 50000000L, "0.80", "현금(융자)", "[]"),
                benefit(3L, 300000L, "0.80", "현물", "[]")
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 미등록_중복_제한이_있는_혜택만_제외한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(
                        2L,
                        800000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"중복 지원 불가\"}]"
                )
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 등록된_택1_그룹은_최대_금액만_참고_금액에_포함한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 300000L, "0.80", "현금", "[]"),
                benefit(2L, 1000000L, "0.80", "현금", "[]"),
                benefit(3L, 500000L, "0.80", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(1500000L);
        assertThat(result.includedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 금액_미확인_혜택과_연결된_중복_그룹은_함께_제외한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, null, null, "현금", "[]"),
                benefit(2L, 1000000L, "0.80", "현금", "[]"),
                benefit(3L, 500000L, "0.80", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(500000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(2);
    }

    @Test
    void 복합_중복_그룹을_제외하고_독립적인_혜택을_합산한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L, 4L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1),
                member(2L, 2L, 1),
                member(2L, 3L, 1)
        ));

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 2000000L, "0.80", "현금", "[]"),
                benefit(3L, 3000000L, "0.80", "현금", "[]"),
                benefit(4L, 500000L, "0.80", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(500000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(3);
    }

    @Test
    void 산정_가능한_현금성_혜택이_없으면_null을_반환한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, null, null, "현금", "[]"),
                verifiedBenefit(
                        2L,
                        1000000L,
                        "0.50",
                        "현금",
                        "[]",
                        null,
                        1,
                        false
                )
        ));

        assertThat(result.amount()).isNull();
        assertThat(result.includedCount()).isZero();
        assertThat(result.excludedCount()).isEqualTo(2);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 동일한_혜택의_참고_금액은_한번만_합산한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(1L, 1000000L, "0.80", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 현금성_혜택이_없으면_참고_금액을_산정하지_않는다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 50000000L, "0.80", "현금(융자)", "[]"),
                benefit(2L, 300000L, "0.80", "현물", "[]")
        ));

        assertThat(result.amount()).isNull();
        assertThat(result.includedCount()).isZero();
        assertThat(result.excludedCount()).isZero();

        verifyNoInteractions(homeExclusionRepository);
    }

    @Test
    void 지급_규칙이_없는_고액_혜택은_참고_금액에서_제외한다() {

        var unverifiedBenefit = new EligibleBenefitRow(
                2L,
                "검증되지 않은 고액 지원금",
                250000000L,
                250000000L,
                "ONCE",
                null,
                "[]",
                new BigDecimal("0.80"),
                "최대 2억 5천만원 지원",
                "현금",
                null,
                "DONE",
                false,
                null
        );

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                unverifiedBenefit
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(1);
    }

    @Test
    void 지급_규칙이_없으면_최대_수령액을_산정하지_않는다() {

        var unverifiedBenefit = new EligibleBenefitRow(
                1L,
                "검증되지 않은 지원금",
                100000000L,
                100000000L,
                "ONCE",
                null,
                "[]",
                new BigDecimal("0.80"),
                "최대 1억원 지원",
                "현금",
                null,
                "DONE",
                false,
                null
        );

        var result = service.calculate(List.of(
                unverifiedBenefit
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.annualizedAmount())
                .isEqualTo(100000000L);
    }

    @Test
    void 자격_규칙이_PENDING이면_참고_금액에서_제외한다() {

        String amountDetail = """
        {
            "paymentType": "FIXED",
            "paymentAmount": 70000,
            "annualPaymentCount": 12,
            "verified": true,
            "sourceQuote": "매월 7만원 지급",
            "eligibilityCoversPaymentConditions": true,
            "source": "MANUAL",
            "labeledOn": "2026-11-30"
        }
        """;

        var pendingBenefit = new EligibleBenefitRow(
                1L,
                "테스트 보훈예우수당",
                70000L,
                840000L,
                "MONTH",
                null,
                "[]",
                new BigDecimal("0.80"),
                "매월 7만원 지급",
                "현금",
                amountDetail,
                "PENDING",
                false,
                null
        );

        var result = service.calculateReferenceAmount(List.of(
                pendingBenefit
        ));

        assertThat(result.amount()).isNull();
        assertThat(result.includedCount()).isZero();
        assertThat(result.excludedCount()).isEqualTo(1);
    }

    @Test
    void 지급_금액이_검증되어도_개인별_지급_조건이_불명확하면_예상액은_null이다() {

        var result = service.calculate(List.of(
                benefit(1L, 1200000L, "0.80", "현금", "[]")
        ));

        assertThat(result.maxAmount()).isEqualTo(1200000L);
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 중복_제한_정보가_null이면_최대_금액을_산정하지_않는다() {

        var result = service.calculate(List.of(
                benefit(
                        1L,
                        1000000L,
                        "0.80",
                        "현금",
                        null
                )
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.annualizedAmount())
                .isEqualTo(1000000L);
    }

    @Test
    void 중복_제한_JSON이_잘못되면_참고_금액에서_제외한다() {

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 800000L, "0.80", "현금", "{invalid")
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(1);
    }

    @Test
    void 등록된_중복_제한과_원문이_일치하면_산정한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L)
        )).thenReturn(List.of(
                new ExclusionMemberRow(
                        1L,
                        "테스트 중복 그룹",
                        "중복 지원 불가",
                        1,
                        1L
                )
        ));

        var result = service.calculate(List.of(
                benefit(
                        1L,
                        1000000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"중복 지원 불가\"}]"
                )
        ));

        assertThat(result.maxAmount()).isEqualTo(1000000L);
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 중복_그룹에_등록되어도_원문이_다르면_산정하지_않는다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L)
        )).thenReturn(List.of(
                new ExclusionMemberRow(
                        1L,
                        "테스트 중복 그룹",
                        "다른 중복 제한",
                        1,
                        1L
                )
        ));

        var result = service.calculate(List.of(
                benefit(
                        1L,
                        1000000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"중복 지원 불가\"}]"
                )
        ));

        assertThat(result.maxAmount()).isNull();
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 여러_중복_제한_중_일부만_등록되면_참고_금액에서_제외한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L)
        )).thenReturn(List.of(
                new ExclusionMemberRow(
                        1L,
                        "테스트 중복 그룹",
                        "중복 지원 불가",
                        1,
                        2L
                )
        ));

        String exclusions = """
            [
                {"sourceQuote": "중복 지원 불가"},
                {"sourceQuote": "유사 사업 중복 수혜 불가"}
            ]
            """;

        var result = service.calculateReferenceAmount(List.of(
                benefit(1L, 1000000L, "0.80", "현금", "[]"),
                benefit(2L, 800000L, "0.80", "현금", exclusions)
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(1);
    }

    @Test
    void 중복_제한_검증에_실패한_혜택과_연결된_그룹도_제외한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                new ExclusionMemberRow(
                        1L,
                        "테스트 중복 그룹",
                        "중복 지원 불가",
                        1,
                        1L
                ),
                new ExclusionMemberRow(
                        1L,
                        "테스트 중복 그룹",
                        "중복 지원 불가",
                        1,
                        2L
                )
        ));

        var result = service.calculateReferenceAmount(List.of(
                benefit(
                        1L,
                        1000000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"미등록 중복 제한\"}]"
                ),
                benefit(
                        2L,
                        800000L,
                        "0.80",
                        "현금",
                        "[{\"sourceQuote\":\"중복 지원 불가\"}]"
                ),
                benefit(3L, 500000L, "0.80", "현금", "[]")
        ));

        assertThat(result.amount()).isEqualTo(500000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(2);
    }

    @Test
    void 최대_금액은_자동_추출_금액이_아닌_수동_검수_금액을_사용한다() {

        var row = verifiedBenefit(
                1L,
                5000000L,
                "0.10",
                "현금",
                "[]",
                300000L,
                3,
                false
        );

        var result = service.calculate(List.of(row));

        assertThat(result.maxAmount()).isEqualTo(900000L);
        assertThat(result.annualizedAmount()).isEqualTo(5000000L);
        assertThat(result.estimatedAmount()).isNull();
    }

    @Test
    void 자동_추출_금액이_없어도_검수_금액을_산정한다() {

        var row = verifiedBenefit(
                1L,
                null,
                null,
                "현금",
                "[]",
                300000L,
                3,
                false
        );

        var result = service.calculate(List.of(row));

        assertThat(result.maxAmount()).isEqualTo(900000L);
        assertThat(result.annualizedAmount()).isNull();
        assertThat(result.unknownAmountCount()).isEqualTo(1);
    }

    @Test
    void 부분_합산_참고_금액도_수동_검수_금액을_사용한다() {

        var row = verifiedBenefit(
                1L,
                10000000L,
                "0.10",
                "현금",
                "[]",
                300000L,
                3,
                false
        );

        var result = service.calculateReferenceAmount(List.of(row));

        assertThat(result.amount()).isEqualTo(900000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 모든_지급_조건이_확인되면_예상_수령액을_산정한다() {

        var row = verifiedBenefit(
                1L,
                5000000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                3,
                true
        );

        var result = service.calculate(List.of(row));

        assertThat(result.estimatedAmount()).isEqualTo(900000L);
        assertThat(result.maxAmount()).isEqualTo(900000L);
    }

    @Test
    void 지급_조건_미확인_혜택이_있으면_전체_예상액을_보류한다() {

        var confirmed = verifiedBenefit(
                1L,
                1000000L,
                "0.80",
                "현금",
                "[]",
                1000000L,
                1,
                true
        );

        var conditional = verifiedBenefit(
                2L,
                900000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                3,
                false
        );

        var result = service.calculate(List.of(
                confirmed,
                conditional
        ));

        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.maxAmount()).isEqualTo(1900000L);
    }

    @Test
    void 중복_수급_혜택은_자동_추출액이_아닌_검수액으로_선택한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var first = verifiedBenefit(
                1L,
                5000000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                1,
                true
        );

        var second = verifiedBenefit(
                2L,
                100000L,
                "0.80",
                "현금",
                "[]",
                900000L,
                1,
                true
        );

        var result = service.calculate(List.of(first, second));

        assertThat(result.maxAmount()).isEqualTo(900000L);
        assertThat(result.estimatedAmount()).isEqualTo(900000L);
        assertThat(result.annualizedAmount()).isEqualTo(5100000L);
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 참고_금액의_중복_수급_혜택도_검수액으로_선택한다() {

        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var first = verifiedBenefit(
                1L,
                5000000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                1,
                false
        );

        var second = verifiedBenefit(
                2L,
                100000L,
                "0.80",
                "현금",
                "[]",
                900000L,
                1,
                false
        );

        var result = service.calculateReferenceAmount(
                List.of(first, second)
        );

        assertThat(result.amount()).isEqualTo(900000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 우먼업_지원_가치_90만원을_조건부_참고_금액으로_산정한다() {

        var row = verifiedBenefit(
                1L,
                null,
                null,
                "이용권",
                "[{\"sourceQuote\":\"유사 사업 중복 참여 불가\"}]",
                300000L,
                3,
                false
        );

        var result = service.calculateConditionalAmount(List.of(row));

        assertThat(result.amount()).isEqualTo(900000L);
        assertThat(result.benefitCount()).isEqualTo(1);

        verifyNoInteractions(homeExclusionRepository);
    }

    @Test
    void 지급_조건이_확인된_혜택은_조건부_금액에서_제외한다() {

        var row = verifiedBenefit(
                1L,
                900000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                3,
                true
        );

        var result = service.calculateConditionalAmount(List.of(row));

        assertThat(result.amount()).isNull();
        assertThat(result.benefitCount()).isZero();
    }

    @Test
    void 검수_데이터가_없는_혜택은_조건부_금액에서_제외한다() {

        var row = verifiedBenefit(
                1L,
                900000L,
                "0.80",
                "현금",
                "[]",
                null,
                1,
                false
        );

        var result = service.calculateConditionalAmount(List.of(row));

        assertThat(result.amount()).isNull();
        assertThat(result.benefitCount()).isZero();
    }

    @Test
    void 동일한_혜택의_조건부_금액은_한번만_합산한다() {

        var row = verifiedBenefit(
                1L,
                900000L,
                "0.80",
                "현금",
                "[]",
                300000L,
                3,
                false
        );

        var result = service.calculateConditionalAmount(
                List.of(row, row)
        );

        assertThat(result.amount()).isEqualTo(900000L);
        assertThat(result.benefitCount()).isEqualTo(1);
    }

    @Test
    void 조건부_금액_합산이_long_범위를_초과하면_산정을_보류한다() {

        var first = verifiedBenefit(
                1L,
                null,
                null,
                "현금",
                "[]",
                Long.MAX_VALUE,
                1,
                false
        );

        var second = verifiedBenefit(
                2L,
                null,
                null,
                "현금",
                "[]",
                100000L,
                1,
                false
        );

        var result = service.calculateConditionalAmount(
                List.of(first, second)
        );

        assertThat(result.amount()).isNull();
        assertThat(result.benefitCount()).isZero();
    }

    private EligibleBenefitRow candidateBenefit(
            Long id,
            Long annualAmount,
            String targetScope,
            String supportType
    ) {
        return new EligibleBenefitRow(
                id,
                "테스트 개인 지원금 " + id,
                annualAmount,
                annualAmount,
                "YEAR",
                null,
                "[]",
                new BigDecimal("0.90"),
                "연간 정액 지원금 지급",
                supportType,
                null,
                "DONE",
                false,
                null,
                targetScope,
                "테스트 지원 대상"
        );
    }

    @Test
    void 정상적인_후보_금액만_합산한다() {
        var result = service.calculateCandidateAmount(List.of(
                candidateBenefit(1L, 1200000L, "PERSONAL", "현금"),
                candidateBenefit(2L, 800000L, "PERSONAL", "현금"),
                candidateBenefit(3L, 5000000L, "CORP", "현금")
        ));

        assertThat(result.amount()).isEqualTo(2000000L);
        assertThat(result.includedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 융자와_현물은_후보_금액에_포함하지_않는다() {
        var result = service.calculateCandidateAmount(List.of(
                candidateBenefit(1L, 1000000L, "PERSONAL", "현금"),
                candidateBenefit(2L, 50000000L, "PERSONAL", "현금(융자)"),
                candidateBenefit(3L, 300000L, "PERSONAL", "현물")
        ));

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 후보_금액도_중복_수급_제한을_적용한다() {
        when(homeExclusionRepository.findExclusionMembers(
                List.of(1L, 2L, 3L)
        )).thenReturn(List.of(
                member(1L, 1L, 1),
                member(1L, 2L, 1)
        ));

        var result = service.calculateCandidateAmount(List.of(
                candidateBenefit(1L, 300000L, "PERSONAL", "현금"),
                candidateBenefit(2L, 1000000L, "PERSONAL", "현금"),
                candidateBenefit(3L, 500000L, "PERSONAL", "현금")
        ));

        assertThat(result.amount()).isEqualTo(1500000L);
        assertThat(result.includedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isEqualTo(1);
        assertThat(result.duplicateExclusionApplied()).isTrue();
    }

    @Test
    void 동일한_후보_혜택은_한번만_합산한다() {
        var row = candidateBenefit(
                1L, 1000000L, "PERSONAL", "현금"
        );

        var result = service.calculateCandidateAmount(
                List.of(row, row)
        );

        assertThat(result.amount()).isEqualTo(1000000L);
        assertThat(result.includedCount()).isEqualTo(1);
        assertThat(result.excludedCount()).isZero();
    }

    @Test
    void 산정_가능한_후보가_없으면_null을_반환한다() {
        var result = service.calculateCandidateAmount(List.of(
                candidateBenefit(1L, 1000000L, "CORP", "현금"),
                candidateBenefit(2L, 2000000L, "SMALL_BIZ", "현금")
        ));

        assertThat(result.amount()).isNull();
        assertThat(result.includedCount()).isZero();
        assertThat(result.excludedCount()).isEqualTo(2);
    }

    @Test
    void 자동_추출_후보_금액을_실제_수령액으로_사용하지_않는다() {
        var row = candidateBenefit(
                1L, 1200000L, "PERSONAL", "현금"
        );

        var result = service.calculate(List.of(row));
        var candidate = service.calculateCandidateAmount(List.of(row));

        assertThat(result.estimatedAmount()).isNull();
        assertThat(result.maxAmount()).isNull();
        assertThat(candidate.amount()).isEqualTo(1200000L);
    }
}