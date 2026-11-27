package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.EntitlementQuotaExceededException;
import com.helix.quant.entitlement.PointsAccountSummary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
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
    void rejectsQuoteBeforePricingWhenQuotaIsExhausted() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestQuotaService quota = mock(BacktestQuotaService.class);
        doThrow(new EntitlementQuotaExceededException("maxDailyBacktests", 20, 20))
                .when(quota).requireAvailable("usr_1");

        assertThatThrownBy(() -> new BacktestQuoteService(query, quota).quote(
                "usr_1", request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3),
                        new BigDecimal("100000"))))
                .isInstanceOf(EntitlementQuotaExceededException.class)
                .hasMessageContaining("今日回测次数已达上限");

        verifyNoInteractions(query);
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
    void acceptsScriptOnlyStrategyWhenEntryPointIsScript() {
        // 入口感知校验：纯 main(runtime) 脚本策略不应被回调式入口的校验误拒。
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(entitlement(Map.of("basePoints", 1)));
        when(query.getPointsAccount("usr_1")).thenReturn(new PointsAccountSummary(
                "pts_usr_1", "POINT", new BigDecimal("42"), BigDecimal.ZERO, BigDecimal.ZERO));
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = "def main(runtime):\n    return None\n";
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        DatasetFixture dataset = dataset("cn-etf-daily", "CN_A_ETF", true);
        when(catalog.findDatasetVersion("cn-etf-daily", "v1"))
                .thenReturn(Optional.of(dataset.record()));
        CreateBacktestRequest base = request(dataset, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3));
        CreateBacktestRequest scriptRequest = new CreateBacktestRequest("sv_1", Map.of(), List.of("510050"),
                base.dataset(), base.dateRange(), base.initialCapital(), null,
                null, null, "qwesdk_script", "none");

        BacktestQuote quote = new BacktestQuoteService(query, catalog).quote("usr_1", scriptRequest);

        assertThat(quote).isNotNull();
        assertThat(quote.quotedPoints()).isPositive();
    }

    @Test
    void rejectsScriptEntryWhenSourceOnlyHasCallbacks() {
        // 沿用旧别名时也必须按脚本入口校验，防止入口形态与源码不一致。
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        CreateBacktestRequest base = request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3),
                new BigDecimal("100000"));
        CreateBacktestRequest legacyScriptRequest = new CreateBacktestRequest("sv_1", Map.of(),
                base.symbols(), base.dataset(), base.dateRange(), base.initialCapital(), base.benchmark(),
                null, null, "qwesdk_script_v1");

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote("usr_1", legacyScriptRequest))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("脚本策略源码必须提供 main(runtime)");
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

    @Test
    void rejectsAQuoteForAnotherUsersDraftBeforeReadingEntitlements() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv_1", "st_1", "usr_other", 1, sha256(code), "draft", Map.of(), null,
                code, "他人草稿")));

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote(
                "usr_1", request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3),
                        new BigDecimal("100000"))))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("策略版本只能回测自己创建的草稿");
        verifyNoInteractions(query);
    }

    @Test
    void rejectsCatalogOnlyDatasetBeforeReadingEntitlements() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = strategyCodeWithPool("510050");
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        DatasetFixture dataset = dataset("cn-index-daily", "CN_A_SHARE", false);
        when(catalog.findDatasetVersion("cn-index-daily", "v1"))
                .thenReturn(Optional.of(dataset.record()));

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote(
                "usr_1", request(dataset, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3))))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("catalogOnly");
        verifyNoInteractions(query);
    }

    @Test
    void rejectsQuoteWhenManifestHashDoesNotMatchCatalog() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = strategyCodeWithPool("510050");
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        DatasetFixture dataset = dataset("cn-etf-daily", "CN_A_ETF", true);
        when(catalog.findDatasetVersion("cn-etf-daily", "v1"))
                .thenReturn(Optional.of(dataset.record()));
        CreateBacktestRequest stale = request(dataset, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3),
                "sha256:stale");

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote("usr_1", stale))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("manifestHash");
        verifyNoInteractions(query);
    }

    @Test
    void rejectsQuoteOutsideDatasetCoverageBeforeReadingEntitlements() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = strategyCodeWithPool("510050");
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        DatasetFixture dataset = dataset("cn-etf-daily", "CN_A_ETF", true);
        when(catalog.findDatasetVersion("cn-etf-daily", "v1"))
                .thenReturn(Optional.of(dataset.record()));

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote(
                "usr_1", request(dataset, LocalDate.of(2023, 12, 29), LocalDate.of(2024, 1, 3))))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("覆盖范围");
        verifyNoInteractions(query);
    }

    @Test
    void rejectsEtfStrategyAgainstStockDailyDataset() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        String code = strategyCodeWithPool("159915", "510050");
        when(catalog.findStrategyVersion("sv_1")).thenReturn(Optional.of(strategy(code)));
        DatasetFixture dataset = dataset("cn-stock-daily", "CN_A_SHARE", true);
        when(catalog.findDatasetVersion("cn-stock-daily", "v1"))
                .thenReturn(Optional.of(dataset.record()));

        assertThatThrownBy(() -> new BacktestQuoteService(query, catalog).quote(
                "usr_1", request(dataset, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 3))))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("CN_A_ETF")
                .hasMessageContaining("CN_A_SHARE");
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

    private static CreateBacktestRequest request(DatasetFixture dataset, LocalDate start, LocalDate end) {
        return request(dataset, start, end, dataset.hash());
    }

    private static CreateBacktestRequest request(DatasetFixture dataset, LocalDate start, LocalDate end,
                                                 String manifestHash) {
        return new CreateBacktestRequest("sv_1", Map.of(), List.of(),
                new CreateBacktestRequest.Dataset(dataset.id(), dataset.version(), manifestHash, "hfq"),
                new CreateBacktestRequest.DateRange(start, end), new BigDecimal("100000"),
                "000300.SH", null, null, "qwesdk_callback_v1", "none");
    }

    private static StrategyVersionRecord strategy(String code) {
        return new StrategyVersionRecord("sv_1", "st_1", "usr_1", 1, sha256(code), "published",
                Map.of(), null, code, "fixture");
    }

    private static String strategyCodeWithPool(String... symbols) {
        String pool = java.util.Arrays.stream(symbols)
                .map(symbol -> "\"" + symbol + "\"")
                .collect(java.util.stream.Collectors.joining(", "));
        return "STOCK_POOL = [" + pool + "]\n\n"
                + "def initialize(context):\n    pass\n\n"
                + "def handle_data(context, data):\n    pass\n";
    }

    private static DatasetFixture dataset(String id, String market, boolean executable) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", "v1");
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "current_view");
        manifest.put("market", market);
        manifest.put("adjustmentModes", List.of("none", "qfq", "hfq"));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", executable,
                "catalogOnly", !executable));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"));
        String tablePrefix = id.replace('-', '_');
        manifest.put("components", Map.of("daily", Map.of(
                "database", "default",
                "tables", Map.of(
                        "none", tablePrefix + "_none",
                        "qfq", tablePrefix + "_qfq",
                        "hfq", tablePrefix + "_hfq"))));
        String hash = ManifestHashing.sha256(manifest, new ObjectMapper());
        manifest.put("manifestHash", hash);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, "v1", hash, "hfq", LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31),
                "ready", "ready", "v2", manifest, Map.of(), LocalDate.of(2024, 12, 31),
                LocalDate.of(2024, 12, 31), Map.of(), "current_view");
        return new DatasetFixture(id, "v1", hash, record);
    }

    private record DatasetFixture(String id, String version, String hash, DatasetVersionRecord record) {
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
