package com.bokdeongi.backend.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bokdeongi.backend.eligibility.store.JsonText;
import com.bokdeongi.backend.sync.AmountLabelPlanner.AmountTarget;
import com.bokdeongi.backend.sync.AmountLabelPlanner.Plan;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AmountLabelPlannerTest {

    private static final AmountLabelCatalog CATALOG = AmountLabelCatalog.parse("""
            service_id,labeled_on,payment_type,payment_amount,annual_payment_count,eligibility_covers_payment_conditions,source_quote,memo
            A1,2026-05-08,FIXED,300000,3,true,월 30만 원씩 최대 3개월,
            """);

    /** 2026-05-08 09:00 한국 시각 = UTC 00:00 */
    private static final LocalDateTime LABELED_UTC = LocalDateTime.of(2026, 5, 8, 0, 0);
    private static final List<String> SOURCES = List.of("지원내용\n- 구직활동 지원금 월 30만 원씩  최대 3개월 지급");

    private static AmountTarget target(String serviceId, LocalDateTime modified, List<String> sources, String current) {
        return new AmountTarget(1, serviceId, modified, sources, current);
    }

    @Test
    void 원문이_그대로고_근거가_있으면_넣는다() {
        Plan p = AmountLabelPlanner.plan(List.of(target("A1", LABELED_UTC, SOURCES, null)), CATALOG);
        assertEquals(1, p.apply().size());
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) JsonText.parse(p.apply().get(0).detailJson());
        assertEquals("FIXED", m.get("paymentType"));
        assertEquals(Boolean.TRUE, m.get("verified"));
        assertEquals("300000", m.get("paymentAmount"));
        assertEquals("3", m.get("annualPaymentCount"));
        assertEquals("월 30만 원씩 최대 3개월", m.get("sourceQuote"));
        assertEquals(Boolean.TRUE, m.get("eligibilityCoversPaymentConditions"));
        assertEquals("MANUAL", m.get("source"));
    }

    @Test
    void 이미_같은_값이면_다시_쓰지_않는다_키_순서가_달라도() {
        String reordered = "{\"verified\": true, \"paymentType\": \"FIXED\", \"source\": \"MANUAL\", "
                + "\"labeledOn\": \"2026-05-08\", \"paymentAmount\": 300000, \"annualPaymentCount\": 3, "
                + "\"sourceQuote\": \"월 30만 원씩 최대 3개월\", \"eligibilityCoversPaymentConditions\": true}";
        Plan p = AmountLabelPlanner.plan(List.of(target("A1", LABELED_UTC, SOURCES, reordered)), CATALOG);
        assertTrue(p.apply().isEmpty());
        assertTrue(p.clear().isEmpty());
    }

    @Test
    void 원문이_바뀌면_넣지_않고_예전_값을_비운다() {
        String old = AmountLabelPlanner.detailJson(CATALOG.labels().get("A1"));
        Plan p = AmountLabelPlanner.plan(
                List.of(target("A1", LABELED_UTC.plusDays(1), SOURCES, old)), CATALOG);
        assertTrue(p.apply().isEmpty());
        assertEquals(List.of(1L), p.clear());
        assertEquals(List.of("A1"), p.stale());
    }

    @Test
    void 근거_문구가_원문에_없으면_넣지_않는다() {
        Plan p = AmountLabelPlanner.plan(
                List.of(target("A1", LABELED_UTC, List.of("월 20만 원씩 최대 6개월"), null)), CATALOG);
        assertTrue(p.apply().isEmpty());
        assertEquals(List.of("A1"), p.quoteMissing());
    }

    @Test
    void 검수에서_빠진_공고는_우리가_넣은_값만_비운다() {
        String ours = AmountLabelPlanner.detailJson(CATALOG.labels().get("A1"));
        String others = "{\"paymentType\":\"FIXED\",\"verified\":true,\"paymentAmount\":1}";
        Plan p = AmountLabelPlanner.plan(List.of(
                new AmountTarget(7, "Z9", LABELED_UTC, SOURCES, ours),
                new AmountTarget(8, "Z8", LABELED_UTC, SOURCES, others)), CATALOG);
        assertEquals(List.of(7L), p.clear());
    }

    @Test
    void 내용_비교() {
        assertTrue(AmountLabelPlanner.sameJson("{\"a\":1,\"b\":true}", "{\"b\": true, \"a\": 1}"));
        assertFalse(AmountLabelPlanner.sameJson("{\"a\":1}", "{\"a\":2}"));
        assertFalse(AmountLabelPlanner.sameJson("{\"a\":1}", null));
        assertFalse(AmountLabelPlanner.ours("{\"source\":\"LLM\"}"));
        assertFalse(AmountLabelPlanner.ours("깨진 글"));
    }
}
