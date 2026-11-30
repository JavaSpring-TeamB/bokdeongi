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
}