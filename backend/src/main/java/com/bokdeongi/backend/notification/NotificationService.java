package com.bokdeongi.backend.notification;

import com.bokdeongi.backend.notification.NotificationRepository.CandidateRow;
import com.bokdeongi.backend.notification.NotificationResponse.Item;
import com.bokdeongi.backend.notification.NotificationResponse.Popup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * NOTI-01, NOTI-02 신청 가능 혜택 알림 서비스.
 *
 * 알림은 규칙 엔진 판정이 '해당'인 혜택만 만든다. 조건부·아깝게 탈락은 넣지 않는다.
 * LLM은 쓰지 않는다.
 *
 * '신규'는 첫 판정 이후에 새로 해당된 혜택만 뜻한다. 첫 판정(가입 직후) 때 해당된 혜택은
 * 맞춤 혜택 추천 화면에서 이미 보여 주므로 신규 알림으로 쏟아내지 않는다
 * 프로필 등록 완료 후 첫 해당 여부를 판정 결과에서 읽는다.
 * 분류 정보가 없는 기존 판정은 첫 해당 시각 + 1시간 기준을 적용한다.
 *
 * 한 혜택은 알림 하나로만 보여 준다.
 * 1. 아직 확인하지 않은 신규 해당 → NEW_ELIGIBLE (마감이 7일 이내면 dDay도 채운다)
 * 2. 확인했지만 7일 이내 마감 → CLOSING_SOON (마감 7일 전 이후에 확인했으면 읽음)
 * 3. 최근 14일 안에 새로 해당돼서 확인까지 한 것 → NEW_ELIGIBLE 읽음 (알림창 기록용)
 * 이미 제출했거나 결과가 나온 혜택은 알리지 않는다.
 *
 * 시각 기준 (D-72): DB 시각(first_eligible_at, seen_at)은 UTC다. DB에 쓰거나 DB 시각과 비교하는 시각은 UTC로,
 * 날짜 계산(D-day, 마감 7일 전 시작)만 한국 날짜로 한다. 응답의 occurredAt은 한국 시각(+09:00)으로 내려준다.
 */
@Service
public class NotificationService {

    static final int CLOSING_SOON_DAYS = 7;
    static final int RECENT_DAYS = 14;
    static final int MAX_ITEMS = 30;
    static final int MAX_READ_IDS = 100;
    static final int FIRST_BATCH_HOURS = 1;

    private static final Set<String> APPLIED_STATUSES = Set.of("SUBMITTED", "SELECTED", "REJECTED");

    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * 알림 목록과 팝업 건수를 조회한다.
     */
    public NotificationResponse getNotifications(long userId) {
        List<Item> items = buildItems(userId);

        int unreadCount = (int) items.stream().filter(item -> !item.read()).count();
        int newEligibleCount = countUnread(items, NotificationType.NEW_ELIGIBLE);
        int closingSoonCount = countUnread(items, NotificationType.CLOSING_SOON);

        return new NotificationResponse(
                unreadCount,
                new Popup(newEligibleCount, closingSoonCount),
                items.stream().limit(MAX_ITEMS).toList()
        );
    }

    /**
     * 알림을 읽음 처리한다.
     *
     * @param benefitIds 읽음 처리할 혜택 ID. null이거나 비어 있으면 읽지 않은 알림 전체
     * @return 갱신된 행 수
     */
    @Transactional
    public int markRead(long userId, List<Long> benefitIds) {
        Set<Long> targets = new LinkedHashSet<>();

        if (benefitIds == null || benefitIds.isEmpty()) {
            buildItems(userId).stream()
                    .filter(item -> !item.read())
                    .map(Item::benefitId)
                    .forEach(targets::add);
        } else {
            benefitIds.stream()
                    .filter(Objects::nonNull)
                    .filter(id -> id > 0)
                    .limit(MAX_READ_IDS)
                    .forEach(targets::add);
        }

        return repository.markRead(userId, targets, nowUtc());
    }

