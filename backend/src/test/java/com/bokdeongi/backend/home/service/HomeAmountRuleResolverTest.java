package com.bokdeongi.backend.home.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import java.math.BigDecimal;

class HomeAmountRuleResolverTest {

    private final HomeAmountRuleResolver resolver =
            new HomeAmountRuleResolver();

    private static final String VALID_AMOUNT_DETAIL = """
        {
            "paymentType": "FIXED",
            "paymentAmount": 100000,
            "annualPaymentCount": 12,
            "verified": true,
            "sourceQuote": "매월 10만원 지급"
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
    void 연간_환산_금액과_불일치하면_산정하지_않는다() {

        assertThat(resolver.resolve(
                benefit(100000L, VALID_AMOUNT_DETAIL),
                true
        )).isNull();
    }

    @Test
    void 연간_환산_금액이_없으면_산정하지_않는다() {

        assertThat(resolver.resolve(
                benefit(null, VALID_AMOUNT_DETAIL),
                true
        )).isNull();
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
    void 현재_금액_근거와_일치하지_않으면_산정하지_않는다() {

        String detail = VALID_AMOUNT_DETAIL.replace(
                "매월 10만원 지급",
                "매월 20만원 지급"
        );

        assertThat(resolver.resolve(
                benefit(1200000L, detail),
                true
        )).isNull();
    }
}