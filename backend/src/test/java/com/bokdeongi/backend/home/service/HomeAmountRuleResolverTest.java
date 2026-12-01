package com.bokdeongi.backend.home.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import java.math.BigDecimal;
import java.util.List;

class HomeAmountRuleResolverTest {

    private final HomeAmountRuleResolver resolver =
            new HomeAmountRuleResolver();

    private static final String VALID_AMOUNT_DETAIL = """
    {
        "paymentType": "FIXED",
        "paymentAmount": 100000,
        "annualPaymentCount": 12,
        "verified": true,
        "sourceQuote": "매월 10만원 지급",
        "eligibilityCoversPaymentConditions": true,
        "source": "MANUAL",
        "labeledOn": "2026-11-30"
    }
    """;

    private EligibleBenefitRow benefit(
            Long annualAmount,
            String amountDetail
    ) {
        return benefit(
                annualAmount,
                amountDetail,
                "DONE",
                false,
                null
        );
    }

    private EligibleBenefitRow benefit(
            Long annualAmount,
            String amountDetail,
            String rulesStatus,
            boolean codeConflict,
            String unparsedConditions
    ) {
        return new EligibleBenefitRow(
                1L,
                "테스트 정액 지원금",
                100000L,
                annualAmount,
                "MONTH",
                null,
                "[]",
                new BigDecimal("0.80"),
                "매월 10만원 지급",
                "현금",
                amountDetail,
                rulesStatus,
                codeConflict,
                unparsedConditions
        );
    }

    @Test
    void 월_정액_지급액을_연간_금액으로_계산한다() {

        Long result = resolver.calculateFixedAmount(
                100000L, 12, true, true
        );

        assertThat(result).isEqualTo(1200000L);
    }

    @Test
    void 일회성_지급액을_계산한다() {

        Long result = resolver.calculateFixedAmount(
                500000L, 1, true, true
        );

        assertThat(result).isEqualTo(500000L);
    }

    @Test
    void 제한된_지급_횟수를_반영한다() {

        Long result = resolver.calculateFixedAmount(
                200000L, 6, true, true
        );

        assertThat(result).isEqualTo(1200000L);
    }