    private List<Item> buildItems(long userId) {
        LocalDate today = LocalDate.now(clock); // 한국 날짜 (HomeClockConfig)
        LocalDateTime recentFrom = nowUtc().minusDays(RECENT_DAYS);

        List<Item> items = new ArrayList<>();
        Set<Long> handled = new HashSet<>();

        List<CandidateRow> rows = repository.findCandidates(userId);
        LocalDateTime firstEligibleAt = rows.stream().anyMatch(row -> row.newEligibleNotification() == null)
                ? repository.findFirstEligibleAt(userId) : null;
        LocalDateTime newAfter = firstEligibleAt == null ? null : firstEligibleAt.plusHours(FIRST_BATCH_HOURS);
        // user_benefits가 여러 줄이면 하나라도 제출·결과 상태인 혜택은 뺀다
        Set<Long> applied = new HashSet<>();
        rows.stream().filter(row -> isApplied(row.appStatus())).forEach(row -> applied.add(row.benefitId()));

        for (CandidateRow row : rows) {
            // 혜택 하나에 알림 하나
            if (applied.contains(row.benefitId()) || !handled.add(row.benefitId())) {
                continue;
            }

            Integer dDay = closingDDay(row.applyEnd(), today);
            boolean fresh = row.newEligibleNotification() == null
                    ? isFresh(row.firstEligibleAt(), newAfter)
                    : row.newEligibleNotification() && row.firstEligibleAt() != null;

            if (fresh && row.seenAt() == null) {
                items.add(item(NotificationType.NEW_ELIGIBLE, row, dDay, false, row.firstEligibleAt()));
            } else if (dDay != null) {
                items.add(item(NotificationType.CLOSING_SOON, row, dDay, closingRead(row), null));
            } else if (fresh && !row.firstEligibleAt().isBefore(recentFrom)) {
                items.add(item(NotificationType.NEW_ELIGIBLE, row, null, true, row.firstEligibleAt()));
            }
        }

        items.sort(ORDER);
        return items;
    }

    /** 읽지 않은 것 먼저 → 신규 해당 먼저 → 신규는 최근 순, 마감은 가까운 순 */
    private static final Comparator<Item> ORDER = Comparator
            .comparing(Item::read)
            .thenComparing(item -> item.type() != NotificationType.NEW_ELIGIBLE)
            .thenComparing(Item::occurredAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Item::dDay, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Item::benefitId);

    private Item item(NotificationType type, CandidateRow row, Integer dDay,
                      boolean read, LocalDateTime occurredAtUtc) {
        return new Item(
                type.name() + "-" + row.benefitId(),
                type,
                row.benefitId(),
                row.title(),
                row.applyEnd(),
                dDay,
                read,
                toKorea(occurredAtUtc)
        );
    }

    /** 첫 판정분이 아니고 그 뒤에 새로 해당됐는지 */
    static boolean isFresh(LocalDateTime firstEligibleAt, LocalDateTime newAfter) {
        return firstEligibleAt != null && newAfter != null && firstEligibleAt.isAfter(newAfter);
    }

    /** 오늘부터 7일 이내 마감이면 남은 일수, 아니면 null */
    static Integer closingDDay(LocalDate applyEnd, LocalDate today) {
        if (applyEnd == null || applyEnd.isBefore(today) || applyEnd.isAfter(today.plusDays(CLOSING_SOON_DAYS))) {
            return null;
        }
        return (int) ChronoUnit.DAYS.between(today, applyEnd);
    }

    /** 마감 7일 전(한국 날짜 0시) 이후에 확인했으면 마감 임박 알림을 읽은 것으로 본다. seen_at은 UTC */
    private boolean closingRead(CandidateRow row) {
        LocalDateTime windowStartUtc = row.applyEnd().minusDays(CLOSING_SOON_DAYS)
                .atStartOfDay(clock.getZone())
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        return row.seenAt() != null && !row.seenAt().isBefore(windowStartUtc);
    }

    /** DB에 쓰거나 DB 시각과 비교할 지금 시각 (UTC, DATETIME(6) 정밀도) */
    private LocalDateTime nowUtc() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    /** DB의 UTC 시각을 한국 시각으로 */
    private OffsetDateTime toKorea(LocalDateTime utc) {
        return utc == null ? null : utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(clock.getZone()).toOffsetDateTime();
    }

    private static boolean isApplied(String appStatus) {
        return appStatus != null && APPLIED_STATUSES.contains(appStatus);
    }

    private static int countUnread(List<Item> items, NotificationType type) {
        return (int) items.stream().filter(item -> !item.read() && item.type() == type).count();
    }
}
