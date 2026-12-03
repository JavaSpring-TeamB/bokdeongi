package com.bokdeongi.backend.benefit.recommend;

import java.util.List;

/**
 * 로그인 사용자의 맞춤 혜택 해시태그별 집계 응답.
 *
 * 해당 및 조건부 혜택만 집계하며,
 * 자격 재판정 진행 여부를 함께 반환한다.
 */
public record RecommendHashtagResponse(
        boolean updating,
        List<HashtagCount> tags
) {

    /**
     * 해시태그별 해당 및 조건부 혜택 건수.
     */
    public record HashtagCount(
            String name,
            long eligibleCount,
            long conditionalCount,
            long totalCount
    ) {
        public HashtagCount(
                String name,
                long eligibleCount,
                long conditionalCount
        ) {
            this(
                    name,
                    eligibleCount,
                    conditionalCount,
                    eligibleCount + conditionalCount
            );
        }
    }
}