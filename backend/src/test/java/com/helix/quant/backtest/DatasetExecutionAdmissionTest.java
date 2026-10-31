package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DatasetExecutionAdmissionTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String STOCK_CODE = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";

    @Test
    void derivesIndexRolesAndIgnoresClientProvidedAuxiliarySummaries() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetAuthorizationChecker authorizations = mock(DatasetAuthorizationChecker.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture index = fixture("cn-index-daily", "2026-10-30", "timeseries", List.of(
                "index_daily", "stock_index", "stock_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily")).thenReturn(Optional.of(index.record()));
        Map<String, Object> spoofed = Map.of("role", "industryConstituents", "id", "cn-sw-industry");

        DatasetAdmissionResult result = admission(catalog, authorizations).requireExecutable(
                "user-1",
                request(primary, "000300.SH", Map.of("type", "index", "indexName", "沪深300"), List.of(spoofed)),
                strategy());

        assertThat(result.primary()).isSameAs(primary.record());
        assertThat(result.auxiliaryComponents()).extracting(AuxiliaryDatasetSummary::role)
                .containsExactlyInAnyOrder("marketIndexDaily", "indexConstituents");
        assertThat(result.auxiliaryComponents()).allSatisfy(component -> {
            assertThat(component.id()).isEqualTo("cn-index-daily");
            assertThat(component.version()).isEqualTo("2026-10-30");
            assertThat(component.manifestHash()).isEqualTo(index.record().manifestHash());
        });
        verify(authorizations).requireAccess("user-1", "cn-stock-daily", "2026-10-30");
        verify(authorizations).requireAccess("user-1", "cn-index-daily", "2026-10-30");
        verify(catalog, never()).findLatestReadyDataset("cn-sw-industry");
    }

    @Test
    void derivesIndustryRolesOnlyWhenTheStockPoolOrBuiltinNeedsThem() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture("cn-sw-industry", "2026-10-30", "industry", List.of(
                "sw_industry_data_v", "sw_industry_stocks_v", "sw_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry.record()));

        DatasetAdmissionResult poolResult = admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, null, Map.of("type", "sw_industry", "industryPath", List.of("电子")), null),
                strategy());
        DatasetAdmissionResult builtinResult = admission(catalog, null).requireExecutable(
                "user-1",
                requestWithAuxiliary(primary, null, null, List.of(), "qwesdk_industry_rotation_v1"),
                strategy());

        Set<String> poolRoles = poolResult.auxiliaryComponents().stream()
                .map(AuxiliaryDatasetSummary::role).collect(Collectors.toSet());
        Set<String> builtinRoles = builtinResult.auxiliaryComponents().stream()
                .map(AuxiliaryDatasetSummary::role).collect(Collectors.toSet());
        assertThat(poolRoles).containsExactlyInAnyOrder("industryClassification", "industryConstituents");
        assertThat(builtinRoles).containsExactlyInAnyOrder(
                "industryClassification", "industryConstituents", "industryIndex");
    }

    @Test
    void emptyBenchmarkAndNoPoolDoNotRequireAuxiliaryDatasets() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy());

        assertThat(result.auxiliaryComponents()).isEmpty();
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsAnAuxiliaryDatasetWithoutTheTableRequiredByItsRole() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture incompleteIndex = fixture("cn-index-daily", "2026-10-30", "timeseries", List.of("index_daily"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(incompleteIndex.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, "000300.SH", Map.of("type", "index", "indexName", "沪深300"), null),
                strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("indexConstituents")
                .hasMessageContaining("固定执行表映射");
    }

    @Test
    void rejectsWhenRequestedRangeExceedsAnAuxiliaryDatasetCoverage() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture(
                "cn-sw-industry", "2026-10-30", "industry",
                List.of("sw_industry_data_v", "sw_industry_stocks_v"),
                LocalDate.parse("2024-02-01"), LocalDate.parse("2026-10-30"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, null, Map.of("type", "sw_industry", "industryPath", List.of("电子")), null),
                strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("cn-sw-industry")
                .hasMessageContaining("覆盖范围");
    }

    @Test
    void retryUsesTheFrozenAuxiliaryVersionInsteadOfSelectingLatest() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetAuthorizationChecker authorizations = mock(DatasetAuthorizationChecker.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture frozenIndex = fixture("cn-index-daily", "2026-10-28", "timeseries", List.of(
                "index_daily", "stock_index", "stock_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findDatasetVersion("cn-index-daily", "2026-10-28"))
                .thenReturn(Optional.of(frozenIndex.record()));
        List<AuxiliaryDatasetSummary> frozen = List.of(
                auxiliarySummary(frozenIndex, "indexConstituents"));

        DatasetAdmissionResult result = admission(catalog, authorizations).requireExecutable(
                "user-1",
                requestWithAuxiliary(primary, null, Map.of("type", "index", "indexName", "沪深300"), frozen, "qwesdk_callback_v1"),
                strategy(), frozen);

        assertThat(result.auxiliaryComponents()).containsExactlyElementsOf(frozen);
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
        verify(authorizations).requireAccess("user-1", "cn-index-daily", "2026-10-28");
    }

    private static DatasetExecutionAdmission admission(BacktestCatalogRepository catalog,
                                                        DatasetAuthorizationChecker authorizations) {
        return new DatasetExecutionAdmission(catalog, authorizations, MAPPER);
    }

    private static StrategyVersionRecord strategy() {
        return new StrategyVersionRecord(
                "sv-1", "strategy-1", "user-1", 1, "sha256:" + "a".repeat(64),
                "published", Map.of(), null, STOCK_CODE, "测试策略", false);
    }

    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<Map<String, Object>> spoofedAuxiliary) {
        return request(primary, benchmark, stockPool, spoofedAuxiliary, "qwesdk_callback_v1");
    }

    private static CreateBacktestRequest requestWithAuxiliary(DatasetFixture primary,
                                                               String benchmark,
                                                               Map<String, Object> stockPool,
                                                               List<AuxiliaryDatasetSummary> auxiliary,
                                                               String entryPoint) {
        return request(primary, benchmark, stockPool, auxiliary, entryPoint, false);
    }

    @SuppressWarnings("unchecked")
    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<Map<String, Object>> spoofedAuxiliary,
                                                  String entryPoint) {
        List<AuxiliaryDatasetSummary> auxiliary = spoofedAuxiliary == null ? null : spoofedAuxiliary.stream()
                .map(raw -> new AuxiliaryDatasetSummary(
                        String.valueOf(raw.get("role")), String.valueOf(raw.get("id")), "spoofed",
                        "sha256:" + "0".repeat(64), "sha256:" + "0".repeat(64),
                        Map.of("start", "2000-01-01", "end", "2099-01-01"),
                        "ready", false, Map.of(String.valueOf(raw.get("role")), "qv_spoofed")))
                .toList();
        return request(primary, benchmark, stockPool, auxiliary, entryPoint, true);
    }

    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<AuxiliaryDatasetSummary> auxiliary,
                                                  String entryPoint,
                                                  boolean typed) {
        return new CreateBacktestRequest(
                "sv-1", Map.of(), List.of(),
                new CreateBacktestRequest.Dataset(
                        primary.record().id(), primary.record().version(), primary.record().manifestHash(), "hfq"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                BigDecimal.valueOf(100_000), benchmark, null, null, entryPoint, "none", stockPool, auxiliary);
    }

    private static DatasetFixture fixture(String id, String version, String component,
                                          Map<String, String> dailyTables) {
        Map<String, Object> componentValue = new LinkedHashMap<>();
        componentValue.put("database", "default");
        componentValue.put("tables", dailyTables);
        return fixture(id, version, component, componentValue, List.of(
                "stock_daily_v", "stock_daily_qfq_v", "stock_daily_hfq_v"), null, null);
    }

    private static DatasetFixture fixture(String id, String version, String component, List<String> tables) {
        return fixture(id, version, component, tables, null, null);
    }

    private static DatasetFixture fixture(String id, String version, String component, List<String> tables,
                                          LocalDate start, LocalDate end) {
        Map<String, Object> componentValue = new LinkedHashMap<>();
        componentValue.put("database", "default");
        componentValue.put("tables", tables);
        return fixture(id, version, component, componentValue, tables, start, end);
    }

    private static DatasetFixture fixture(String id, String version, String component,
                                          Object componentValue, List<String> catalogNames,
                                          LocalDate start, LocalDate end) {
        LocalDate coverageStart = start == null ? LocalDate.parse("2024-01-01") : start;
        LocalDate coverageEnd = end == null ? LocalDate.parse("2026-10-30") : end;
        List<Map<String, Object>> objects = new ArrayList<>();
        for (String name : catalogNames) {
            objects.add(Map.of(
                    "name", name,
                    "objectType", "table",
                    "engine", "Log",
                    "columns", List.of(),
                    "ddl", "CREATE TABLE default." + name + " (code String) ENGINE=Log",
                    "ddlHash", "sha256:" + "1".repeat(64),
                    "semanticRole", "daily_market_data",
                    "pointInTimeSafe", false,
                    "limitations", List.of()));
        }
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", "daily".equals(component)
                ? List.of("none", "qfq", "hfq") : List.of());
        manifest.put("coverage", Map.of("start", coverageStart.toString(), "end", coverageEnd.toString()));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", "daily".equals(component),
                "catalogOnly", !"daily".equals(component)));
        manifest.put("components", Map.of(component, componentValue));
        manifest.put("sourceCutoffs", Map.of("stock_daily", "1"));
        Map<String, String> dailyMappings = new LinkedHashMap<>();
        if ("daily".equals(component)) {
            dailyMappings.put("none", executionTableName(id, "stock_daily_v"));
            dailyMappings.put("qfq", executionTableName(id, "stock_daily_qfq_v"));
            dailyMappings.put("hfq", executionTableName(id, "stock_daily_hfq_v"));
        }
        Map<String, String> auxiliaryMappings = new LinkedHashMap<>();
        Map<String, String> roleByLogicalTable = Map.of(
                "sw_industry_data_v", "industryClassification",
                "sw_industry_stocks_v", "industryConstituents",
                "sw_index_v", "industryIndex",
                "index_daily", "marketIndexDaily",
                "stock_index_v", "indexConstituents");
        for (String logicalTable : catalogNames) {
            String role = roleByLogicalTable.get(logicalTable);
            if (role != null) auxiliaryMappings.put(role, executionTableName(id, logicalTable));
        }
        manifest.put("executionMappings", Map.of(
                "daily", dailyMappings,
                "auxiliary", auxiliaryMappings));
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        if ("daily".equals(component)) {
            manifest.put("componentsDdlHash", "sha256:" + "3".repeat(64));
        }
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "hfq", coverageStart, coverageEnd, "ready", "ready", "v2",
                manifest, null, coverageEnd, coverageEnd,
                Map.of("financials", false, "indexConstituents", false), "versioned_view", id);
        return new DatasetFixture(record);
    }

    private static AuxiliaryDatasetSummary auxiliarySummary(DatasetFixture fixture, String role) {
        DatasetVersionRecord record = fixture.record();
        Map<String, String> coverage = Map.of(
                "start", record.coverageStart().toString(), "end", record.coverageEnd().toString());
        String logicalTable = switch (role) {
            case "industryClassification" -> "sw_industry_data_v";
            case "industryConstituents" -> "sw_industry_stocks_v";
            case "industryIndex" -> "sw_index_v";
            case "marketIndexDaily" -> "index_daily";
            case "indexConstituents" -> "stock_index_v";
            default -> throw new IllegalArgumentException(role);
        };
        Map<String, String> mappings = Map.of(role, executionTableName(record.id(), logicalTable));
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", record.id());
        projection.put("version", record.version());
        projection.put("manifestHash", record.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", record.qualityStatus());
        projection.put("pointInTime", false);
        projection.put("executionMappings", mappings);
        String projectionHash = ManifestHashing.sha256Excluding(projection, "projectionHash", MAPPER);
        return new AuxiliaryDatasetSummary(
                role, record.id(), record.version(), record.manifestHash(), projectionHash,
                coverage, record.qualityStatus(), false, mappings);
    }

    private static String executionTableName(String datasetId, String logicalTable) {
        return "qv_" + datasetId.replace('-', '_') + "_" + logicalTable;
    }

    private record DatasetFixture(DatasetVersionRecord record) {
    }
}
