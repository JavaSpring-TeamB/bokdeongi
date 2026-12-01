package com.bokdeongi.backend.home.dto.response;

import java.time.LocalDate;
import java.util.List;
import java.time.OffsetDateTime;

/**
 * HOME-01 홈 대시보드 응답 DTO
 *
 * 로그인 사용자의 프로필 완료 여부, 예상 수령 금액,
 * 마감 임박 혜택, 신청현황, 맞춤 추천 및 아깝게 탈락한 혜택 정보를
 * 홈 화면에 전달하기 위한 응답 데이터 구조이다.
 */
public record HomeSummaryResponse(
        boolean profileCompleted,
        Short profileStep,
        boolean eligibilityUpdating,
        AmountSummary amountSummary,
        List<ClosingSoonItem> closingSoon,
        ApplicationSummary applicationSummary,
        List<RecommendationItem> recommendations,
        List<RecommendationItem> nearMissBenefits,
        long totalCount,
        long eligibleCount,
        long conditionalCount,
        long ineligibleCount,
        OffsetDateTime benefitDataUpdatedAt
) {

    /**
     * HOME-01 수령 가능 금액 요약
     *
     * estimatedAmount: 개인별 지급 조건을 검증한 예상 수령액
     * maxAmount: 산정 조건을 충족한 현금성 지원의 최대 금액 후보
     * annualizedAmount: 전체 지원 유형의 연간 환산 참고 금액
     * unknownAmountCount: 유효한 연간 환산 금액이 없는 혜택 건수
     * duplicateExclusionApplied: 최대 금액 계산 시 중복 제외 여부
     *
     * calculableAmount: 산정 가능한 현금성 혜택의 부분 합산 참고 금액
     * calculableBenefitCount: 참고 금액 합산에 포함된 혜택 건수
     * excludedBenefitCount: 합산에서 제외된 현금성 혜택 건수
     * referenceDuplicateExclusionApplied: 참고 금액 중복 제외 여부
     *
     * conditionalAmount: 지급 조건 추가 확인이 필요한 검수 금액의 참고 합계
     * conditionalBenefitCount: 지급 조건 추가 확인이 필요한 혜택 건수
     *
     * conditionalAmount는 중복 수급 제한이 반영되지 않은 참고 금액이며,
     * 실제 수령 가능 금액을 보장하지 않는다.
     */
    public record AmountSummary(
            Long estimatedAmount,
            Long maxAmount,
            Long annualizedAmount,
            int unknownAmountCount,
            boolean duplicateExclusionApplied,
            Long calculableAmount,
            int calculableBenefitCount,
            int excludedBenefitCount,
            boolean referenceDuplicateExclusionApplied,
            Long conditionalAmount,
            int conditionalBenefitCount,
            CandidateAmount candidateAmount
    ) {

        /**
         * 기존 11개 필드 생성자 호환 유지
         */
        public AmountSummary(
                Long estimatedAmount,
                Long maxAmount,
                Long annualizedAmount,
                int unknownAmountCount,
                boolean duplicateExclusionApplied,
                Long calculableAmount,
                int calculableBenefitCount,
                int excludedBenefitCount,
                boolean referenceDuplicateExclusionApplied,
                Long conditionalAmount,
                int conditionalBenefitCount
        ) {
            this(
                    estimatedAmount,
                    maxAmount,
                    annualizedAmount,
                    unknownAmountCount,
                    duplicateExclusionApplied,
                    calculableAmount,
                    calculableBenefitCount,
                    excludedBenefitCount,
                    referenceDuplicateExclusionApplied,
                    conditionalAmount,
                    conditionalBenefitCount,
                    new CandidateAmount(null, 0, 0, false)
            );
        }

        /**
         * 기존 5개 필드 생성자 호환 유지
         */
        public AmountSummary(
                Long estimatedAmount,
                Long maxAmount,
                Long annualizedAmount,
                int unknownAmountCount,
                boolean duplicateExclusionApplied
        ) {
            this(
                    estimatedAmount,
                    maxAmount,
                    annualizedAmount,
                    unknownAmountCount,
                    duplicateExclusionApplied,
                    null,
                    0,
                    0,
                    false
            );
        }

        /**
         * 기존 9개 필드 생성자 호환 유지
         */
        public AmountSummary(
                Long estimatedAmount,
                Long maxAmount,
                Long annualizedAmount,
                int unknownAmountCount,
                boolean duplicateExclusionApplied,
                Long calculableAmount,
                int calculableBenefitCount,
                int excludedBenefitCount,
                boolean referenceDuplicateExclusionApplied
        ) {
            this(
                    estimatedAmount,
                    maxAmount,
                    annualizedAmount,
                    unknownAmountCount,
                    duplicateExclusionApplied,
                    calculableAmount,
                    calculableBenefitCount,
                    excludedBenefitCount,
                    referenceDuplicateExclusionApplied,
                    null,
                    0
            );
        }
    }

    /**
     * 자동 추출 금액을 포함한 현금성 혜택의
     * 부분 합산 참고 금액.
     */
    public record CandidateAmount(
            Long amount,
            int includedCount,
            int excludedCount,
            boolean duplicateExclusionApplied
    ) {
    }

    /**
     * 마감 임박 혜택의 공고 정보와 남은 일수를 전달하는 DTO.
     */
    public record ClosingSoonItem(
            Long benefitId,
            String title,
            LocalDate applyEnd,
            long dDay,
            String eligibilityStatus
    ) {
    }

    /**
     * 신청 진행 및 완료 건수와 신청 목록을 전달하는 DTO.
     */
    public record ApplicationSummary(
            int inProgressCount,
            int completedCount,
            List<ApplicationItem> items
    ) {
    }

    /**
     * 개별 혜택의 신청 상태, 진행 단계 및 진행률을 전달하는 DTO.
     */
    public record ApplicationItem(
            Long benefitId,
            String title,
            String appStatus,
            Short step,
            Integer progressPercent
    ) {
    }

    /**
     * 맞춤 추천 및 아깝게 탈락한 혜택의 정보를 전달하는 DTO.
     */
    public record RecommendationItem(
            Long benefitId,
            String title,
            String eligibilityStatus,
            String reason
    ) {
    }
}