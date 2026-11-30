package com.bokdeongi.backend.sync;

import com.bokdeongi.backend.eligibility.label.CsvText;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 사람이 검수한 지급 금액 (HOME-01 예상 수령액). 금액 추출기(DATA-05)의 '최대 금액'은 한도인지 실제 지급액인지
 * 자동으로 가릴 수 없어서, 실제로 받는 정액·횟수는 검수한 공고에만 넣는다. DB·Spring에 의존하지 않는다.
 *
 * <p>파일 칸: service_id, labeled_on(원문 수정일의 한국 날짜), payment_type(FIXED), payment_amount(회당 원),
 * annual_payment_count(연 지급 횟수), eligibility_covers_payment_conditions(판정 규칙이 지급 조건을 모두 담으면 true),
 * source_quote(원문 그대로), memo
 */
public final class AmountLabelCatalog {

    public static final String RESOURCE = "eligibility/amount-labels.csv";
    /** 지금 계산하는 지급 방식. 정액만 (HomeAmountRuleResolver) */
    static final Set<String> PAYMENT_TYPES = Set.of("FIXED");

    /**
     * @param paymentAmount     회당 지급액(원)
     * @param annualPaymentCount 1년에 받는 횟수
     * @param coversConditions  자격 판정 규칙에 실제 지급 조건이 모두 들어 있는지 (검수로 확인했을 때만 true)
     */
    public record AmountLabel(String serviceId, LocalDate labeledOn, String paymentType, long paymentAmount,
                              int annualPaymentCount, boolean coversConditions, String sourceQuote) {
    }

    private static final AmountLabelCatalog EMPTY = new AmountLabelCatalog(Map.of());
    private static volatile AmountLabelCatalog standard;

    private final Map<String, AmountLabel> labels;

    private AmountLabelCatalog(Map<String, AmountLabel> labels) {
        this.labels = Collections.unmodifiableMap(labels);
    }

    /** 앱에 들어 있는 금액 검수 파일. 없으면 빈 목록 */
    public static AmountLabelCatalog standard() {
        AmountLabelCatalog c = standard;
        if (c == null) {
            synchronized (AmountLabelCatalog.class) {
                c = standard;
                if (c == null) {
                    c = load();
                    standard = c;
                }
            }
        }
        return c;
    }

    static AmountLabelCatalog load() {
        try (InputStream in = AmountLabelCatalog.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return EMPTY;
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 형식이 틀린 줄이 있으면 IllegalArgumentException (잘못된 금액이 화면에 나가지 않게 테스트에서 막는다) */
    public static AmountLabelCatalog parse(String csv) {
        Map<String, AmountLabel> out = new LinkedHashMap<>();
        int line = 1;
        for (Map<String, String> row : CsvText.parse(csv)) {
            line++;
            String id = get(row, "service_id");
            if (id.isEmpty()) {
                continue;
            }
            try {
                String type = get(row, "payment_type");
                if (!PAYMENT_TYPES.contains(type)) {
                    throw new IllegalArgumentException("payment_type은 FIXED만: " + type);
                }
                long amount = Long.parseLong(get(row, "payment_amount"));
                int count = Integer.parseInt(get(row, "annual_payment_count"));
                if (amount <= 0 || count < 1 || count > 366) {
                    throw new IllegalArgumentException("금액은 1원 이상, 연 횟수는 1~366: " + amount + " × " + count);
                }
                String covers = get(row, "eligibility_covers_payment_conditions").toLowerCase();
                if (!covers.equals("true") && !covers.equals("false")) {
                    throw new IllegalArgumentException("eligibility_covers_payment_conditions는 true/false: " + covers);
                }
                String quote = get(row, "source_quote");
                if (quote.isEmpty()) {
                    throw new IllegalArgumentException("source_quote가 비어 있음");
                }
                AmountLabel label = new AmountLabel(id, LocalDate.parse(get(row, "labeled_on")), type, amount, count,
                        covers.equals("true"), quote);
                if (out.putIfAbsent(id, label) != null) {
                    throw new IllegalArgumentException("같은 서비스가 두 번 나옴");
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(RESOURCE + " " + line + "줄(" + id + "): " + e.getMessage(), e);
            }
        }
        return new AmountLabelCatalog(out);
    }

    private static String get(Map<String, String> row, String key) {
        String v = row.get(key);
        return v == null ? "" : v.strip();
    }

    public Map<String, AmountLabel> labels() {
        return labels;
    }
}
