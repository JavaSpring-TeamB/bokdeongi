package com.bokdeongi.backend.notification;

import com.bokdeongi.backend.notification.NotificationRepository.CandidateRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NotificationServiceTest {

    private static final long USER_ID = 137L;
    // 지금 = 2026-12-01 12:00 (서울) = 2026-12-01 03:00 (UTC). DB 시각은 UTC (D-72)
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), KOREA);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 3, 0); // UTC

    private NotificationRepository repository;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        service = new NotificationService(repository, CLOCK);
        // 첫 판정은 60일 전
        when(repository.findFirstEligibleAt(USER_ID)).thenReturn(NOW.minusDays(60));
    }

    private static CandidateRow row(long id, LocalDate applyEnd, LocalDateTime firstEligibleAt,
                                    LocalDateTime seenAt, String appStatus) {
        return new CandidateRow(id, "혜택" + id, applyEnd, firstEligibleAt, seenAt, appStatus, null);
    }

    /**
     * 확인하지 않은 신규 해당은 NEW_ELIGIBLE, 확인했지만 7일 이내 마감이면 CLOSING_SOON으로 보여 준다.
     */
    @Test
    void shouldBuildNewAndClosingSoonNotifications() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(7L, TODAY.plusDays(33), NOW.minusMinutes(10), null, null),
                row(9L, TODAY.plusDays(3), NOW.minusDays(30), NOW.minusDays(20), null)
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(2, response.unreadCount());
        assertEquals(1, response.popup().newEligibleCount());
        assertEquals(1, response.popup().closingSoonCount());

        NotificationResponse.Item first = response.items().get(0);
        assertEquals("NEW_ELIGIBLE-7", first.id());
        assertEquals(NotificationType.NEW_ELIGIBLE, first.type());
        assertNull(first.dDay());
        assertFalse(first.read());
        // DB의 UTC 02:50 → 응답은 한국 시각 11:50+09:00
        assertEquals(OffsetDateTime.parse("2026-12-01T11:50:00+09:00"), first.occurredAt());

        NotificationResponse.Item second = response.items().get(1);
        assertEquals(NotificationType.CLOSING_SOON, second.type());
        assertEquals(9L, second.benefitId());
        assertEquals(3, second.dDay());
        assertFalse(second.read());
    }

    /**
     * 신규 해당이면서 7일 이내 마감인 혜택은 신규 알림 하나로만 보여 주고 D-day를 채운다.
     */
    @Test
    void shouldShowOneNotificationPerBenefit() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(5L, TODAY.plusDays(2), NOW.minusHours(1), null, null),
                row(5L, TODAY.plusDays(2), NOW.minusHours(1), null, "IN_PROGRESS")
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(1, response.items().size());
        assertEquals(NotificationType.NEW_ELIGIBLE, response.items().get(0).type());
        assertEquals(2, response.items().get(0).dDay());
        assertEquals(0, response.popup().closingSoonCount());
    }

    /**
     * 마감 7일 전 이후에 확인했으면 마감 임박 알림은 읽음이다.
     */
    @Test
    void shouldTreatClosingSoonAsReadWhenSeenInsideWindow() {
        LocalDate applyEnd = TODAY.plusDays(5);
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(9L, applyEnd, NOW.minusDays(30), applyEnd.minusDays(6).atTime(9, 0), null)
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertTrue(response.items().get(0).read());
        assertEquals(0, response.unreadCount());
        assertEquals(0, response.popup().closingSoonCount());
    }

    /**
     * 마감 7일 전의 시작은 한국 날짜 0시다. seen_at(UTC)과 비교할 때 9시간을 맞춘다.
     * 12/6 마감 → 11/29 00:00(서울) = 11/28 15:00(UTC)부터 확인한 것만 읽음.
     */
    @Test
    void shouldCompareClosingWindowInUtc() {
        LocalDate applyEnd = LocalDate.of(2026, 12, 6);
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(1L, applyEnd, NOW.minusDays(30), LocalDateTime.of(2026, 11, 28, 16, 0), null), // 11/29 01:00 서울
                row(2L, applyEnd, NOW.minusDays(30), LocalDateTime.of(2026, 11, 28, 14, 0), null)  // 11/28 23:00 서울
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(2, response.items().size());
        assertEquals(2L, response.items().get(0).benefitId());
        assertFalse(response.items().get(0).read());
        assertEquals(1L, response.items().get(1).benefitId());
        assertTrue(response.items().get(1).read());
    }

    /**
     * 최근 14일은 UTC 기준으로 센다. 첫 판정 기준도 UTC.
     */
    @Test
    void shouldCountRecentDaysInUtc() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(1L, null, LocalDateTime.of(2026, 11, 17, 3, 1), NOW.minusDays(1), null), // 14일 안
                row(2L, null, LocalDateTime.of(2026, 11, 17, 2, 59), NOW.minusDays(1), null) // 14일 밖
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(1, response.items().size());
        assertEquals(1L, response.items().get(0).benefitId());
    }

    /**
     * 이미 제출했거나 결과가 나온 혜택, 지난 마감, 오래된 확인 완료 혜택은 알리지 않는다.
     */
    @Test
    void shouldSkipAppliedExpiredAndOldBenefits() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(1L, TODAY.plusDays(2), NOW.minusHours(1), null, null),
                row(1L, TODAY.plusDays(2), NOW.minusHours(1), null, "SUBMITTED"),
                row(2L, TODAY.plusDays(2), NOW.minusHours(1), null, "SELECTED"),
                row(3L, TODAY.minusDays(1), NOW.minusDays(30), NOW.minusDays(20), null),
                row(4L, TODAY.plusDays(8), NOW.minusDays(30), NOW.minusDays(20), null),
                row(6L, null, null, null, null)
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertTrue(response.items().isEmpty());
        assertEquals(0, response.unreadCount());
    }

    /**
     * 최근 14일 안에 새로 해당돼서 확인까지 한 혜택은 읽은 알림으로 남는다.
     */
    @Test
    void shouldKeepRecentlySeenNewBenefitAsRead() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(8L, null, NOW.minusDays(3), NOW.minusDays(2), null),
                row(7L, null, NOW.minusHours(2), null, null)
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(2, response.items().size());
        assertEquals(7L, response.items().get(0).benefitId());
        assertFalse(response.items().get(0).read());
        assertEquals(8L, response.items().get(1).benefitId());
        assertTrue(response.items().get(1).read());
        assertEquals(1, response.unreadCount());
    }

    /**
     * 첫 판정 때(1시간 안) 해당된 혜택은 신규로 보지 않는다. 마감 임박이면 마감 알림만 보여 준다.
     */
    @Test
    void shouldNotTreatFirstJudgmentBatchAsNew() {
        LocalDateTime firstBatch = NOW.minusDays(1);
        when(repository.findFirstEligibleAt(USER_ID)).thenReturn(firstBatch);
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(1L, null, firstBatch, null, null),
                row(2L, null, firstBatch.plusMinutes(30), null, null),
                row(3L, TODAY.plusDays(4), firstBatch, null, null),
                row(4L, null, firstBatch.plusHours(5), null, null)
        ));

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(2, response.items().size());
        assertEquals(1, response.popup().newEligibleCount());
        assertEquals(1, response.popup().closingSoonCount());
        assertEquals("NEW_ELIGIBLE-4", response.items().get(0).id());
        assertEquals("CLOSING_SOON-3", response.items().get(1).id());
    }

    /**
     * 판정 기록이 없으면 알림도 없다.
     */
    @Test
    void shouldReturnEmptyWhenNoJudgment() {
        when(repository.findFirstEligibleAt(USER_ID)).thenReturn(null);
        when(repository.findCandidates(USER_ID)).thenReturn(List.of());

        NotificationResponse response = service.getNotifications(USER_ID);

        assertEquals(0, response.unreadCount());
        assertTrue(response.items().isEmpty());
    }

    /**
     * 마감 일수는 오늘 0일부터 7일까지만 계산한다.
     */
    @Test
    void shouldCalculateClosingDDay() {
        assertEquals(0, NotificationService.closingDDay(TODAY, TODAY));
        assertEquals(7, NotificationService.closingDDay(TODAY.plusDays(7), TODAY));
        assertNull(NotificationService.closingDDay(TODAY.plusDays(8), TODAY));
        assertNull(NotificationService.closingDDay(TODAY.minusDays(1), TODAY));
        assertNull(NotificationService.closingDDay(null, TODAY));
    }

    /**
     * 혜택 ID를 주면 그 혜택만, 잘못된 ID는 빼고 읽음 처리한다.
     */
    @Test
    void shouldMarkGivenBenefitsAsRead() {
        when(repository.markRead(anyLong(), any(), any())).thenReturn(2);

        int updated = service.markRead(USER_ID, java.util.Arrays.asList(7L, null, -1L, 9L, 7L));

        assertEquals(2, updated);
        verify(repository).markRead(eq(USER_ID), argThat((Collection<Long> ids) ->
                ids.size() == 2 && ids.containsAll(List.of(7L, 9L))), eq(NOW)); // seen_at은 UTC
        verify(repository, never()).findCandidates(anyLong());
    }

    /**
     * 혜택 ID가 없으면 읽지 않은 알림 전체를 읽음 처리한다.
     */
    @Test
    void shouldMarkAllUnreadWhenNoIdsGiven() {
        when(repository.findCandidates(USER_ID)).thenReturn(List.of(
                row(7L, null, NOW.minusHours(1), null, null),
                row(8L, null, NOW.minusDays(3), NOW.minusDays(2), null)
        ));
        when(repository.markRead(anyLong(), any(), any())).thenReturn(1);

        assertEquals(1, service.markRead(USER_ID, null));

        verify(repository).markRead(eq(USER_ID), argThat((Collection<Long> ids) ->
                ids.size() == 1 && ids.contains(7L)), eq(NOW));
    }
}
