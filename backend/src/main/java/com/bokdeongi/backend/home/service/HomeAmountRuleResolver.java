package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

/**
 * HOME-01 지급 금액 및 예상 수령액 산정 규칙
 */
@Component
public class HomeAmountRuleResolver {

    private static final BigDecimal MIN_AMOUNT_CONFIDENCE =
            new BigDecimal("0.80");

    private final ObjectMapper objectMapper =
            new ObjectMapper();

    /**
     * 사용자별 지급 조건까지 확인된 경우
     * 연간 예상 수령액을 계산한다.
     */
    public Long resolve(
            EligibleBenefitRow benefit,
            boolean conditionsSatisfied
    ) {

        if (!conditionsSatisfied) {
            return null;
        }

        return resolveVerifiedAnnualAmount(benefit);
    }

    /**
     * 검증된 정액 지급 규칙을 기반으로
     * 연간 참고 금액을 계산한다.
     *
     * 실제 사용자 수령액을 보장하지 않는다.
     */
    public Long resolveVerifiedAnnualAmount(
            EligibleBenefitRow benefit
    ) {

        if (benefit == null
                || !hasResolvedEligibilityRules(benefit)
                || !hasReliableAmount(benefit)) {
            return null;
        }

        String amountDetail = benefit.amountDetail();

        if (amountDetail == null
                || amountDetail.isBlank()) {
            return null;
        }

        try {
            JsonNode root =
                    objectMapper.readTree(amountDetail);

            if (root == null || !root.isObject()) {
                return null;
            }

            // 기존 정액 지급 JSON 규칙 유지
            if (!"FIXED".equals(
                    root.path("paymentType").asText()
            )) {
                return null;
            }

            JsonNode verifiedNode =
                    root.path("verified");

            if (!verifiedNode.isBoolean()
                    || !verifiedNode.asBoolean()) {
                return null;
            }

            JsonNode paymentAmountNode =
                    root.path("paymentAmount");

            JsonNode annualPaymentCountNode =
                    root.path("annualPaymentCount");

            // 지급 금액 및 횟수 자료형 검증
            if (!paymentAmountNode.isIntegralNumber()
                    || !paymentAmountNode.canConvertToLong()
                    || !annualPaymentCountNode.isIntegralNumber()
                    || !annualPaymentCountNode.canConvertToInt()) {
                return null;
            }

            JsonNode sourceQuote =
                    root.path("sourceQuote");

            // 지급 근거 원문 확인
            if (!sourceQuote.isTextual()
                    || sourceQuote.asText().isBlank()) {
                return null;
            }

            // 검증된 근거와 현재 금액 원문 비교
            if (!benefit.amountSourceQuote()
                    .contains(sourceQuote.asText())) {
                return null;
            }

            Long calculatedAmount = calculateFixedAmount(
                    paymentAmountNode.asLong(),
                    annualPaymentCountNode.asInt(),
                    true,
                    true
            );

            if (calculatedAmount == null) {
                return null;
            }

            // 기존 연간 환산 금액과 일관성 확인
            if (!calculatedAmount.equals(
                    benefit.annualAmount()
            )) {
                return null;
            }

            return calculatedAmount;

        } catch (JacksonException e) {
            return null;
        }
    }

    /**
     * 자격 판정 규칙의 처리 상태를 확인한다.
     */
    private boolean hasResolvedEligibilityRules(
            EligibleBenefitRow benefit
    ) {

        return "DONE".equals(benefit.rulesStatus())
                && !benefit.codeConflict()
                && !hasUnparsedConditions(
                benefit.unparsedConditions()
        );
    }

    /**
     * 미해석 조건 존재 여부 확인
     */
    private boolean hasUnparsedConditions(
            String unparsedConditions
    ) {

        if (unparsedConditions == null
                || unparsedConditions.isBlank()) {
            return false;
        }

        try {
            JsonNode root =
                    objectMapper.readTree(
                            unparsedConditions
                    );

            return root == null
                    || !(root.isNull()
                    || (root.isArray()
                    && root.isEmpty()));

        } catch (JacksonException e) {
            return true;
        }
    }

    /**
     * 금액 신뢰도 및 산정 근거 확인
     */
    private boolean hasReliableAmount(
            EligibleBenefitRow benefit
    ) {

        return benefit.annualAmount() != null
                && benefit.annualAmount() >= 0
                && benefit.amountConfidence() != null
                && benefit.amountConfidence()
                .compareTo(MIN_AMOUNT_CONFIDENCE) >= 0
                && benefit.amountSourceQuote() != null
                && !benefit.amountSourceQuote().isBlank();
    }

    /**
     * 정액 지급액과 연간 지급 횟수를 기반으로
     * 연간 지급 금액을 계산한다.
     */
    public Long calculateFixedAmount(
            Long paymentAmount,
            Integer annualPaymentCount,
            boolean verified,
            boolean conditionsSatisfied
    ) {

        if (!verified || !conditionsSatisfied) {
            return null;
        }

        if (paymentAmount == null
                || paymentAmount < 0) {
            return null;
        }

        if (annualPaymentCount == null
                || annualPaymentCount <= 0) {
            return null;
        }

        try {
            return Math.multiplyExact(
                    paymentAmount,
                    annualPaymentCount.longValue()
            );

        } catch (ArithmeticException e) {
            return null;
        }
    }

    /**
     * 검증된 연간 지급 상한을 반환한다.
     *
     * 전체 수령 가능 금액이나
     * 실제 사용자 지급액을 보장하지 않는다.
     */
    public Long calculateMaximumAmount(
            Long annualMaximumAmount,
            boolean verified
    ) {

        if (!verified
                || annualMaximumAmount == null
                || annualMaximumAmount < 0) {
            return null;
        }

        return annualMaximumAmount;
    }

    /**
     * 사용자에게 적용되는 차등 지급액을 계산한다.
     *
     * applicablePaymentAmount는 사용자별 지급 구간이
     * 확인된 이후 전달받은 금액이다.
     */
    public Long calculateVariableAmount(
            Long applicablePaymentAmount,
            Integer annualPaymentCount,
            Long annualMaximumAmount,
            boolean verified,
            boolean conditionsSatisfied
    ) {

        Long maximumAmount = calculateMaximumAmount(
                annualMaximumAmount,
                verified
        );

        if (maximumAmount == null) {
            return null;
        }

        Long calculatedAmount = calculateFixedAmount(
                applicablePaymentAmount,
                annualPaymentCount,
                verified,
                conditionsSatisfied
        );

        if (calculatedAmount == null) {
            return null;
        }

        // 계산 결과가 검증된 연간 상한을 초과하면 산정 보류
        if (calculatedAmount > maximumAmount) {
            return null;
        }

        return calculatedAmount;
    }

    /**
     * 실제 인정된 연간 지급액과 연간 지급 한도를
     * 비교하여 수령 가능 금액을 계산한다.
     *
     * 연간 지급액과 지급 한도가 모두 확인된 경우에만
     * 산정한다.
     */
    public Long calculateCappedAmount(
            Long eligibleAnnualAmount,
            Long annualMaximumAmount,
            boolean verified,
            boolean conditionsSatisfied
    ) {

        if (!verified || !conditionsSatisfied) {
            return null;
        }

        if (eligibleAnnualAmount == null
                || eligibleAnnualAmount < 0) {
            return null;
        }

        Long maximumAmount = calculateMaximumAmount(
                annualMaximumAmount,
                verified
        );

        if (maximumAmount == null) {
            return null;
        }

        return Math.min(
                eligibleAnnualAmount,
                maximumAmount
        );
    }
}