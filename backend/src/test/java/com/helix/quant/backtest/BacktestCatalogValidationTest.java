package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BacktestCatalogValidationTest {
    private BacktestCatalogRepository catalog;
    private BacktestRunRepository runs;
    private BacktestRunService service;
    private DatasetAuthorizationChecker authorizations;

    @BeforeEach
    void setUp() {
        catalog = mock(BacktestCatalogRepository.class);
        runs = mock(BacktestRunRepository.class);
        authorizations = mock(DatasetAuthorizationChecker.class);
        service = new BacktestRunService(runs, catalog, null, null, authorizations, new ObjectMapper());
        when(catalog.findLatestReadyDataset("cn-index-daily")).thenReturn(Optional.of(readyIndexDataset()));
    }

    @Test
    void rejectsUnknownStrategyVersionBeforeWritingRun() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("strategyVersionId");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsNewBacktestsForDeletedStrategyBeforeWritingRun() {
        String code = runnableCode();
        when(catalog.findStrategyVersion("sv-deleted")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-deleted", "strategy-1", "user-1", 3, sha256(code), "published",
                Map.of(), null, code, "已删除策略", true)));

        assertThatThrownBy(() -> service.create("user-1", "idem-deleted", requestFor("sv-deleted")))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("已删除");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsRetryWhenTheParentStrategyWasDeleted() {
        BacktestRunSnapshot failed = terminalSnapshot("bt-deleted", "user-1");
        when(runs.findByIdempotencyKey("user-1", "retry-deleted")).thenReturn(Optional.empty());
        when(runs.findByIdForOwner("bt-deleted", "user-1")).thenReturn(Optional.of(failed));
        String code = runnableCode();
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-1", "strategy-1", "user-1", 3, sha256(code), "published",
                Map.of(), null, code, "已删除策略", true)));

        assertThatThrownBy(() -> service.retry("user-1", "bt-deleted", "retry-deleted"))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("已删除");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void allowsOwnerDraftStrategyVersion() {
        String code = runnableCode();
        when(catalog.findStrategyVersion("sv-draft")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-draft", "strategy-1", "user-1", 3, sha256(code), "draft",
                strategyVersion().parameterSchema(), null, code)));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.create("user-1", "idem-123", requestFor("sv-draft"))).isNotNull();
        verify(runs).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsAnotherUsersDraftStrategyVersion() {
        String code = runnableCode();
        when(catalog.findStrategyVersion("sv-draft")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-draft", "strategy-1", "user-2", 3, sha256(code), "draft",
                strategyVersion().parameterSchema(), null, code)));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", requestFor("sv-draft")))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("策略版本");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsArchivedStrategyVersionEvenForItsOwner() {
        when(catalog.findStrategyVersion("sv-archived")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-archived", "strategy-1", "user-1", 3, "sha256:code", "archived",
                strategyVersion().parameterSchema(), null, null)));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", requestFor("sv-archived")))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("策略版本");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsDatasetManifestOrCoverageMismatchBeforeWritingRun() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", "sha256:actual", "后复权",
                        LocalDate.parse("2024-02-01"), LocalDate.parse("2024-12-31"), "ready")));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("manifestHash");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsDatasetVersionsThatAreNotReadyForNewBacktests() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", manifestHash(), "后复权",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "blocked")));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("生命周期");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsEtfStockPoolAgainstStockDatasetBeforeWritingRun() {
        String code = runnableCode() + "\nSTOCK_POOL = [\"159915\", \"510050\"]\n";
        DatasetVersionRecord dataset = readyDatasetWithMarket("CN_A_SHARE");
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(
                strategyVersionWithCode(code)));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(dataset));
        CreateBacktestRequest request = requestWithDataset(dataset, java.util.List.of());

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("CN_A_ETF")
                .hasMessageContaining("CN_A_SHARE");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void allowsEtfStockPoolAgainstEtfDataset() {
        String code = runnableCode() + "\nSTOCK_POOL = [\"159915\", \"510050\"]\n";
        DatasetVersionRecord dataset = readyDatasetWithMarket("CN_A_ETF");
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(
                strategyVersionWithCode(code)));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(dataset));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create(
                "user-1", "idem-123", requestWithDataset(dataset, java.util.List.of()));

        assertThat(response).isNotNull();
        verify(runs).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsExplicitStockSymbolsAgainstEtfDatasetBeforeWritingRun() {
        DatasetVersionRecord dataset = readyDatasetWithMarket("CN_A_ETF");
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(dataset));
        CreateBacktestRequest request = requestWithDataset(
                dataset, java.util.List.of("000001.SZ", "600000.SH"));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("CN_A_SHARE")
                .hasMessageContaining("CN_A_ETF");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void allowsUnknownSymbolsBecauseMarketCannotBeInferred() {
        DatasetVersionRecord dataset = readyDatasetWithMarket("CN_A_SHARE");
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(dataset));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create(
                "user-1", "idem-123", requestWithDataset(dataset, java.util.List.of("AAA")));

        assertThat(response).isNotNull();
        verify(runs).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void freezesCatalogRecordsAndValidatesParameterSchema() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.requestSnapshot())
                .containsEntry("strategyCodeHash", "sha256:code")
                .containsEntry("strategyName", "动量策略")
                .containsEntry("strategyVersionNo", 3);
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) response.requestSnapshot().get("dataset");
        assertThat(dataset).containsEntry("displayName", "A股日线");
        assertThat(response.requestSnapshot()).extractingByKey("datasetManifestHash")
                .isEqualTo(manifestHash());
        verify(runs).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void freezesPublishedStrategySourceAndEntryPointIntoRunSpec() {
        String code = "def initialize(context):\\n    pass\\n\\ndef handle_data(context, data):\\n    pass\\n";
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-1", "strategy-1", 3, sha256(code), "published", strategyVersion().parameterSchema(), null, code)));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.requestSnapshot()).containsEntry("strategyCode", code)
                .containsEntry("strategyCodeHash", sha256(code))
                .containsEntry("strategyEntryPoint", "qwesdk_callback_v1");
    }

    @Test
    void freezesClickHouseDatasetContractIntoRunSpec() {
        Map<String, Object> manifest = Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("daily", Map.of("tables", Map.of(
                        "none", "stock_daily_v1",
                        "qfq", "stock_daily_qfq_v1",
                        "hfq", "stock_daily_hfq_v1"))));
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", ManifestHashing.sha256(manifest, new ObjectMapper()), "后复权",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v1", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "immutable_table")));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) response.requestSnapshot().get("dataset");

        assertThat(dataset).containsEntry("sourceType", "clickhouse")
                .containsEntry("storageMode", "immutable_table")
                .containsEntry("manifest", manifest);
        assertThat((Map<String, Object>) dataset.get("manifest")).containsKey("components");
    }

    @Test
    void sendsOnlyTheExecutionProjectionForV2Manifests() {
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "schemaVersion", "v2",
                "storageMode", "versioned_view",
                "adjustmentModes", java.util.List.of("none", "qfq", "hfq"),
                "capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false),
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("daily", Map.of("database", "default", "tables", Map.of(
                        "none", "stock_daily",
                        "qfq", "stock_daily_qfq_v",
                        "hfq", "stock_daily_hfq_v")))));
        manifest.put("componentsDdlHash", "sha256:" + "1".repeat(64));
        manifest.put("rowCounts", Map.of(
                "stock_daily", 100,
                "stock_daily_qfq_v", 100,
                "stock_daily_hfq_v", 100));
        manifest.put("sourceCutoffs", Map.of(
                "stock_daily", "1",
                "stock_daily_qfq_v", "1",
                "stock_daily_hfq_v", "1"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(
                        "none", "qv_stock_daily",
                        "qfq", "qv_stock_daily_qfq",
                        "hfq", "qv_stock_daily_hfq"),
                "auxiliary", Map.of()));
        manifest.put("structureCatalog", Map.of("database", "default"));
        String sourceHash = ManifestHashing.sha256(manifest, new ObjectMapper());
        manifest.put("manifestHash", sourceHash);
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", sourceHash, "后复权",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v2", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "versioned_view")));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123", requestForHash(sourceHash));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) response.requestSnapshot().get("dataset");
        @SuppressWarnings("unchecked")
        Map<String, Object> projected = (Map<String, Object>) dataset.get("manifest");

        assertThat(dataset).containsEntry("manifestHash", sourceHash);
        assertThat(projected).containsEntry("projectionVersion", "1")
                .containsEntry("sourceManifestHash", sourceHash)
                .doesNotContainKeys("structureCatalog", "componentsDdlHash", "rowCounts", "manifestHash");
        assertThat(projected.get("projectionHash")).asString().startsWith("sha256:");
        assertThat(response.requestSnapshot()).containsEntry("datasetManifestHash", sourceHash);
    }

    @Test
    void acceptsAnyAdjustmentModeDeclaredByAV2Manifest() {
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "schemaVersion", "v2",
                "storageMode", "current_view",
                "adjustmentModes", java.util.List.of("none", "qfq", "hfq"),
                "capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false),
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("daily", Map.of("database", "default", "tables", Map.of(
                        "none", "stock_daily_v",
                        "qfq", "stock_daily_qfq_v",
                        "hfq", "stock_daily_hfq_v")))));
        String sourceHash = ManifestHashing.sha256(manifest, new ObjectMapper());
        manifest.put("manifestHash", sourceHash);
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", sourceHash, "none",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v2", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "current_view")));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        CreateBacktestRequest request = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", sourceHash, "hfq"),
                request().dateRange(), request().initialCapital(), request().benchmark(), null, null);

        BacktestRunResponse response = service.create("user-1", "idem-123", request);

        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) response.requestSnapshot().get("dataset");
        assertThat(dataset).containsEntry("adjustmentMode", "hfq");
    }

    @Test
    void rejectsCatalogOnlyDatasetBeforeAdjustmentModeValidation() {
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(Map.of(
                "datasetId", "cn-stock-dimensions",
                "releaseVersion", "2026-10-29",
                "sourceType", "clickhouse",
                "schemaVersion", "v2",
                "storageMode", "current_view",
                "adjustmentModes", java.util.List.of(),
                "capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true),
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("dimensions", Map.of("tables", java.util.List.of("stock_info")))));
        String sourceHash = ManifestHashing.sha256(manifest, new ObjectMapper());
        manifest.put("manifestHash", sourceHash);
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-dimensions", "2026-10-29"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-dimensions", "2026-10-29", sourceHash, "none",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v2", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "current_view")));
        CreateBacktestRequest request = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(),
                new CreateBacktestRequest.Dataset("cn-stock-dimensions", "2026-10-29", sourceHash, "none"),
                request().dateRange(), request().initialCapital(), request().benchmark(), null, null,
                "qwesdk_script", null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("dataset capability 不支持普通回测");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsAdjustmentModeMissingFromAV2ManifestBeforeWritingRun() {
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "schemaVersion", "v2",
                "storageMode", "current_view",
                "adjustmentModes", java.util.List.of("none", "qfq"),
                "capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false),
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("daily", Map.of("database", "default", "tables", Map.of(
                        "none", "stock_daily_v",
                        "qfq", "stock_daily_qfq_v",
                        "hfq", "stock_daily_hfq_v")))));
        String sourceHash = ManifestHashing.sha256(manifest, new ObjectMapper());
        manifest.put("manifestHash", sourceHash);
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", sourceHash, "none",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v2", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "current_view")));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", requestForHash(sourceHash)))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("adjustmentMode");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsCatalogManifestWithoutCoverageBeforeWritingRun() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(clickHouseManifest());
        manifest.remove("coverage");
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", ManifestHashing.sha256(manifest, new ObjectMapper()), "后复权",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v1", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "immutable_table")));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", request().parameters(),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11",
                        ManifestHashing.sha256(manifest, new ObjectMapper()), "后复权"),
                request().dateRange(), request().initialCapital(), request().benchmark(), null, null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("coverage");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsCatalogManifestHashMismatchBeforeWritingRun() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        Map<String, Object> manifest = clickHouseManifest();
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(new DatasetVersionRecord(
                        "cn-stock-daily", "2026-08-11", "sha256:wrong", "后复权",
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                        "v1", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2024-12-31"), Map.of(), "immutable_table")));
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", request().parameters(),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", "sha256:wrong", "后复权"),
                request().dateRange(), request().initialCapital(), request().benchmark(), null, null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("manifestHash");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsUnauthorizedDatasetBeforeWritingRun() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        doThrow(new com.helix.quant.entitlement.DatasetAuthorizationDeniedException(
                "cn-stock-daily", "2026-08-11"))
                .when(authorizations).requireAccess("user-1", "cn-stock-daily", "2026-08-11");

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request()))
                .isInstanceOf(com.helix.quant.entitlement.DatasetAuthorizationDeniedException.class);
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsMissingRequiredParameter() {
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        CreateBacktestRequest invalid = new CreateBacktestRequest("sv-1", Map.of(), request().dataset(),
                request().dateRange(), request().initialCapital(), request().benchmark(), null, null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("shortWindow");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void freezesPublishedTemplateSourceIntoRunSnapshot() {
        when(catalog.findStrategyVersion("sv-template")).thenReturn(Optional.of(
                new StrategyVersionRecord("sv-template", "strategy-1", 4, "sha256:code-4", "published",
                        Map.of("type", "object"), "tplv-7")));
        when(catalog.findTemplateVersion("tplv-7")).thenReturn(Optional.of(new TemplateVersionRecord(
                "tplv-7", "tpl-1", 7, "published", "python", "qwesdk", "2.1.0",
                "medium", "sha256:template", Map.of("type", "object"))));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11")).thenReturn(Optional.of(
                readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123",
                new CreateBacktestRequest("sv-template", Map.of(), request().dataset(), request().dateRange(),
                        request().initialCapital(), request().benchmark(), null, null));

        assertThat(response.requestSnapshot()).containsEntry("templateVersionId", "tplv-7")
                .containsEntry("templateVersionNo", 7)
                .containsEntry("templateCodeHash", "sha256:template")
                .containsEntry("templateMinimumSdkVersion", "2.1.0");
    }

    @Test
    void rejectsUnpublishedTemplateSource() {
        when(catalog.findStrategyVersion("sv-template")).thenReturn(Optional.of(
                new StrategyVersionRecord("sv-template", "strategy-1", 4, "sha256:code-4", "published",
                        Map.of("type", "object"), "tplv-7")));
        when(catalog.findTemplateVersion("tplv-7")).thenReturn(Optional.of(new TemplateVersionRecord(
                "tplv-7", "tpl-1", 7, "draft", "python", "qwesdk", "2.1.0",
                "medium", "sha256:template", Map.of("type", "object"))));

        CreateBacktestRequest unpublishedTemplateRequest = new CreateBacktestRequest("sv-template", request().parameters(),
                request().dataset(), request().dateRange(), request().initialCapital(), request().benchmark(), null, null);
        assertThatThrownBy(() -> service.create("user-1", "idem-123", unpublishedTemplateRequest))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("模板版本");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void normalizesLegacyScriptEntryAliasIntoRunSpec() {
        // 历史入口值只作读入别名：快照里冻结的是规范值，执行口径不再由入口决定。
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        CreateBacktestRequest legacy = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_script_v2", null);

        BacktestRunResponse response = service.create("user-1", "idem-123", legacy);

        assertThat(response.requestSnapshot()).containsEntry("strategyEntryPoint", "qwesdk_script");
    }

    @Test
    void rejectsIndustryRotationEntryPointOnThisPlatform() {
        // Helix 故意不支持 qwesdk_industry_rotation_v1：它是 QWeSDK Gateway 浏览器工作台的
        // 独立数据路径，不经 Helix 提交。这条断言把「明确排除」这个决定锁住——以后有人往
        // SUPPORTED_ENTRY_POINTS 里加值时会在这里失败，从而必须显式面对它。
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        CreateBacktestRequest industryRotation = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_industry_rotation_v1", null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", industryRotation))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("strategyEntryPoint 不受支持");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void derivesRawExecutionFromDualModeStrategySource() {
        // 执行口径不再由入口决定：源码调用了成对读取面板，推导出的执行口径就是 none，
        // 与数据集的前复权信号口径不同。请求里不显式给执行口径，快照按推导值冻结。
        String code = "def main(runtime):\n"
                + "    panels = runtime.load_signal_and_raw_execution_panels(['000001.SZ'], ['close'])\n"
                + "    return None\n";
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-1", "strategy-1", 3, sha256(code), "published", strategyVersion().parameterSchema(), null, code)));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service.setStrategyCompiler(compilerDeriving("none"));
        CreateBacktestRequest scriptRequest = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_script", null);

        BacktestRunResponse response = service.create("user-1", "idem-123", scriptRequest);

        assertThat(response.requestSnapshot())
                .containsEntry("strategyEntryPoint", "qwesdk_script")
                .containsEntry("executionAdjustmentMode", "none");
    }

    @Test
    void rejectsExecutionModeContradictingStrategySource() {
        // 源码是单口径（没有调用成对读取面板），却显式要求 raw 成交——必须被拒，
        // 否则结果会标注成 raw 而实际按复权价成交。
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(strategyVersion()));
        when(catalog.findDatasetVersion("cn-stock-daily", "2026-08-11"))
                .thenReturn(Optional.of(readyDataset()));
        when(runs.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(runs.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service.setStrategyCompiler(compilerDeriving(null));
        CreateBacktestRequest contradicting = new CreateBacktestRequest(
                "sv-1", request().parameters(), request().symbols(), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_script", "none");

        assertThatThrownBy(() -> service.create("user-1", "idem-123", contradicting))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("推导出的执行口径");
        verify(runs, never()).insert(any(BacktestRunSnapshot.class));
    }

    /** 固定返回指定执行口径的编译器桩，用于覆盖「按源码推导执行口径」的分支。 */
    private static com.helix.quant.strategy.StrategyCompiler compilerDeriving(String executionAdjustmentMode) {
        return new com.helix.quant.strategy.StrategyCompiler() {
            @Override
            public boolean available() {
                return true;
            }

            @Override
            public com.helix.quant.strategy.StrategyCompileResult compile(String code, String entryPoint) {
                return new com.helix.quant.strategy.StrategyCompileResult(
                        "success", sha256(code), entryPoint, java.util.List.of("main"),
                        java.util.List.of(), "编译成功", executionAdjustmentMode);
            }
        };
    }

    private static StrategyVersionRecord strategyVersion() {
        return new StrategyVersionRecord("sv-1", "strategy-1", "user-1", 3, "sha256:code", "published",
                Map.of("type", "object", "required", new Object[]{"shortWindow"},
                        "properties", Map.of("shortWindow", Map.of("type", "integer", "minimum", 2))),
                null, null, "动量策略");
    }

    private static StrategyVersionRecord strategyVersionWithCode(String code) {
        return new StrategyVersionRecord("sv-1", "strategy-1", "user-1", 3, sha256(code), "published",
                strategyVersion().parameterSchema(), null, code, "动量策略");
    }

    private static DatasetVersionRecord readyDataset() {
        return new DatasetVersionRecord("cn-stock-daily", "2026-08-11", manifestHash(), "后复权",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                "v1", clickHouseManifest(), Map.of(), LocalDate.parse("2024-12-31"),
                LocalDate.parse("2024-12-31"), Map.of(), "immutable_table", "A股日线");
    }

    private static DatasetVersionRecord readyDatasetWithMarket(String market) {
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(clickHouseManifest());
        manifest.put("market", market);
        String hash = ManifestHashing.sha256(manifest, new ObjectMapper());
        return new DatasetVersionRecord("cn-stock-daily", "2026-08-11", hash, "后复权",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                "v1", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                LocalDate.parse("2024-12-31"), Map.of(), "immutable_table", "A股日线");
    }

    private static DatasetVersionRecord readyIndexDataset() {
        Map<String, Object> object = Map.of(
                "name", "index_daily",
                "objectType", "table",
                "engine", "MergeTree",
                "columns", java.util.List.of(),
                "ddl", "CREATE TABLE default.index_daily (code String, date Date) ENGINE=MergeTree ORDER BY (code, date)",
                "ddlHash", "sha256:" + "1".repeat(64),
                "semanticRole", "market_index_daily",
                "pointInTimeSafe", false,
                "limitations", java.util.List.of());
        Map<String, Object> structureCatalog = Map.of(
                "database", "default",
                "objects", java.util.List.of(object),
                "catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new java.util.LinkedHashMap<>();
        manifest.put("datasetId", "cn-index-daily");
        manifest.put("releaseVersion", "2026-10-30");
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"));
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("components", Map.of("timeseries", Map.of(
                "database", "default", "tables", java.util.List.of("index_daily"))));
        manifest.put("sourceCutoffs", Map.of("index_daily", "1"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of(
                        "marketIndexDaily", "qv_index_daily",
                        "indexConstituents", "qv_stock_index_v")));
        manifest.put("structureCatalog", structureCatalog);
        String hash = ManifestHashing.sha256(manifest, new ObjectMapper());
        return new DatasetVersionRecord(
                "cn-index-daily", "2026-10-30", hash, "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"), "ready", "ready",
                "v2", manifest, Map.of(), LocalDate.parse("2024-12-31"),
                LocalDate.parse("2024-12-31"), Map.of("indexConstituents", false), "versioned_view");
    }

    private static Map<String, Object> clickHouseManifest() {
        return Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "coverage", Map.of("start", "2024-01-01", "end", "2024-12-31"),
                "components", Map.of("daily", Map.of("tables", Map.of(
                        "none", "stock_daily_v1",
                        "qfq", "stock_daily_qfq_v1",
                "hfq", "stock_daily_hfq_v1"))));
    }

    private static String manifestHash() {
        return ManifestHashing.sha256(clickHouseManifest(), new ObjectMapper());
    }

    private static String runnableCode() {
        return "def initialize(context):\\n    pass\\n\\ndef handle_data(context, data):\\n    pass\\n";
    }

    private static CreateBacktestRequest requestFor(String strategyVersionId) {
        CreateBacktestRequest original = request();
        return new CreateBacktestRequest(strategyVersionId, original.parameters(), original.dataset(),
                original.dateRange(), original.initialCapital(), original.benchmark(), null, null);
    }

    private static CreateBacktestRequest request() {
        return requestForHash(manifestHash());
    }

    private static CreateBacktestRequest requestForHash(String manifestHash) {
        return new CreateBacktestRequest("sv-1", Map.of("shortWindow", 5),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", manifestHash, "后复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                new BigDecimal("100000"), "000300.SH", null, null);
    }

    private static CreateBacktestRequest requestWithDataset(DatasetVersionRecord dataset,
                                                            java.util.List<String> symbols) {
        return new CreateBacktestRequest("sv-1", Map.of("shortWindow", 5), symbols,
                new CreateBacktestRequest.Dataset(
                        dataset.id(), dataset.version(), dataset.manifestHash(), "后复权"),
                new CreateBacktestRequest.DateRange(
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                new BigDecimal("100000"), "000300.SH", null, null);
    }

    private static String sha256(String value) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static BacktestRunSnapshot terminalSnapshot(String runId, String ownerId) {
        Map<String, Object> snapshot = Map.of(
                "strategyVersionId", "sv-1",
                "parameters", Map.of(),
                "symbols", java.util.List.of("000001.SZ"),
                "dataset", Map.of("id", "cn-stock-daily", "version", "2026-08-11",
                        "manifestHash", "sha256:manifest", "adjustmentMode", "后复权"),
                "dateRange", Map.of("start", "2024-01-01", "end", "2024-01-02"),
                "initialCapital", "100",
                "benchmark", "000300.SH");
        return new BacktestRunSnapshot(runId, ownerId, "sv-1", BacktestRunStatus.FAILED,
                100, "failed", runId + "-idem", snapshot, java.time.OffsetDateTime.now(),
                BigDecimal.ZERO, BigDecimal.ZERO, 0, null, null, 0);
    }
}
