package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.dto.response.HomeSummaryResponse;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Service;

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
            return new HomeSummaryResponse.AmountSummary(
                    null,
                    null,
                    calculatedAnnualizedAmount,
                    unknownCount,
                    false
            );
        }

        // 검증된 지급 규칙이 없는 혜택이 존재하면
        // 전체 최대 금액 산정을 보류한다.
        boolean hasUnverifiedCashBenefit =
                cashBenefits.stream()
                        .anyMatch(benefit ->
                                !hasVerifiedAnnualAmount(benefit));

        if (hasUnverifiedCashBenefit) {
            return new HomeSummaryResponse.AmountSummary(
                    null,
                    null,
                    calculatedAnnualizedAmount,
                    unknownCount,
                    false
            );
        }

        List<Long> benefitIds = cashBenefits.stream()
                .map(EligibleBenefitRow::benefitId)
                .toList();

        List<ExclusionMemberRow> exclusionMembers =
                homeExclusionRepository.findExclusionMembers(
                        benefitIds
                );

        Set<Long> registeredBenefitIds = new HashSet<>();

        for (ExclusionMemberRow member : exclusionMembers) {
            registeredBenefitIds.add(member.benefitId());
        }

        // 등록되지 않은 중복 수급 제한 확인
        boolean hasUnregisteredExclusion =
                cashBenefits.stream()
                        .anyMatch(benefit ->
                                hasExclusionRule(benefit)
                                        && !registeredBenefitIds.contains(
                                        benefit.benefitId()
                                )
                        );

        if (hasUnregisteredExclusion) {
            return new HomeSummaryResponse.AmountSummary(
                    null,
                    null,
                    calculatedAnnualizedAmount,
                    unknownCount,
                    false
            );
        }

        HomeExclusionResolver.ExclusionResult exclusionResult =
                homeExclusionResolver.resolve(
                        cashBenefits,
                        exclusionMembers
                );

        if (exclusionResult.unresolved()) {
            return new HomeSummaryResponse.AmountSummary(
                    null,
                    null,
                    calculatedAnnualizedAmount,
                    unknownCount,
                    false
            );
        }

        long maxAmount = 0L;

        try {
            for (EligibleBenefitRow benefit :
                    exclusionResult.selectedBenefits()) {

                maxAmount = Math.addExact(
                        maxAmount,
                        benefit.annualAmount()
                );
            }

        } catch (ArithmeticException e) {
            return new HomeSummaryResponse.AmountSummary(
                    null,
                    null,
                    calculatedAnnualizedAmount,
                    unknownCount,
                    false
            );
        }

        Long estimatedAmount = calculateEstimatedAmount(
                exclusionResult.selectedBenefits()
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

        List<EligibleBenefitRow> cashBenefits =
                distinctBenefits(benefits).stream()
                        .filter(this::isCashSupport)
                        .toList();

        if (cashBenefits.isEmpty()) {
            return new ReferenceAmount(
                    null,
                    0,
                    0,
                    false
            );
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

            // 검증되지 않은 지급 금액은 합산에서 제외
            if (!hasVerifiedAnnualAmount(benefit)) {
                excludedBenefitIds.add(benefit.benefitId());
                continue;
            }

            // 등록되지 않은 중복 수급 제한 제외
            if (hasExclusionRule(benefit)
                    && groupIds.isEmpty()) {

                excludedBenefitIds.add(benefit.benefitId());
                continue;
            }

            // 복합 중복 그룹 제외
            if (groupIds.size() > 1) {
                excludedBenefitIds.add(benefit.benefitId());
            }
        }

        // 산정 불가 혜택과 연결된 중복 그룹도 함께 제외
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
            return new ReferenceAmount(
                    null,
                    0,
                    cashBenefits.size(),
                    false
            );
        }

        HomeExclusionResolver.ExclusionResult exclusionResult =
                homeExclusionResolver.resolve(
                        calculableBenefits,
                        exclusionMembers
                );

        if (exclusionResult.unresolved()) {
            return new ReferenceAmount(
                    null,
                    0,
                    cashBenefits.size(),
                    false
            );
        }

        long amount = 0L;

        try {
            for (EligibleBenefitRow benefit :
                    exclusionResult.selectedBenefits()) {

                amount = Math.addExact(
                        amount,
                        benefit.annualAmount()
                );
            }

        } catch (ArithmeticException e) {
            return new ReferenceAmount(
                    null,
                    0,
                    cashBenefits.size(),
                    false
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
     * 중복 수급 제한 기록 확인
     */
    private boolean hasExclusionRule(
            EligibleBenefitRow benefit
    ) {

        String exclusions = benefit.exclusions();

        if (exclusions == null || exclusions.isBlank()) {
            return false;
        }

        String normalized =
                exclusions.replaceAll("\\s+", "");

        return !normalized.equals("[]")
                && !normalized.equals("null");
    }

    /**
     * 사용자별 예상 수령액 계산
     */
    private Long calculateEstimatedAmount(
            List<EligibleBenefitRow> benefits
    ) {

        if (benefits.isEmpty()) {
            return null;
        }

        long estimatedAmount = 0L;

        for (EligibleBenefitRow benefit : benefits) {

            Long amount = homeAmountRuleResolver.resolve(
                    benefit,
                    hasVerifiedPaymentConditions(benefit)
            );

            if (amount == null) {
                return null;
            }

            try {
                estimatedAmount = Math.addExact(
                        estimatedAmount,
                        amount
                );

            } catch (ArithmeticException e) {
                return null;
            }
        }

        return estimatedAmount;
    }

    /**
     * 개인별 실제 지급 조건 확인
     *
     * 현재 사용자 프로필과 자격 판정 정보만으로
     * 모든 지급 조건을 검증할 수 없으므로 산정을 보류한다.
     */
    private boolean hasVerifiedPaymentConditions(
            EligibleBenefitRow benefit
    ) {
        return false;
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
}