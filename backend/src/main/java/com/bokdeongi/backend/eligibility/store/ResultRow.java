package com.bokdeongi.backend.eligibility.store;

import java.time.LocalDateTime;

/**
 * eligibility_results에 쓸 한 줄.
 *
 * @param newEligibleNotification 이번 판정에서 처음 해당된 경우의 알림 분류. 그 외에는 null
 * @param exists 이미 저장된 줄이 있으면 true (UPDATE), 없으면 INSERT
 */
public record ResultRow(long benefitId, String result, String previousResult, boolean nearMiss, String nearMissReason,
        String missingFieldsJson, String traceJson, int profileVersion, LocalDateTime firstEligibleAt,
        Boolean newEligibleNotification, LocalDateTime evaluatedAt, boolean exists) {
}
