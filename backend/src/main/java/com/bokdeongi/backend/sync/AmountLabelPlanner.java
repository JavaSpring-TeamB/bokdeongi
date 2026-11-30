package com.bokdeongi.backend.sync;

import com.bokdeongi.backend.eligibility.store.JsonText;
import com.bokdeongi.backend.extraction.ExtractionValidator;
import com.bokdeongi.backend.sync.AmountLabelCatalog.AmountLabel;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 검수한 지급 금액을 어느 혜택의 benefits.amount_detail에 넣고 어느 것을 비울지 정한다. DB·Spring에 의존하지 않는다.
 *
 * <ul>
 *   <li>원문 수정일(한국 날짜)이 검수한 날과 같고, 근거 문구가 원문에 그대로 있을 때만 넣는다 (검수 라벨 D-93과 같은 기준)</li>
 *   <li>원문이 바뀌었거나 근거 문구가 사라졌거나 검수 파일에서 빠졌으면 예전 값을 비운다 (낡은 금액이 남지 않게).
 *       비우는 건 이 파일이 넣은 값("source":"MANUAL")만이다</li>
 *   <li>이미 같은 값이 들어 있으면 다시 쓰지 않는다</li>
 * </ul>
 *
 * amount_detail 형식은 HomeAmountRuleResolver(A)가 읽는 모양을 따른다.
 */
public final class AmountLabelPlanner {

    private AmountLabelPlanner() {
    }

    /**
     * DB에 있는 대상 혜택의 지금 상태.
     *
     * @param sources       근거 문구를 찾을 원문 (제목·지원 내용·대상·선정 기준 등)
     * @param currentDetail 지금 amount_detail (없으면 null)
     */
    public record AmountTarget(long id, String serviceId, LocalDateTime apiModifiedAt, List<String> sources,
                               String currentDetail) {
    }

    public record AmountApply(long id, String serviceId, String detailJson) {
    }

    /**
     * @param apply        넣을 것
     * @param clear        비울 혜택 id
     * @param stale        원문이 검수 이후 바뀌어 넣지 않은 서비스ID
     * @param quoteMissing 근거 문구가 원문에 없어 넣지 않은 서비스ID
     */
    public record Plan(List<AmountApply> apply, List<Long> clear, List<String> stale, List<String> quoteMissing) {
    }

    public static Plan plan(Collection<AmountTarget> targets, AmountLabelCatalog catalog) {
        List<AmountApply> apply = new ArrayList<>();
        List<Long> clear = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        List<String> quoteMissing = new ArrayList<>();
        for (AmountTarget t : targets) {
            AmountLabel label = catalog.labels().get(t.serviceId());
            String detail = null;
            if (label != null) {
                if (t.apiModifiedAt() == null
                        || !LabelRulePlanner.koreaDate(t.apiModifiedAt()).equals(label.labeledOn())) {
                    stale.add(t.serviceId());
                } else if (!ExtractionValidator.quoteFound(label.sourceQuote(), t.sources())) {
                    quoteMissing.add(t.serviceId());
                } else {
                    detail = detailJson(label);
                }
            }
            if (detail == null) {
                if (ours(t.currentDetail())) {
                    clear.add(t.id());
                }
            } else if (!sameJson(detail, t.currentDetail())) {
                apply.add(new AmountApply(t.id(), t.serviceId(), detail));
            }
        }
        return new Plan(apply, clear, stale, quoteMissing);
    }

    /** HomeAmountRuleResolver가 읽는 amount_detail 한 개 */
    static String detailJson(AmountLabel label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentType", label.paymentType());
        m.put("verified", true);
        m.put("paymentAmount", label.paymentAmount());
        m.put("annualPaymentCount", label.annualPaymentCount());
        m.put("sourceQuote", label.sourceQuote());
        m.put("eligibilityCoversPaymentConditions", label.coversConditions());
        m.put("source", "MANUAL");
        m.put("labeledOn", label.labeledOn().toString());
        StringBuilder sb = new StringBuilder();
        JsonText.writeObject(sb, m);
        return sb.toString();
    }

    /** 검수 파일이 넣은 값인지 (다른 곳에서 넣은 값은 건드리지 않는다) */
    static boolean ours(String detail) {
        if (detail == null) {
            return false;
        }
        try {
            return JsonText.parse(detail) instanceof Map<?, ?> m && "MANUAL".equals(m.get("source"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** MySQL JSON 칸은 키 순서·공백을 바꿔 돌려주므로 글자가 아니라 내용으로 비교한다 */
    static boolean sameJson(String a, String b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        try {
            return Objects.equals(JsonText.parse(a), JsonText.parse(b));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
