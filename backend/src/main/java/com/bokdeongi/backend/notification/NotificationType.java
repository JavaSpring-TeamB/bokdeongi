package com.bokdeongi.backend.notification;

/**
 * 알림 종류.
 * NEW_ELIGIBLE: 아직 확인하지 않은 신규 해당 혜택
 * CLOSING_SOON: 7일 이내 신청 마감되는 해당 혜택
 */
public enum NotificationType {
    NEW_ELIGIBLE,
    CLOSING_SOON
}
