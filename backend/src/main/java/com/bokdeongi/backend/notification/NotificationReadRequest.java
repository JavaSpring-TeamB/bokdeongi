package com.bokdeongi.backend.notification;

import java.util.List;

/**
 * NOTI-02 읽음 처리 요청.
 *
 * @param benefitIds 읽음 처리할 혜택 ID 목록. 비어 있거나 없으면 지금 읽지 않은 알림 전체(모두 읽음)
 */
public record NotificationReadRequest(
        List<Long> benefitIds
) {
}
