package com.bokdeongi.backend.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bokdeongi.backend.sync.AmountLabelCatalog.AmountLabel;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AmountLabelCatalogTest {

    private static final String HEADER = "service_id,labeled_on,payment_type,payment_amount,annual_payment_count,"
            + "eligibility_covers_payment_conditions,source_quote,memo\n";

    @Test
    void 검수_줄을_읽는다() {
        AmountLabelCatalog c = AmountLabelCatalog.parse(HEADER
                + "A1,2026-05-08,FIXED,300000,3,true,\"월 30만 원, 최대 3개월\",구직활동 조건은 판정 규칙에 있음\n"
                + "B2,2026-07-01,FIXED,2000000,1,FALSE,200만 원 이용권,\n");
        AmountLabel a = c.labels().get("A1");
        assertEquals(LocalDate.of(2026, 5, 8), a.labeledOn());
        assertEquals(300000, a.paymentAmount());
        assertEquals(3, a.annualPaymentCount());
        assertTrue(a.coversConditions());
        assertEquals("월 30만 원, 최대 3개월", a.sourceQuote());
        assertFalse(c.labels().get("B2").coversConditions());
    }

    @Test
    void 틀린_줄은_막는다() {
        assertThrows(IllegalArgumentException.class,
                () -> AmountLabelCatalog.parse(HEADER + "A1,2026-05-08,RANGE,300000,3,true,근거,\n"));
        assertThrows(IllegalArgumentException.class,
                () -> AmountLabelCatalog.parse(HEADER + "A1,2026-05-08,FIXED,0,3,true,근거,\n"));
        assertThrows(IllegalArgumentException.class,
                () -> AmountLabelCatalog.parse(HEADER + "A1,2026-05-08,FIXED,300000,0,true,근거,\n"));
        assertThrows(IllegalArgumentException.class,
                () -> AmountLabelCatalog.parse(HEADER + "A1,2026-05-08,FIXED,300000,3,yes,근거,\n"));
        assertThrows(IllegalArgumentException.class,
                () -> AmountLabelCatalog.parse(HEADER + "A1,2026-05-08,FIXED,300000,3,true,,\n"));
        assertThrows(IllegalArgumentException.class, () -> AmountLabelCatalog.parse(HEADER
                + "A1,2026-05-08,FIXED,300000,3,true,근거,\nA1,2026-05-08,FIXED,100000,1,true,근거,\n"));
    }

    @Test
    void 앱에_든_파일도_형식이_맞다() {
        assertNotNull(AmountLabelCatalog.load());
    }
}