    @Test
    void 검증되지_않은_지급_규칙은_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                100000L, 12, false, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 사용자_지급_조건을_충족하지_않으면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                100000L, 12, true, false
        );

        assertThat(result).isNull();
    }

    @Test
    void 지급_금액이_null이면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                null, 12, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 지급_금액이_음수이면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                -100000L, 12, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 지급_금액이_0원이면_0원을_반환한다() {

        Long result = resolver.calculateFixedAmount(
                0L, 12, true, true
        );

        assertThat(result).isZero();
    }

    @Test
    void 지급_횟수가_null이면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                100000L, null, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 지급_횟수가_0이면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                100000L, 0, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 지급_횟수가_음수이면_산정하지_않는다() {

        Long result = resolver.calculateFixedAmount(
                100000L, -1, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 금액_계산이_long_범위를_초과하면_null을_반환한다() {

        Long result = resolver.calculateFixedAmount(
                Long.MAX_VALUE, 2, true, true
        );

        assertThat(result).isNull();
    }

    @Test
    void 정상적인_JSON_지급_규칙을_계산한다() {

        var result = resolver.resolve(
                benefit(1200000L, VALID_AMOUNT_DETAIL),
                true
        );

        assertThat(result).isEqualTo(1200000L);
    }

    @Test
    void 지급_규칙이_null이면_산정하지_않는다() {

        var result = resolver.resolve(
                benefit(1200000L, null),
                true
        );

        assertThat(result).isNull();
    }

    @Test
    void 잘못된_JSON이면_산정하지_않는다() {

        var result = resolver.resolve(
                benefit(1200000L, "{invalid json"),
                true
        );

        assertThat(result).isNull();
    }

    @Test
    void 정액_지급이_아니면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"FIXED\"",
                "\"VARIABLE\""
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail), true
        )).isNull();
    }

    @Test
    void 검증되지_않은_JSON_규칙은_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"verified\": true",
                "\"verified\": false"
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail), true
        )).isNull();
    }

    @Test
    void 지급_조건을_충족하지_않으면_산정하지_않는다() {

        assertThat(resolver.resolve(
                benefit(1200000L, VALID_AMOUNT_DETAIL),
                false
        )).isNull();
    }

    @Test
    void 연간_환산_금액과_불일치해도_수동_검수_금액을_사용한다() {

        assertThat(resolver.resolve(
                benefit(100000L, VALID_AMOUNT_DETAIL),
                true
        )).isEqualTo(1200000L);
    }

    @Test
    void 연간_환산_금액이_없어도_수동_검수_금액을_사용한다() {

        assertThat(resolver.resolve(
                benefit(null, VALID_AMOUNT_DETAIL),
                true
        )).isEqualTo(1200000L);
    }

    @Test
    void 지급_금액이_문자열이면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"paymentAmount\": 100000",
                "\"paymentAmount\": \"100000\""
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail), true
        )).isNull();
    }

    @Test
    void 지급_근거가_비어있으면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"매월 10만원 지급\"",
                "\"\""
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail), true
        )).isNull();
    }

    @Test
    void 규칙_처리_상태가_PENDING이면_산정하지_않는다() {
        assertThat(resolver.resolve(
                benefit(
                        1200000L,
                        VALID_AMOUNT_DETAIL,
                        "PENDING",
                        false,
                        null
                ),
                true
        )).isNull();
    }

    @Test
    void 규칙_처리_상태가_FAILED이면_산정하지_않는다() {
        assertThat(resolver.resolve(
                benefit(
                        1200000L,
                        VALID_AMOUNT_DETAIL,
                        "FAILED",
                        false,
                        null
                ),
                true
        )).isNull();
    }

    @Test
    void 조건_코드가_충돌하면_산정하지_않는다() {
        assertThat(resolver.resolve(
                benefit(
                        1200000L,
                        VALID_AMOUNT_DETAIL,
                        "DONE",
                        true,
                        null
                ),
                true
        )).isNull();
    }

    @Test
    void 미해석_조건이_있으면_산정하지_않는다() {
        assertThat(resolver.resolve(
                benefit(
                        1200000L,
                        VALID_AMOUNT_DETAIL,
                        "DONE",
                        false,
                        "[\"거주 기간 확인 필요\"]"
                ),
                true
        )).isNull();
    }

    @Test
    void 미해석_조건이_빈_배열이면_산정할_수_있다() {
        assertThat(resolver.resolve(
                benefit(
                        1200000L,
                        VALID_AMOUNT_DETAIL,
                        "DONE",
                        false,
                        "[]"
                ),
                true
        )).isEqualTo(1200000L);
    }

    @Test
    void 자동_추출_근거와_달라도_수동_검수_금액을_사용한다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "매월 10만원 지급",
                "10만원씩 12개월 지원"
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail),
                true
        )).isEqualTo(1200000L);
    }

    @Test
    void 검증된_연간_최대_지급액을_반환한다() {
        assertThat(resolver.calculateMaximumAmount(
                2400000L,
                true
        )).isEqualTo(2400000L);
    }

    @Test
    void 검증되지_않은_최대_지급액은_null이다() {
        assertThat(resolver.calculateMaximumAmount(
                2400000L,
                false
        )).isNull();
    }

    @Test
    void 최대_지급액이_없으면_null이다() {
        assertThat(resolver.calculateMaximumAmount(
                null,
                true
        )).isNull();
    }

    @Test
    void 최대_지급액이_음수이면_null이다() {
        assertThat(resolver.calculateMaximumAmount(
                -100000L,
                true
        )).isNull();
    }

    @Test
    void 사용자에게_적용되는_차등_지급액을_계산한다() {
        assertThat(resolver.calculateVariableAmount(
                150000L,
                12,
                2400000L,
                true,
                true
        )).isEqualTo(1800000L);
    }

    @Test
    void 차등_지급액이_최대_지급액과_같으면_산정한다() {
        assertThat(resolver.calculateVariableAmount(
                200000L,
                12,
                2400000L,
                true,
                true
        )).isEqualTo(2400000L);
    }

    @Test
    void 차등_지급액이_최대_지급액을_초과하면_null이다() {
        assertThat(resolver.calculateVariableAmount(
                300000L,
                12,
                2400000L,
                true,
                true
        )).isNull();
    }

    @Test
    void 사용자별_지급_구간을_확인하지_못하면_null이다() {
        assertThat(resolver.calculateVariableAmount(
                null,
                12,
                2400000L,
                true,
                true
        )).isNull();
    }

    @Test
    void 차등_지급_조건을_충족하지_않으면_null이다() {
        assertThat(resolver.calculateVariableAmount(
                150000L,
                12,
                2400000L,
                true,
                false
        )).isNull();
    }

    @Test
    void 검증되지_않은_차등_지급액은_null이다() {
        assertThat(resolver.calculateVariableAmount(
                150000L,
                12,
                2400000L,
                false,
                true
        )).isNull();
    }

    @Test
    void 차등_지급액_계산이_범위를_초과하면_null이다() {
        assertThat(resolver.calculateVariableAmount(
                Long.MAX_VALUE,
                12,
                Long.MAX_VALUE,
                true,
                true
        )).isNull();
    }

    @Test
    void 인정_금액이_지급_한도보다_작으면_인정_금액을_반환한다() {
        assertThat(resolver.calculateCappedAmount(
                200000L,
                300000L,
                true,
                true
        )).isEqualTo(200000L);
    }

    @Test
    void 인정_금액이_지급_한도를_초과하면_한도를_반환한다() {
        assertThat(resolver.calculateCappedAmount(
                400000L,
                300000L,
                true,
                true
        )).isEqualTo(300000L);
    }

    @Test
    void 인정_금액이_없으면_한도_지급액은_null이다() {
        assertThat(resolver.calculateCappedAmount(
                null,
                300000L,
                true,
                true
        )).isNull();
    }

    @Test
    void 지급_한도가_없으면_산정하지_않는다() {
        assertThat(resolver.calculateCappedAmount(
                200000L,
                null,
                true,
                true
        )).isNull();
    }

    @Test
    void 인정_금액이_음수이면_산정하지_않는다() {
        assertThat(resolver.calculateCappedAmount(
                -100000L,
                300000L,
                true,
                true
        )).isNull();
    }

    @Test
    void 한도_지급_조건을_충족하지_않으면_null이다() {
        assertThat(resolver.calculateCappedAmount(
                200000L,
                300000L,
                true,
                false
        )).isNull();
    }

    @Test
    void 검증되지_않은_한도_지급액은_null이다() {
        assertThat(resolver.calculateCappedAmount(
                200000L,
                300000L,
                false,
                true
        )).isNull();
    }

    @Test
    void 자동_추출_신뢰도가_낮아도_수동_검수_금액을_사용한다() {

        var row = new EligibleBenefitRow(
                1L,
                "테스트 정액 지원금",
                100000L,
                100000L,
                "MONTH",
                null,
                "[]",
                new BigDecimal("0.10"),
                "자동 추출 근거",
                "현금",
                VALID_AMOUNT_DETAIL,
                "DONE",
                false,
                null
        );

        assertThat(resolver.resolve(row, true))
                .isEqualTo(1200000L);
    }

    @Test
    void 자동_추출_금액_정보가_없어도_수동_검수_금액을_사용한다() {

        var row = new EligibleBenefitRow(
                1L,
                "테스트 정액 지원금",
                null,
                null,
                null,
                null,
                "[]",
                null,
                null,
                "현금",
                VALID_AMOUNT_DETAIL,
                "DONE",
                false,
                null
        );

        assertThat(resolver.resolve(row, true))
                .isEqualTo(1200000L);
    }

    @Test
    void 수동_검수_데이터가_아니면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"MANUAL\"",
                "\"AUTO\""
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 검수_출처가_없으면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"source\": \"MANUAL\",",
                ""
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 검수_날짜_형식이_잘못되면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "2026-11-30",
                "invalid-date"
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 검수_날짜가_비어있으면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"2026-11-30\"",
                "\"\""
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 검수_지급_금액이_0원이면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"paymentAmount\": 100000",
                "\"paymentAmount\": 0"
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 연간_지급_횟수가_366회를_초과하면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"annualPaymentCount\": 12",
                "\"annualPaymentCount\": 367"
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 검수_금액_계산이_long_범위를_초과하면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"paymentAmount\": 100000",
                "\"paymentAmount\": " + Long.MAX_VALUE
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 모든_지급_조건이_판정_규칙에_포함되면_true를_반환한다() {

        assertThat(resolver.hasVerifiedPaymentConditions(
                benefit(1200000L, VALID_AMOUNT_DETAIL)
        )).isTrue();
    }

    @Test
    void 추가_지급_조건이_있으면_예상_수령액에서_제외한다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"eligibilityCoversPaymentConditions\": true",
                "\"eligibilityCoversPaymentConditions\": false"
        );

        var row = benefit(1200000L, detail);

        assertThat(resolver.hasVerifiedPaymentConditions(row))
                .isFalse();

        assertThat(resolver.resolve(row, true))
                .isNull();

        assertThat(resolver.resolveVerifiedAnnualAmount(row))
                .isEqualTo(1200000L);
    }

    @Test
    void 지급_조건이_모두_포함되면_조건부_금액에서_제외한다() {

        assertThat(resolver.resolveConditionalAnnualAmount(
                benefit(1200000L, VALID_AMOUNT_DETAIL)
        )).isNull();
    }

    @Test
    void 지급_조건_포함_여부가_누락되면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"eligibilityCoversPaymentConditions\": true,",
                ""
        );

        var row = benefit(1200000L, detail);

        assertThat(resolver.hasVerifiedPaymentConditions(row))
                .isFalse();

        assertThat(resolver.resolveVerifiedAnnualAmount(row))
                .isNull();

        assertThat(resolver.resolveConditionalAnnualAmount(row))
                .isNull();
    }

    @Test
    void 지급_조건_포함_여부가_문자열이면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "\"eligibilityCoversPaymentConditions\": true",
                "\"eligibilityCoversPaymentConditions\": \"true\""
        );

        assertThat(resolver.resolveVerifiedAnnualAmount(
                benefit(1200000L, detail)
        )).isNull();
    }

    @Test
    void 우먼업_검수_금액_90만원을_조건_확인_필요_금액으로_산정한다() {

        String detail = """
        {
            "paymentType": "FIXED",
            "verified": true,
            "paymentAmount": 300000,
            "annualPaymentCount": 3,
            "sourceQuote": "구직지원금 월 30만원씩 3개월 지급",
            "eligibilityCoversPaymentConditions": false,
            "source": "MANUAL",
            "labeledOn": "2026-02-25"
        }
        """;

        var row = benefit(null, detail);

        assertThat(resolver.resolveVerifiedAnnualAmount(row))
                .isEqualTo(900000L);

        assertThat(resolver.hasVerifiedPaymentConditions(row))
                .isFalse();

        assertThat(resolver.resolve(row, true))
                .isNull();

        assertThat(resolver.resolveConditionalAnnualAmount(row))
                .isEqualTo(900000L);
    }

    private EligibleBenefitRow candidateBenefit(
            String title,
            String targetScope,
            Long annualAmount,
            String confidence,
            String sourceQuote,
            String period
    ) {
        return new EligibleBenefitRow(
                1L,
                title,
                100000L,
                annualAmount,
                period,
                null,
                "[]",
                new BigDecimal(confidence),
                sourceQuote,
                "현금",
                null,
                "DONE",
                false,
                null,
                targetScope,
                "테스트 지원 대상"
        );
    }

    @Test
    void 정상적인_개인_지원금은_후보_금액으로_산정한다() {
        var row = candidateBenefit(
                "개인 생활지원금",
                "PERSONAL",
                1200000L,
                "0.90",
                "매월 10만원 지급",
                "MONTH"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isEqualTo(1200000L);
    }

    @Test
    void 기업과_소상공인_지원금은_후보_금액에서_제외한다() {
        for (String scope : new String[]{"CORP", "SMALL_BIZ", null}) {
            var row = candidateBenefit(
                    "생활지원금",
                    scope,
                    1200000L,
                    "0.90",
                    "매월 10만원 지급",
                    "MONTH"
            );

            assertThat(resolver.resolveCandidateAnnualAmount(row))
                    .isNull();
        }
    }

    @Test
    void 포상금과_융자는_후보_금액에서_제외한다() {
        for (String title : List.of("신고 포상금", "생활비 융자")) {
            var row = candidateBenefit(
                    title,
                    "PERSONAL",
                    100000L,
                    "0.90",
                    "10만원 지급",
                    "ONCE"
            );

            assertThat(resolver.resolveCandidateAnnualAmount(row))
                    .isNull();
        }
    }

    @Test
    void 소득_기준을_추출한_금액은_제외한다() {
        var row = candidateBenefit(
                "개인 주거비 지원",
                "PERSONAL",
                100000L,
                "0.90",
                "연소득 10만원 이하",
                "ONCE"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isNull();
    }

    @Test
    void 지급_주기가_일치하지_않으면_제외한다() {
        var row = candidateBenefit(
                "개인 생활지원금",
                "PERSONAL",
                100000L,
                "0.90",
                "10만원/월",
                "ONCE"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isNull();
    }

    @Test
    void 자동_추출_신뢰도가_낮으면_제외한다() {
        var row = candidateBenefit(
                "개인 생활지원금",
                "PERSONAL",
                1200000L,
                "0.79",
                "매월 10만원 지급",
                "MONTH"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isNull();
    }

    @Test
    void 연간_환산_금액이_일치하지_않으면_제외한다() {
        var row = candidateBenefit(
                "개인 생활지원금",
                "PERSONAL",
                2400000L,
                "0.90",
                "매월 10만원 지급",
                "MONTH"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isNull();
    }

    @Test
    void 연간_금액이_없으면_후보_금액에서_제외한다() {
        var row = candidateBenefit(
                "개인 생활지원금",
                "PERSONAL",
                null,
                "0.90",
                "매월 10만원 지급",
                "MONTH"
        );

        assertThat(resolver.resolveCandidateAnnualAmount(row))
                .isNull();
    }
}