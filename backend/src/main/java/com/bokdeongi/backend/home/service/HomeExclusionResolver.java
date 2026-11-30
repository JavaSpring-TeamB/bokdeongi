package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeExclusionRepository.ExclusionMemberRow;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * HOME-01 중복 수급 제한 처리
 *
 * 확인된 중복 수급 그룹의 최대 선택 가능 개수를 적용한다.
 * 등록된 중복 제한과 공고 원문의 일치 여부를 검증한다.
 * 여러 그룹이 겹치는 복합 제한은 산정을 보류한다.
 */
@Component
public class HomeExclusionResolver {

    private final ObjectMapper objectMapper =
            new ObjectMapper();

    /**
     * 혜택의 중복 수급 제한이 등록된 그룹으로
     * 모두 처리 가능한지 확인한다.
     */
    public boolean hasVerifiedExclusionRules(
            EligibleBenefitRow benefit,
            List<ExclusionMemberRow> exclusionMembers
    ) {

        if (benefit == null || exclusionMembers == null) {
            return false;
        }

        String exclusions = benefit.exclusions();

        // 중복 제한 데이터 자체가 없으면
        // 제한 여부를 확인할 수 없는 상태로 처리
        if (exclusions == null || exclusions.isBlank()) {
            return false;
        }

        try {
            JsonNode root = objectMapper.readTree(exclusions);

            if (root == null || !root.isArray()) {
                return false;
            }

            // 등록된 중복 제한 원문 수집
            Set<String> registeredQuotes = new HashSet<>();

            for (ExclusionMemberRow member : exclusionMembers) {

                if (!benefit.benefitId()
                        .equals(member.benefitId())) {
                    continue;
                }

                if (member.groupId() == null
                        || member.maxSelectCount() < 1
                        || member.sourceQuote() == null
                        || member.sourceQuote().isBlank()) {
                    return false;
                }

                registeredQuotes.add(
                        normalizeQuote(member.sourceQuote())
                );
            }

            // 공고에 기록된 모든 중복 제한 검증
            for (JsonNode exclusion : root) {

                if (!exclusion.isObject()) {
                    return false;
                }

                JsonNode quoteNode =
                        exclusion.path("sourceQuote");

                if (!quoteNode.isTextual()
                        || quoteNode.asText().isBlank()) {
                    return false;
                }

                String sourceQuote =
                        normalizeQuote(quoteNode.asText());

                if (!registeredQuotes.contains(sourceQuote)) {
                    return false;
                }
            }

            return true;

        } catch (JacksonException e) {
            return false;
        }
    }

    /**
     * 비교를 위한 공백 정규화
     */
    private String normalizeQuote(String quote) {
        return quote.replaceAll("(?U)\\s+", " ").strip();
    }

    /**
     * 등록된 중복 수급 그룹의 선택 제한을 적용한다.
     */
    public ExclusionResult resolve(
            List<EligibleBenefitRow> benefits,
            List<ExclusionMemberRow> exclusionMembers
    ) {

        return resolve(
                benefits,
                exclusionMembers,
                EligibleBenefitRow::annualAmount
        );
    }

    /**
     * 산정 목적에 따른 금액을 기준으로
     * 중복 수급 제한을 적용한다.
     */
    public ExclusionResult resolve(
            List<EligibleBenefitRow> benefits,
            List<ExclusionMemberRow> exclusionMembers,
            Function<EligibleBenefitRow, Long> amountProvider
    ) {

        Map<Long, EligibleBenefitRow> benefitMap =
                new LinkedHashMap<>();

        // 동일한 혜택의 중복 합산 방지
        for (EligibleBenefitRow benefit : benefits) {
            benefitMap.putIfAbsent(
                    benefit.benefitId(),
                    benefit
            );
        }

        Map<Long, Integer> groupLimits =
                new HashMap<>();

        Map<Long, Set<Long>> groupMembers =
                new HashMap<>();

        // 그룹별 선택 제한 및 구성원 확인
        for (ExclusionMemberRow member : exclusionMembers) {

            if (!benefitMap.containsKey(member.benefitId())) {
                continue;
            }

            if (member.groupId() == null
                    || member.maxSelectCount() < 1) {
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

        // 복합 중복 그룹 확인
        Set<Long> restrictedBenefitIds =
                new HashSet<>();

        for (Set<Long> members : restrictedGroups.values()) {

            for (Long benefitId : members) {

                if (!restrictedBenefitIds.add(benefitId)) {
                    return unresolved(benefitMap);
                }
            }
        }

        Set<Long> excludedBenefitIds =
                new HashSet<>();

        // 그룹별 최대 선택 가능 개수 적용
        for (var entry : restrictedGroups.entrySet()) {

            Long groupId = entry.getKey();

            int maxSelectCount = groupLimits.get(groupId);

            List<EligibleBenefitRow> candidates =
                    new ArrayList<>();

            for (Long benefitId : entry.getValue()) {

                EligibleBenefitRow benefit =
                        benefitMap.get(benefitId);

                Long amount = amountProvider.apply(benefit);

                if (amount == null || amount < 0) {
                    return unresolved(benefitMap);
                }

                candidates.add(benefit);
            }

            // 연간 환산 금액 내림차순
            // 동일 금액이면 혜택 ID 오름차순
            candidates.sort(
                    Comparator
                            .comparing(amountProvider)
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