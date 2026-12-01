package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.dto.response.HomeSummaryResponse;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Service;

import java.util.function.Function;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class HomeAmountService {

    private final HomeExclusionRepository homeExclusionRepository;
    private final HomeExclusionResolver homeExclusionResolver;
    private final HomeAmountRuleResolver homeAmountRuleResolver;

    public HomeAmountService(
            HomeExclusionRepository homeExclusionRepository,
            HomeExclusionResolver homeExclusionResolver,
            HomeAmountRuleResolver homeAmountRuleResolver
    ) {
        this.homeExclusionRepository = homeExclusionRepository;
        this.homeExclusionResolver = homeExclusionResolver;
        this.homeAmountRuleResolver = homeAmountRuleResolver;
    }

    /**
     * HOME-01 수령 가능 금액 요약 계산
     */
    public HomeSummaryResponse.AmountSummary calculate(
            List<EligibleBenefitRow> benefits
    ) {

        List<EligibleBenefitRow> distinctBenefits =
                distinctBenefits(benefits);

        long annualizedAmount = 0L;
        int unknownCount = 0;
        boolean hasAnnualAmount = false;

        // 기존 연간 환산 참고 금액 계산
        for (EligibleBenefitRow benefit : distinctBenefits) {

            if (!hasValidAnnualAmount(benefit)) {
                unknownCount++;
                continue;
            }

            annualizedAmount = Math.addExact(
                    annualizedAmount,
                    benefit.annualAmount()
            );

            hasAnnualAmount = true;
        }

        Long calculatedAnnualizedAmount =
                hasAnnualAmount ? annualizedAmount : null;

        // 현금성 지원만 산정 대상으로 사용
        List<EligibleBenefitRow> cashBenefits =
                distinctBenefits.stream()
                        .filter(this::isCashSupport)
                        .toList();

        if (cashBenefits.isEmpty()) {
            return unavailableSummary(
                    calculatedAnnualizedAmount,
                    unknownCount
            );
        }

        // 검증된 지급 규칙이 없는 혜택이 존재하면
        // 전체 최대 금액 산정을 보류한다.
        boolean hasUnverifiedCashBenefit =
                cashBenefits.stream()
                        .anyMatch(benefit ->
                                !hasVerifiedAnnualAmount(benefit));

        if (hasUnverifiedCashBenefit) {
            return unavailableSummary(
                    calculatedAnnualizedAmount,
                    unknownCount
            );
        }

        List<Long> benefitIds = cashBenefits.stream()
                .map(EligibleBenefitRow::benefitId)
                .toList();

        List<ExclusionMemberRow> exclusionMembers =
                homeExclusionRepository.findExclusionMembers(
                        benefitIds
                );

        // 모든 중복 수급 제한이 검증되었는지 확인
        boolean hasUnverifiedExclusion =
                cashBenefits.stream()
                        .anyMatch(benefit ->
                                !homeExclusionResolver
                                        .hasVerifiedExclusionRules(
                                                benefit,
                                                exclusionMembers
                                        )
                        );

        if (hasUnverifiedExclusion) {
            return unavailableSummary(
                    calculatedAnnualizedAmount,
                    unknownCount
            );
        }

        // 중복 수급 제한 적용
        HomeExclusionResolver.ExclusionResult exclusionResult =
                homeExclusionResolver.resolve(
                        cashBenefits,
                        exclusionMembers,
                        homeAmountRuleResolver::resolveVerifiedAnnualAmount
                );

        if (exclusionResult.unresolved()) {
            return unavailableSummary(
                    calculatedAnnualizedAmount,
                    unknownCount
            );
        }

        long maxAmount = 0L;

        try {
            for (EligibleBenefitRow benefit :
                    exclusionResult.selectedBenefits()) {

                maxAmount = Math.addExact(
                        maxAmount,
                        homeAmountRuleResolver
                                .resolveVerifiedAnnualAmount(benefit)
                );
            }

        } catch (ArithmeticException e) {
            return unavailableSummary(
                    calculatedAnnualizedAmount,
                    unknownCount
            );
        }

        Long estimatedAmount = calculateEstimatedAmount(
                cashBenefits,
                exclusionMembers
        );

        return new HomeSummaryResponse.AmountSummary(
                estimatedAmount,
                maxAmount,
                calculatedAnnualizedAmount,
                unknownCount,
                exclusionResult.duplicateExclusionApplied()
        );
    }

    /**
     * 검증된 현금성 혜택의 연간 참고 금액을 계산한다.
     *
     * 실제 예상 수령액이나 전체 최대 수령액은 아니다.
     */
    public ReferenceAmount calculateReferenceAmount(
            List<EligibleBenefitRow> benefits
    ) {
        return calculatePartialReference(
                benefits,
                homeAmountRuleResolver::resolveVerifiedAnnualAmount
        );
    }

    /**
     * 수동 검수 및 자동 추출 금액을 포함한
     * 연간 참고 금액을 계산한다.
     */
    public ReferenceAmount calculateCandidateAmount(
            List<EligibleBenefitRow> benefits
    ) {
        return calculatePartialReference(
                benefits,
                homeAmountRuleResolver::resolveCandidateAnnualAmount
        );
    }

    /**
     * 산정 가능한 현금성 혜택의 부분 합산 금액 계산
     */
    private ReferenceAmount calculatePartialReference(
            List<EligibleBenefitRow> benefits,
            Function<EligibleBenefitRow, Long> amountProvider
    ) {

        List<EligibleBenefitRow> cashBenefits =
                distinctBenefits(benefits).stream()
                        .filter(this::isCashSupport)
                        .toList();

        if (cashBenefits.isEmpty()) {
            return unavailableReferenceAmount(0);
        }

        List<Long> benefitIds = cashBenefits.stream()
                .map(EligibleBenefitRow::benefitId)
                .toList();

        List<ExclusionMemberRow> exclusionMembers =
                homeExclusionRepository.findExclusionMembers(
                        benefitIds
                );

        Map<Long, Set<Long>> groupsByBenefit =
                new LinkedHashMap<>();

        Map<Long, Set<Long>> membersByGroup =
                new LinkedHashMap<>();

        for (ExclusionMemberRow member : exclusionMembers) {

            groupsByBenefit
                    .computeIfAbsent(
                            member.benefitId(),
                            key -> new HashSet<>()
                    )
                    .add(member.groupId());

            membersByGroup
                    .computeIfAbsent(
                            member.groupId(),
                            key -> new HashSet<>()
                    )
                    .add(member.benefitId());
        }

        Set<Long> excludedBenefitIds = new HashSet<>();

        // 지급 규칙 및 중복 수급 제한 검증
        for (EligibleBenefitRow benefit : cashBenefits) {

            Set<Long> groupIds =
                    groupsByBenefit.getOrDefault(
                            benefit.benefitId(),
                            Set.of()
                    );

            // 현재 산정 방식에서 사용할 수 없는 금액 제외
            if (amountProvider.apply(benefit) == null) {
                excludedBenefitIds.add(benefit.benefitId());
                continue;
            }

            // 중복 제한 원문 및 등록된 규칙 검증
            if (!homeExclusionResolver.hasVerifiedExclusionRules(
                    benefit,
                    exclusionMembers
            )) {

                excludedBenefitIds.add(benefit.benefitId());
                continue;
            }

            // 복합 중복 그룹 제외
            if (groupIds.size() > 1) {
                excludedBenefitIds.add(benefit.benefitId());
            }
        }

        // 산정 불가 혜택과 연결된 그룹도 함께 제외
        boolean changed;

        do {
            changed = false;

            for (Set<Long> groupMembers :
                    membersByGroup.values()) {

                boolean containsExcluded =
                        groupMembers.stream()
                                .anyMatch(
                                        excludedBenefitIds::contains
                                );

                if (containsExcluded
                        && excludedBenefitIds.addAll(groupMembers)) {
                    changed = true;
                }
            }

        } while (changed);

        List<EligibleBenefitRow> calculableBenefits =
                new ArrayList<>();

        for (EligibleBenefitRow benefit : cashBenefits) {

            if (!excludedBenefitIds.contains(
                    benefit.benefitId()
            )) {
                calculableBenefits.add(benefit);
            }
        }

        if (calculableBenefits.isEmpty()) {
            return unavailableReferenceAmount(
                    cashBenefits.size()
            );
        }

        // 검증된 혜택의 중복 수급 제한 적용
        HomeExclusionResolver.ExclusionResult exclusionResult =
                homeExclusionResolver.resolve(
                        calculableBenefits,
                        exclusionMembers,
                        amountProvider
                );

        if (exclusionResult.unresolved()) {
            return unavailableReferenceAmount(
                    cashBenefits.size()
            );
        }

        long amount = 0L;

        try {
            for (EligibleBenefitRow benefit :
                    exclusionResult.selectedBenefits()) {

                amount = Math.addExact(
                        amount,
                        amountProvider.apply(benefit)
                );
            }

        } catch (ArithmeticException e) {
            return unavailableReferenceAmount(
                    cashBenefits.size()
            );
        }

        int includedCount =
                exclusionResult.selectedBenefits().size();

        int excludedCount =
                cashBenefits.size() - includedCount;

        return new ReferenceAmount(
                includedCount > 0 ? amount : null,
                includedCount,
                excludedCount,
                exclusionResult.duplicateExclusionApplied()
        );
    }

    /**
     * 지급 금액은 검수되었으나 실제 지급 조건을
     * 추가로 확인해야 하는 혜택의 참고 금액을 계산한다.
     *
     * 실제 수령 가능 금액이나 중복 수급 가능 금액을
     * 보장하지 않는다.
     */
    public ConditionalAmount calculateConditionalAmount(
            List<EligibleBenefitRow> benefits
    ) {

        List<EligibleBenefitRow> distinctBenefits =
                distinctBenefits(benefits);

        long conditionalAmount = 0L;
        int conditionalBenefitCount = 0;

        try {

            for (EligibleBenefitRow benefit : distinctBenefits) {

                Long amount = homeAmountRuleResolver
                        .resolveConditionalAnnualAmount(benefit);

                if (amount == null || amount <= 0) {
                    continue;
                }

                conditionalAmount = Math.addExact(
                        conditionalAmount,
                        amount
                );

                conditionalBenefitCount++;
            }

        } catch (ArithmeticException e) {
            return new ConditionalAmount(null, 0);
        }

        return new ConditionalAmount(
                conditionalBenefitCount > 0
                        ? conditionalAmount
                        : null,
                conditionalBenefitCount
        );
    }

    /**
     * 예상 및 최대 수령액 산정이 불가능한 경우
     */
    private HomeSummaryResponse.AmountSummary unavailableSummary(
            Long annualizedAmount,
            int unknownCount
    ) {

        return new HomeSummaryResponse.AmountSummary(
                null,
                null,
                annualizedAmount,
                unknownCount,
                false
        );
    }

    /**
     * 참고 금액 산정이 불가능한 경우
     */
    private ReferenceAmount unavailableReferenceAmount(
            int excludedCount
    ) {

        return new ReferenceAmount(
                null,
                0,
                excludedCount,
                false
        );
    }

    /**
     * 동일한 혜택의 중복 합산 방지
     */
    private List<EligibleBenefitRow> distinctBenefits(
            List<EligibleBenefitRow> benefits
    ) {

        Map<Long, EligibleBenefitRow> uniqueBenefits =
                new LinkedHashMap<>();

        for (EligibleBenefitRow benefit : benefits) {

            uniqueBenefits.putIfAbsent(
                    benefit.benefitId(),
                    benefit
            );
        }

        return List.copyOf(uniqueBenefits.values());
    }

    /**
     * 유효한 연간 환산 금액 확인
     */
    private boolean hasValidAnnualAmount(
            EligibleBenefitRow benefit
    ) {
        return benefit.annualAmount() != null
                && benefit.annualAmount() >= 0;
    }

    /**
     * 자격 규칙 및 실제 지급 금액 규칙 검증
     */
    private boolean hasVerifiedAnnualAmount(
            EligibleBenefitRow benefit
    ) {

        return homeAmountRuleResolver
                .resolveVerifiedAnnualAmount(benefit) != null;
    }

    /**
     * 현금성 지원 여부 확인
     */
    private boolean isCashSupport(
            EligibleBenefitRow benefit
    ) {

        return "현금".equals(benefit.supportType())
                || "현금(장학금)".equals(benefit.supportType());
    }

    /**
     * 사용자별 예상 수령액을 독립적으로 계산한다.
     *
     * 최대 수령액 기준으로 선택된 혜택과 관계없이
     * 사용자별 예상 지급액을 기준으로 중복 제한을 적용한다.
     */
    private Long calculateEstimatedAmount(
            List<EligibleBenefitRow> benefits,
            List<ExclusionMemberRow> exclusionMembers
    ) {

        if (benefits.isEmpty()) {
            return null;
        }

        // 혜택별 예상 지급액 저장
        Map<Long, Long> estimatedAmounts =
                new LinkedHashMap<>();

        for (EligibleBenefitRow benefit : benefits) {

            Long amount = homeAmountRuleResolver.resolve(
                    benefit,
                    hasVerifiedPaymentConditions(benefit)
            );

            // 개인별 지급액을 확인할 수 없으면 산정 보류
            if (amount == null || amount < 0) {
                return null;
            }

            estimatedAmounts.put(
                    benefit.benefitId(),
                    amount
            );
        }

        // 예상 지급액 기준으로 중복 수급 제한 적용
        HomeExclusionResolver.ExclusionResult exclusionResult =
                homeExclusionResolver.resolve(
                        benefits,
                        exclusionMembers,
                        benefit -> estimatedAmounts.get(
                                benefit.benefitId()
                        )
                );

        if (exclusionResult.unresolved()) {
            return null;
        }

        long estimatedAmount = 0L;

        try {
            for (EligibleBenefitRow benefit :
                    exclusionResult.selectedBenefits()) {

                Long amount = estimatedAmounts.get(
                        benefit.benefitId()
                );

                estimatedAmount = Math.addExact(
                        estimatedAmount,
                        amount
                );
            }

        } catch (ArithmeticException e) {
            return null;
        }

        return estimatedAmount;
    }

    /**
     * 기존 자격 판정 규칙이 실제 지급 조건을
     * 모두 포함하는지 확인한다.
     *
     * 최신 ELIGIBLE 혜택을 대상으로 사용한다.
     */
    private boolean hasVerifiedPaymentConditions(
            EligibleBenefitRow benefit
    ) {

        return homeAmountRuleResolver
                .hasVerifiedPaymentConditions(benefit);
    }

    /**
     * 검증된 현금성 지원의 부분 합산 참고 금액
     */
    public record ReferenceAmount(
            Long amount,
            int includedCount,
            int excludedCount,
            boolean duplicateExclusionApplied
    ) {
    }

    /**
     * 지급 조건 추가 확인이 필요한 혜택의 참고 금액
     */
    public record ConditionalAmount(
            Long amount,
            int benefitCount
    ) {
    }
}