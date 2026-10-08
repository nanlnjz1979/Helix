package com.helix.quant.backtest;

import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import com.helix.quant.entitlement.PointsAccountSummary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BacktestQuoteServiceTest {
    @Test
    void calculatesInclusiveDateAndCapitalPricingFromEffectiveEntitlement() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(entitlement(Map.of(
                "basePoints", 5,
                "perDateDayPoints", 0.5,
                "perMillionCapitalPoints", 2,
                "minimumPoints", 3,
                "quoteTtlSeconds", 120)));
        when(query.getPointsAccount("usr_1")).thenReturn(new PointsAccountSummary(
                "pts_usr_1", "POINT", new BigDecimal("42"), new BigDecimal("6"), BigDecimal.ZERO));

        BacktestQuote quote = new BacktestQuoteService(query).quote("usr_1", request(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3), new BigDecimal("2000000")));

        assertThat(quote.quotedPoints()).isEqualByComparingTo("10.5");
        assertThat(quote.availablePoints()).isEqualByComparingTo("42");
        assertThat(quote.policyVersion()).isEqualTo(7);
        assertThat(quote.expiresAt()).isAfter(quote.createdAt());
    }

    @Test
    void usesMinimumAndZeroForMalformedPricingValues() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(entitlement(Map.of(
                "basePoints", "bad", "perDateDayPoints", -2, "minimumPoints", 4,
                "quoteTtlSeconds", 0)));

        BacktestQuote quote = new BacktestQuoteService(query).quote("usr_1", request(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3), new BigDecimal("100")));

        assertThat(quote.quotedPoints()).isEqualByComparingTo("4");
        assertThat(quote.expiresAt()).isEqualTo(quote.createdAt().plusSeconds(300));
    }

    @Test
    void usesTheNewlyPublishedPolicyForSubsequentQuotes() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "researcher_standard", "研究员", 8, List.of("BACKTEST_CREATE"), Map.of(), Map.of(
                "basePoints", "2.0000",
                "perDateDayPoints", "1.0000",
                "perMillionCapitalPoints", "3.0000",
                "minimumPoints", "0.0000",
                "quoteTtlSeconds", 180), List.of()));
        when(query.getPointsAccount("usr_1")).thenReturn(new PointsAccountSummary(
                "pts_usr_1", "POINT", new BigDecimal("42"), BigDecimal.ZERO, BigDecimal.ZERO));

        BacktestQuote quote = new BacktestQuoteService(query).quote("usr_1", request(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3), new BigDecimal("1000000")));

        assertThat(quote.policyVersion()).isEqualTo(8);
        assertThat(quote.quotedPoints()).isEqualByComparingTo("8.0000");
        assertThat(quote.expiresAt()).isEqualTo(quote.createdAt().plusSeconds(180));
    }

    @Test
    void rejectsAQuoteForStrategySourceWithoutRequiredCallbacks() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv_1", "st_1", "usr_1", 2, "sha256:d287bb7f9d15abdc5b6e98536263815744b6ef21c8f3c839fc434ca70d8efe99", "draft", Map.of(), null, "print(1)")));

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote("usr_1", request(
                        LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3), new BigDecimal("100000"))))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("策略源码必须提供 initialize 和 handle_data");
    }

    @Test
    void rejectsAQuoteForDeletedStrategyBeforeReadingEntitlements() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        when(catalog.findStrategyVersion("sv_deleted")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv_deleted", "st_1", "usr_1", 1, sha256(code), "published", Map.of(), null,
                code, "已删除策略", true)));

        CreateBacktestRequest originalRequest = request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3),
                new BigDecimal("100000"));
        CreateBacktestRequest deletedRequest = new CreateBacktestRequest("sv_deleted", originalRequest.parameters(),
                originalRequest.dataset(), originalRequest.dateRange(), originalRequest.initialCapital(),
                originalRequest.benchmark(), null, null);

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote("usr_1", deletedRequest))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("已删除");
        verifyNoInteractions(query);
    }

    private static EntitlementSummary entitlement(Map<String, Object> pricing) {
        return new EntitlementSummary("researcher_standard", "研究员", 7,
                List.of("BACKTEST_CREATE"), Map.of(), pricing, List.of());
    }

    private static CreateBacktestRequest request(LocalDate start, LocalDate end, BigDecimal capital) {
        return new CreateBacktestRequest("sv_1", Map.of(),
                new CreateBacktestRequest.Dataset("data", "v1", "sha256:data", "前复权"),
                new CreateBacktestRequest.DateRange(start, end), capital, "000300.SH", null, null);
    }

    private static String sha256(String value) {
        try {
            return "sha256:" + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
