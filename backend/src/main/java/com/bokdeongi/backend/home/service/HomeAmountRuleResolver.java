package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * HOME-01 지급 금액 및 예상 수령액 산정 규칙
 */
@Component
public class HomeAmountRuleResolver {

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

        if (!conditionsSatisfied
                || !hasVerifiedPaymentConditions(benefit)) {
            return null;
        }

        return resolveVerifiedAnnualAmount(benefit);
    }

    /**
     * 수동 검수된 정액 지급 규칙을 기반으로
     * 연간 참고 금액을 계산한다.
     *
     * 자동 추출 금액 및 신뢰도와 별개로 계산하며,
     * 실제 사용자 수령액을 보장하지 않는다.
     */
    public Long resolveVerifiedAnnualAmount(
            EligibleBenefitRow benefit
    ) {

        JsonNode root = resolveVerifiedAmountDetail(benefit);

        if (root == null) {
            return null;
        }

        return calculateFixedAmount(
                root.path("paymentAmount").asLong(),
                root.path("annualPaymentCount").asInt(),
                true,
                true
        );
    }

    /**
     * 기존 자격 판정 규칙이 실제 지급 조건을
     * 모두 포함하는지 확인한다.
     */
    public boolean hasVerifiedPaymentConditions(
            EligibleBenefitRow benefit
    ) {

        JsonNode root = resolveVerifiedAmountDetail(benefit);

        return root != null
                && root.path(
                "eligibilityCoversPaymentConditions"
        ).asBoolean()
                && resolveVerifiedAnnualAmount(benefit) != null;
    }

    /**
     * 지급 금액은 검수되었으나 실제 지급 조건을
     * 추가로 확인해야 하는 혜택의 금액을 반환한다.
     */
    public Long resolveConditionalAnnualAmount(
            EligibleBenefitRow benefit
    ) {

        JsonNode root = resolveVerifiedAmountDetail(benefit);

        if (root == null
                || root.path(
                "eligibilityCoversPaymentConditions"
        ).asBoolean()) {
            return null;
        }

        return calculateFixedAmount(
                root.path("paymentAmount").asLong(),
                root.path("annualPaymentCount").asInt(),
                true,
                true
        );
    }

    /**
     * 동기화 과정에서 검수된 수동 지급 규칙을 확인한다.
     *
     * 원문 수정일과 근거 문구의 대조는
     * AmountLabelPlanner에서 수행한다.
     */
    private JsonNode resolveVerifiedAmountDetail(
            EligibleBenefitRow benefit
    ) {

        if (benefit == null
                || !hasResolvedEligibilityRules(benefit)) {
            return null;
        }

        String amountDetail = benefit.amountDetail();

        if (amountDetail == null || amountDetail.isBlank()) {
            return null;
        }

        try {
            JsonNode root = objectMapper.readTree(amountDetail);

            if (root == null || !root.isObject()) {
                return null;
            }

            // 현재 지원하는 지급 유형은 정액 지급만 허용
            if (!"FIXED".equals(
                    root.path("paymentType").asText()
            )) {
                return null;
            }

            // 수동 검수 데이터만 허용
            if (!"MANUAL".equals(
                    root.path("source").asText()
            )) {
                return null;
            }

            JsonNode verifiedNode = root.path("verified");

            if (!verifiedNode.isBoolean()
                    || !verifiedNode.asBoolean()) {
                return null;
            }

            JsonNode paymentAmountNode =
                    root.path("paymentAmount");

            JsonNode annualPaymentCountNode =
                    root.path("annualPaymentCount");

            // 금액 및 지급 횟수 자료형 검증
            if (!paymentAmountNode.isIntegralNumber()
                    || !paymentAmountNode.canConvertToLong()
                    || !annualPaymentCountNode.isIntegralNumber()
                    || !annualPaymentCountNode.canConvertToInt()) {
                return null;
            }

            long paymentAmount = paymentAmountNode.asLong();
            int annualPaymentCount =
                    annualPaymentCountNode.asInt();

            // AmountLabelCatalog와 동일한 허용 범위
            if (paymentAmount <= 0
                    || annualPaymentCount < 1
                    || annualPaymentCount > 366) {
                return null;
            }

            JsonNode sourceQuote = root.path("sourceQuote");

            if (!sourceQuote.isTextual()
                    || sourceQuote.asText().isBlank()) {
                return null;
            }

            JsonNode labeledOn = root.path("labeledOn");

            if (!labeledOn.isTextual()
                    || labeledOn.asText().isBlank()) {
                return null;
            }

            // 검수 날짜 형식 검증
            LocalDate.parse(labeledOn.asText());

            JsonNode coversConditions = root.path(
                    "eligibilityCoversPaymentConditions"
            );

            if (!coversConditions.isBoolean()) {
                return null;
            }

            // Long 범위를 초과하는 지급 규칙은 제외
            if (calculateFixedAmount(
                    paymentAmount,
                    annualPaymentCount,
                    true,
                    true
            ) == null) {
                return null;
            }

            return root;

        } catch (JacksonException
                 | DateTimeParseException e) {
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