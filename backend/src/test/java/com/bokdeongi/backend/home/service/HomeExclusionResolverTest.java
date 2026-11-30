package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HomeExclusionResolverTest {

    private final HomeExclusionResolver resolver =
            new HomeExclusionResolver();

    @Test
    void 중복_그룹이_없으면_모든_혜택을_유지한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(2L, 2000000L)
                ),
                List.of()
        );

        assertThat(result.selectedBenefits())
                .hasSize(2);

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 택1_그룹에서는_최대_금액의_혜택을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 300000L),
                        benefit(2L, 1000000L),
                        benefit(3L, 2400000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1),
                        member(1L, 3L, 1)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(3L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 택2_그룹에서는_금액이_높은_두_혜택을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 300000L),
                        benefit(2L, 1000000L),
                        benefit(3L, 2400000L)
                ),
                List.of(
                        member(1L, 1L, 2),
                        member(1L, 2L, 2),
                        member(1L, 3L, 2)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactlyInAnyOrder(2L, 3L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 중복_그룹에_속하지_않는_혜택은_유지한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 300000L),
                        benefit(2L, 1000000L),
                        benefit(3L, 500000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactlyInAnyOrder(2L, 3L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 사용자에게_해당하지_않는_그룹_혜택은_제외한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 300000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1),
                        member(1L, 3L, 1)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L);

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 독립적인_여러_중복_그룹을_처리한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 300000L),
                        benefit(2L, 1000000L),
                        benefit(3L, 500000L),
                        benefit(4L, 2000000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1),
                        member(2L, 3L, 1),
                        member(2L, 4L, 1)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactlyInAnyOrder(2L, 4L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 여러_제한_그룹이_겹치면_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(2L, 2000000L),
                        benefit(3L, 3000000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1),
                        member(2L, 2L, 1),
                        member(2L, 3L, 1)
                )
        );

        assertThat(result.selectedBenefits()).hasSize(3);
        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isTrue();
    }

    @Test
    void 중복_그룹에_금액이_없는_혜택이_있으면_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(2L, null)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1)
                )
        );

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isTrue();
    }

    @Test
    void 중복_그룹에_음수_금액이_있으면_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(2L, -100000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1)
                )
        );

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isTrue();
    }

    @Test
    void 동일한_혜택이_중복되어도_한번만_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(1L, 1000000L)
                ),
                List.of()
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L);

        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 최대_선택_개수가_잘못되면_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L)
                ),
                List.of(
                        member(1L, 1L, 0)
                )
        );

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isTrue();
    }

    @Test
    void 동일_그룹의_선택_제한이_다르면_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(1L, 1000000L),
                        benefit(2L, 2000000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 2)
                )
        );

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isTrue();
    }

    @Test
    void 금액이_동일하면_혜택_ID가_작은_항목을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefit(2L, 1000000L),
                        benefit(1L, 1000000L)
                ),
                List.of(
                        member(1L, 1L, 1),
                        member(1L, 2L, 1)
                )
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 해당_혜택이_없으면_빈_결과를_반환한다() {

        var result = resolver.resolve(
                List.of(),
                List.of()
        );

        assertThat(result.selectedBenefits()).isEmpty();
        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isFalse();
    }

    // 테스트용 혜택 생성
    private EligibleBenefitRow benefit(
            Long id,
            Long annualAmount
    ) {
        return new EligibleBenefitRow(
                id,
                "테스트 혜택 " + id,
                annualAmount,
                annualAmount,
                "YEAR",
                null,
                "[]",
                new BigDecimal("0.80"),
                "연간 지원금 지급",
                "현금",
                null,
                "DONE",
                false,
                null
        );
    }

    // 테스트용 중복 그룹 구성원 생성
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

    private EligibleBenefitRow benefitWithExclusions(
            String exclusions
    ) {
        return new EligibleBenefitRow(
                1L,
                "테스트 지원금",
                1000000L,
                1000000L,
                "YEAR",
                null,
                exclusions,
                new BigDecimal("0.80"),
                "연간 지원금 지급",
                "현금",
                null,
                "DONE",
                false,
                null
        );
    }

    private ExclusionMemberRow memberWithQuote(
            Long groupId,
            Long benefitId,
            String sourceQuote
    ) {
        return new ExclusionMemberRow(
                groupId,
                "테스트 중복 그룹",
                sourceQuote,
                1,
                benefitId
        );
    }

    @Test
    void 중복_제한이_빈_배열이면_검증을_통과한다() {

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions("[]"),
                List.of()
        )).isTrue();
    }

    @Test
    void 중복_제한_정보가_null이면_검증에_실패한다() {

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(null),
                List.of()
        )).isFalse();
    }

    @Test
    void 중복_제한_정보가_빈_문자열이면_검증에_실패한다() {

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(""),
                List.of()
        )).isFalse();
    }

    @Test
    void 잘못된_JSON이면_검증에_실패한다() {

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions("{invalid json"),
                List.of()
        )).isFalse();
    }

    @Test
    void 중복_제한_원문이_없으면_검증에_실패한다() {

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions("[{}]"),
                List.of()
        )).isFalse();
    }

    @Test
    void 등록되지_않은_중복_제한은_검증에_실패한다() {

        String exclusions = """
            [
                {
                    "sourceQuote": "중복 지원 불가"
                }
            ]
            """;

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(exclusions),
                List.of()
        )).isFalse();
    }

    @Test
    void 등록된_중복_제한과_원문이_일치하면_검증을_통과한다() {

        String exclusions = """
            [
                {
                    "sourceQuote": "중복 지원 불가"
                }
            ]
            """;

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(exclusions),
                List.of(
                        memberWithQuote(
                                1L,
                                1L,
                                "중복 지원 불가"
                        )
                )
        )).isTrue();
    }

    @Test
    void 등록된_중복_제한과_원문이_다르면_검증에_실패한다() {

        String exclusions = """
            [
                {
                    "sourceQuote": "중복 지원 불가"
                }
            ]
            """;

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(exclusions),
                List.of(
                        memberWithQuote(
                                1L,
                                1L,
                                "다른 사업 중복 제한"
                        )
                )
        )).isFalse();
    }

    @Test
    void 여러_중복_제한_중_일부만_등록되면_검증에_실패한다() {

        String exclusions = """
            [
                {
                    "sourceQuote": "중복 지원 불가"
                },
                {
                    "sourceQuote": "유사 사업 중복 수혜 불가"
                }
            ]
            """;

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(exclusions),
                List.of(
                        memberWithQuote(
                                1L,
                                1L,
                                "중복 지원 불가"
                        )
                )
        )).isFalse();
    }

    @Test
    void 다른_혜택에_등록된_중복_제한은_인정하지_않는다() {

        String exclusions = """
            [
                {
                    "sourceQuote": "중복 지원 불가"
                }
            ]
            """;

        assertThat(resolver.hasVerifiedExclusionRules(
                benefitWithExclusions(exclusions),
                List.of(
                        memberWithQuote(
                                1L,
                                2L,
                                "중복 지원 불가"
                        )
                )
        )).isFalse();
    }

    private EligibleBenefitRow benefitForAmountSelection(
            Long benefitId,
            Long annualAmount
    ) {
        return new EligibleBenefitRow(
                benefitId,
                "테스트 지원금 " + benefitId,
                annualAmount,
                annualAmount,
                "YEAR",
                null,
                "[]",
                new BigDecimal("0.80"),
                "연간 지원금 지급",
                "현금",
                null,
                "DONE",
                false,
                null
        );
    }

    @Test
    void 최대_수령액을_기준으로_중복_혜택을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(1L, 3000000L),
                        benefitForAmountSelection(2L, 2000000L)
                ),
                List.of(
                        memberWithQuote(1L, 1L, "택1"),
                        memberWithQuote(1L, 2L, "택1")
                ),
                EligibleBenefitRow::annualAmount
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 예상_수령액을_기준으로_중복_혜택을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(1L, 3000000L),
                        benefitForAmountSelection(2L, 2000000L)
                ),
                List.of(
                        memberWithQuote(1L, 1L, "택1"),
                        memberWithQuote(1L, 2L, "택1")
                ),
                benefit -> benefit.benefitId().equals(1L)
                        ? 1000000L
                        : 1500000L
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(2L);

        assertThat(result.duplicateExclusionApplied()).isTrue();
        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 적용_금액이_null이면_중복_제한_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(1L, 3000000L),
                        benefitForAmountSelection(2L, 2000000L)
                ),
                List.of(
                        memberWithQuote(1L, 1L, "택1"),
                        memberWithQuote(1L, 2L, "택1")
                ),
                benefit -> benefit.benefitId().equals(1L)
                        ? null
                        : 1500000L
        );

        assertThat(result.unresolved()).isTrue();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 적용_금액이_음수이면_중복_제한_산정을_보류한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(1L, 3000000L),
                        benefitForAmountSelection(2L, 2000000L)
                ),
                List.of(
                        memberWithQuote(1L, 1L, "택1"),
                        memberWithQuote(1L, 2L, "택1")
                ),
                benefit -> -100000L
        );

        assertThat(result.unresolved()).isTrue();
        assertThat(result.duplicateExclusionApplied()).isFalse();
    }

    @Test
    void 적용_금액이_동일하면_혜택_ID가_작은_혜택을_선택한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(2L, 3000000L),
                        benefitForAmountSelection(1L, 2000000L)
                ),
                List.of(
                        memberWithQuote(1L, 1L, "택1"),
                        memberWithQuote(1L, 2L, "택1")
                ),
                benefit -> 1000000L
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L);

        assertThat(result.unresolved()).isFalse();
    }

    @Test
    void 중복_제한이_없으면_모든_혜택을_유지한다() {

        var result = resolver.resolve(
                List.of(
                        benefitForAmountSelection(1L, 3000000L),
                        benefitForAmountSelection(2L, 2000000L)
                ),
                List.of(),
                benefit -> 1000000L
        );

        assertThat(result.selectedBenefits())
                .extracting(EligibleBenefitRow::benefitId)
                .containsExactly(1L, 2L);

        assertThat(result.duplicateExclusionApplied()).isFalse();
        assertThat(result.unresolved()).isFalse();
    }
}