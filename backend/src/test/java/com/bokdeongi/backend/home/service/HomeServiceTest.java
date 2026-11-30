package com.bokdeongi.backend.home.service;

import com.bokdeongi.backend.benefit.recommend.RecommendResponse;
import com.bokdeongi.backend.benefit.recommend.RecommendService;
import com.bokdeongi.backend.home.dto.response.HomeSummaryResponse;
import com.bokdeongi.backend.home.repository.HomeQueryRepository;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibilityCountRow;
import com.bokdeongi.backend.profile.dto.response.ProfileResponse;
import com.bokdeongi.backend.profile.service.ProfileService;
import com.bokdeongi.backend.home.repository.HomeExclusionRepository;
import com.bokdeongi.backend.home.repository.HomeQueryRepository.EligibleBenefitRow;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HomeServiceTest {

    private static final long USER_ID = 1L;

    private static final LocalDateTime UPDATED_AT =
            LocalDateTime.of(2026, 11, 23, 5, 50, 39);

    @Mock
    private HomeQueryRepository homeQueryRepository;

    @Mock
    private ProfileService profileService;

    @Mock
    private RecommendService recommendService;

    @Mock
    private HomeExclusionRepository homeExclusionRepository;

    private HomeService homeService;

    @BeforeEach
    void setUp() {
        homeService = new HomeService(
                homeQueryRepository,
                profileService,
                recommendService,
                new HomeAmountService(
                        homeExclusionRepository,
                        new HomeExclusionResolver(),
                        new HomeAmountRuleResolver()
                )
        );

        when(homeQueryRepository.findApplications(USER_ID))
                .thenReturn(List.of());
    }

    @Test
    void 프로필_미완성인_경우_통계는_0이고_갱신시각은_반환한다() {

        mockProfile(false);

        when(homeQueryRepository.findBenefitDataUpdatedAt())
                .thenReturn(UPDATED_AT);

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.profileCompleted()).isFalse();
        assertThat(response.eligibilityUpdating()).isFalse();

        assertZeroCounts(response);

        assertThat(response.benefitDataUpdatedAt())
                .isEqualTo(UPDATED_AT.atOffset(ZoneOffset.UTC));

        assertThat(response.benefitDataUpdatedAt().getOffset())
                .isEqualTo(ZoneOffset.UTC);

        verify(homeQueryRepository, never())
                .findEligibilityCounts(USER_ID);

        verify(homeQueryRepository, never())
                .findEligibleBenefits(USER_ID);

        verifyNoInteractions(recommendService);

        assertThat(response.amountSummary().conditionalAmount())
                .isNull();

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isZero();
    }

    @Test
    void 판정이_완료된_경우_실제_통계와_갱신시각을_반환한다() {

        mockProfile(true);
        mockRecommendation(false);

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of());

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        when(homeQueryRepository.findBenefitDataUpdatedAt())
                .thenReturn(UPDATED_AT);

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.profileCompleted()).isTrue();
        assertThat(response.eligibilityUpdating()).isFalse();

        assertThat(response.totalCount()).isEqualTo(100L);
        assertThat(response.eligibleCount()).isEqualTo(20L);
        assertThat(response.conditionalCount()).isEqualTo(30L);
        assertThat(response.ineligibleCount()).isEqualTo(50L);

        assertThat(response.totalCount()).isEqualTo(
                response.eligibleCount()
                        + response.conditionalCount()
                        + response.ineligibleCount()
        );

        assertThat(response.benefitDataUpdatedAt())
                .isEqualTo(UPDATED_AT.atOffset(ZoneOffset.UTC));

        assertThat(response.benefitDataUpdatedAt().getOffset())
                .isEqualTo(ZoneOffset.UTC);

        verify(homeQueryRepository)
                .findEligibilityCounts(USER_ID);

        assertThat(response.amountSummary().conditionalAmount())
                .isNull();

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isZero();
    }

    @Test
    void 재판정_중에는_통계를_조회하지_않고_0을_반환한다() {

        mockProfile(true);
        mockRecommendation(true);

        when(homeQueryRepository.findBenefitDataUpdatedAt())
                .thenReturn(UPDATED_AT);

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.profileCompleted()).isTrue();
        assertThat(response.eligibilityUpdating()).isTrue();

        assertZeroCounts(response);

        assertThat(response.recommendations()).isEmpty();
        assertThat(response.nearMissBenefits()).isEmpty();

        assertThat(response.benefitDataUpdatedAt())
                .isEqualTo(UPDATED_AT.atOffset(ZoneOffset.UTC));

        assertThat(response.benefitDataUpdatedAt().getOffset())
                .isEqualTo(ZoneOffset.UTC);

        verify(homeQueryRepository, never())
                .findEligibleBenefits(USER_ID);

        assertThat(response.amountSummary().annualizedAmount())
                .isNull();

        assertThat(response.closingSoon()).isEmpty();

        assertThat(response.amountSummary().conditionalAmount())
                .isNull();

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isZero();

        verify(homeQueryRepository, never())
                .findEligibilityCounts(USER_ID);

        verifyNoInteractions(homeExclusionRepository);
    }

    @Test
    void 정상_동기화_이력이_없으면_갱신시각은_null이다() {

        mockProfile(true);
        mockRecommendation(false);

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of());

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        when(homeQueryRepository.findBenefitDataUpdatedAt())
                .thenReturn(null);

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.benefitDataUpdatedAt()).isNull();

        assertThat(response.totalCount()).isEqualTo(100L);
        assertThat(response.eligibleCount()).isEqualTo(20L);
        assertThat(response.conditionalCount()).isEqualTo(30L);
        assertThat(response.ineligibleCount()).isEqualTo(50L);
    }

    // 프로필 작성 상태 설정
    private void mockProfile(boolean completed) {

        ProfileResponse profile = mock(ProfileResponse.class);

        when(profile.profileCompleted())
                .thenReturn(completed);

        when(profile.profileStep())
                .thenReturn((short) (completed ? 4 : 1));

        when(profileService.getProfile(USER_ID))
                .thenReturn(profile);
    }

    // 추천 응답 및 재판정 상태 설정
    private void mockRecommendation(boolean updating) {

        RecommendResponse response = new RecommendResponse(
                "ELIGIBLE",
                "RECOMMENDED",
                0,
                5,
                20L,
                4,
                Map.of(
                        "ELIGIBLE", 20L,
                        "CONDITIONAL", 30L,
                        "NEAR_MISS", 10L
                ),
                updating,
                new RecommendResponse.Filters(
                        List.of(),
                        List.of()
                ),
                List.of()
        );

        when(recommendService.recommended(
                USER_ID,
                "ELIGIBLE",
                null,
                null,
                "RECOMMENDED",
                0,
                5
        )).thenReturn(response);
    }

    // 모든 판정 통계가 0인지 검증
    private void assertZeroCounts(HomeSummaryResponse response) {

        assertThat(response.totalCount()).isZero();
        assertThat(response.eligibleCount()).isZero();
        assertThat(response.conditionalCount()).isZero();
        assertThat(response.ineligibleCount()).isZero();
    }

    @Test
    void 우먼업_조건부_금액_90만원을_홈_응답에_반환한다() {

        mockProfile(true);
        mockRecommendation(false);

        var benefit = verifiedBenefit(
                1L,
                "이용권",
                300000L,
                3,
                false
        );

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of(benefit));

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.profileCompleted()).isTrue();
        assertThat(response.eligibilityUpdating()).isFalse();

        assertThat(response.amountSummary().estimatedAmount())
                .isNull();

        assertThat(response.amountSummary().maxAmount())
                .isNull();

        assertThat(response.amountSummary().conditionalAmount())
                .isEqualTo(900000L);

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isEqualTo(1);

        verify(homeQueryRepository)
                .findEligibleBenefits(USER_ID);
    }

    @Test
    void 지급_조건이_확인된_금액은_예상액으로_반환한다() {

        mockProfile(true);
        mockRecommendation(false);

        var benefit = verifiedBenefit(
                1L,
                "현금",
                100000L,
                12,
                true
        );

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of(benefit));

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.amountSummary().estimatedAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().maxAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().calculableAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().conditionalAmount())
                .isNull();

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isZero();
    }

    @Test
    void 예상_수령액과_조건부_금액을_구분하여_반환한다() {

        mockProfile(true);
        mockRecommendation(false);

        var confirmed = verifiedBenefit(
                1L,
                "현금",
                100000L,
                12,
                true
        );

        var conditional = verifiedBenefit(
                2L,
                "이용권",
                300000L,
                3,
                false
        );

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of(
                        confirmed,
                        conditional
                ));

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.amountSummary().estimatedAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().maxAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().calculableAmount())
                .isEqualTo(1200000L);

        assertThat(response.amountSummary().conditionalAmount())
                .isEqualTo(900000L);

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isEqualTo(1);
    }

    @Test
    void 동일한_조건부_혜택은_홈_응답에_한번만_합산한다() {

        mockProfile(true);
        mockRecommendation(false);

        var benefit = verifiedBenefit(
                1L,
                "이용권",
                300000L,
                3,
                false
        );

        when(homeQueryRepository.findEligibleBenefits(USER_ID))
                .thenReturn(List.of(benefit, benefit));

        when(homeQueryRepository.findEligibilityCounts(USER_ID))
                .thenReturn(
                        new EligibilityCountRow(
                                100L, 20L, 30L, 50L
                        )
                );

        HomeSummaryResponse response =
                homeService.getSummary(USER_ID);

        assertThat(response.amountSummary().conditionalAmount())
                .isEqualTo(900000L);

        assertThat(response.amountSummary().conditionalBenefitCount())
                .isEqualTo(1);
    }

    /**
     * 수동 검수 지급 규칙이 포함된 테스트용 혜택 생성
     */
    private EligibleBenefitRow verifiedBenefit(
            Long id,
            String supportType,
            Long paymentAmount,
            int annualPaymentCount,
            boolean eligibilityCoversPaymentConditions
    ) {

        String amountDetail = """
            {
                "paymentType": "FIXED",
                "verified": true,
                "paymentAmount": %d,
                "annualPaymentCount": %d,
                "sourceQuote": "검수된 지원금 지급 근거",
                "eligibilityCoversPaymentConditions": %b,
                "source": "MANUAL",
                "labeledOn": "2026-11-30"
            }
            """.formatted(
                paymentAmount,
                annualPaymentCount,
                eligibilityCoversPaymentConditions
        );

        return new EligibleBenefitRow(
                id,
                "테스트 혜택 " + id,
                null,
                null,
                null,
                null,
                "[]",
                null,
                null,
                supportType,
                amountDetail,
                "DONE",
                false,
                null
        );
    }
}