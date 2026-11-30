package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HOME-01 중복 수급 제한 처리
 *
 * 확인된 중복 수급 그룹의 최대 선택 가능 개수를 적용한다.
 * 여러 그룹이 겹치는 복합 제한은 산정을 보류한다.
 */
@Component
public class HomeExclusionResolver {

    public ExclusionResult resolve(
            List<EligibleBenefitRow> benefits,
            List<ExclusionMemberRow> exclusionMembers
    ) {

        // 동일한 혜택이 여러 번 합산되지 않도록 관리
        Map<Long, EligibleBenefitRow> benefitMap =
                new LinkedHashMap<>();

        for (EligibleBenefitRow benefit : benefits) {
            benefitMap.putIfAbsent(
                    benefit.benefitId(),
                    benefit
            );
        }

        // 그룹별 중복 제한 정보
        Map<Long, Integer> groupLimits =
                new HashMap<>();

        Map<Long, Set<Long>> groupMembers =
                new HashMap<>();

        for (ExclusionMemberRow member : exclusionMembers) {

            // 현재 사용자에게 해당하는 혜택만 처리
            if (!benefitMap.containsKey(member.benefitId())) {
                continue;
            }

            if (member.maxSelectCount() < 1) {
                return unresolved(benefitMap);
            }

            Integer previousLimit = groupLimits.putIfAbsent(
                    member.groupId(),
                    member.maxSelectCount()
            );

            // 동일 그룹의 제한 정보가 일치하지 않는 경우
            if (previousLimit != null
                    && previousLimit != member.maxSelectCount()) {
                return unresolved(benefitMap);
            }

            groupMembers
                    .computeIfAbsent(
                            member.groupId(),
                            key -> new HashSet<>()
                    )
                    .add(member.benefitId());
        }

        // 실제 선택 제한이 발생하는 그룹 확인
        Map<Long, Set<Long>> restrictedGroups =
                new HashMap<>();

        for (var entry : groupMembers.entrySet()) {

            Long groupId = entry.getKey();

            int maxSelectCount = groupLimits.get(groupId);

            if (entry.getValue().size() > maxSelectCount) {
                restrictedGroups.put(
                        groupId,
                        entry.getValue()
                );
            }
        }

        // 여러 제한 그룹에 동시에 속하는 혜택 확인
        Set<Long> restrictedBenefitIds = new HashSet<>();

        for (Set<Long> members : restrictedGroups.values()) {

            for (Long benefitId : members) {

                if (!restrictedBenefitIds.add(benefitId)) {
                    return unresolved(benefitMap);
                }
            }
        }

        // 중복 제외 대상 혜택 ID
        Set<Long> excludedBenefitIds = new HashSet<>();

        for (var entry : restrictedGroups.entrySet()) {

            Long groupId = entry.getKey();

            int maxSelectCount = groupLimits.get(groupId);

            List<EligibleBenefitRow> candidates =
                    new ArrayList<>();

            for (Long benefitId : entry.getValue()) {

                EligibleBenefitRow benefit =
                        benefitMap.get(benefitId);

                // 금액이 불명확하면 최대 금액을 확정하지 않는다.
                if (benefit.annualAmount() == null
                        || benefit.annualAmount() < 0) {
                    return unresolved(benefitMap);
                }

                candidates.add(benefit);
            }

            // 연간 환산 금액이 높은 순서로 정렬
            candidates.sort(
                    Comparator
                            .comparing(
                                    EligibleBenefitRow::annualAmount
                            )
                            .reversed()
                            .thenComparing(
                                    EligibleBenefitRow::benefitId
                            )
            );

            // 최대 선택 가능 개수를 초과한 혜택 제외
            for (int i = maxSelectCount;
                 i < candidates.size();
                 i++) {

                excludedBenefitIds.add(
                        candidates.get(i).benefitId()
                );
            }
        }

        List<EligibleBenefitRow> selectedBenefits =
                benefitMap.values().stream()
                        .filter(benefit ->
                                !excludedBenefitIds.contains(
                                        benefit.benefitId()
                                )
                        )
                        .toList();

        return new ExclusionResult(
                selectedBenefits,
                !excludedBenefitIds.isEmpty(),
                false
        );
    }

    /**
     * 중복 제한 관계를 정확히 계산할 수 없는 경우
     */
    private ExclusionResult unresolved(
            Map<Long, EligibleBenefitRow> benefitMap
    ) {

        return new ExclusionResult(
                List.copyOf(benefitMap.values()),
                false,
                true
        );
    }

    /**
     * 중복 수급 제한 처리 결과
     */
    public record ExclusionResult(
            List<EligibleBenefitRow> selectedBenefits,
            boolean duplicateExclusionApplied,
            boolean unresolved
    ) {
    }
}