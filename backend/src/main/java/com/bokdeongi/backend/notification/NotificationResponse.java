package com.bokdeongi.backend.notification;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * NOTI-01 알림 조회 응답.
 *
 * @param unreadCount 읽지 않은 알림 수 (헤더 종 배지)
 * @param popup 로그인 후 홈 팝업에 보여 줄 건수
 * @param items 알림 목록 (읽지 않은 것 먼저)
 */
public record NotificationResponse(
        int unreadCount,
        Popup popup,
        List<Item> items
) {

    /**
     * 홈 팝업 건수. 둘 다 0이면 팝업을 띄우지 않는다.
     *
     * @param newEligibleCount 새로 신청 가능한 혜택 수 (읽지 않음)
     * @param closingSoonCount 7일 이내 마감되는 혜택 수 (읽지 않음)
     */
    public record Popup(
            int newEligibleCount,
            int closingSoonCount
    ) {
    }

    /**
     * 알림 한 건.
     *
     * @param id 알림 식별자 (종류-혜택ID)
     * @param type 알림 종류
     * @param benefitId 혜택 ID (상세 화면 이동용)
     * @param title 혜택 제목
     * @param applyEnd 신청 마감일, 없으면 null
     * @param dDay 마감까지 남은 일수 (0~7), 7일 넘게 남았거나 마감일이 없으면 null
     * @param read 읽음 여부
     * @param occurredAt 알림이 생긴 시각, 한국 시각(+09:00). 신규 해당은 처음 해당된 시각, 없으면 null
     */
    public record Item(
            String id,
            NotificationType type,
            long benefitId,
            String title,
            LocalDate applyEnd,
            Integer dDay,
            boolean read,
            OffsetDateTime occurredAt
    ) {
    }
}
