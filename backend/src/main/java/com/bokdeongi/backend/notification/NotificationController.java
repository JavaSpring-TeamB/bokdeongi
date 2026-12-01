package com.bokdeongi.backend.notification;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * NOTI-01, NOTI-02 신청 가능 혜택 알림 API.
 *
 * 로그인 후 홈 팝업과 헤더 알림창(종)이 쓰는 데이터를 내려준다.
 */
@RestController
@RequestMapping("/api/notifications")
@SecurityRequirement(name = "bearerAuth")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /**
     * NOTI-01 알림 목록·팝업 건수 조회.
     *
     * GET /api/notifications
     */
    @GetMapping
    public NotificationResponse getNotifications(Authentication authentication) {
        long userId = Long.parseLong(authentication.getName());
        return service.getNotifications(userId);
    }

    /**
     * NOTI-02 읽음 처리. 본문이 없거나 benefitIds가 비어 있으면 모두 읽음.
     *
     * POST /api/notifications/read  {"benefitIds": [7, 9]}
     */
    @PostMapping("/read")
    public Map<String, Integer> markRead(
            @RequestBody(required = false) NotificationReadRequest request,
            Authentication authentication
    ) {
        long userId = Long.parseLong(authentication.getName());
        int updated = service.markRead(userId, request == null ? null : request.benefitIds());
        return Map.of("updated", updated);
    }
}
