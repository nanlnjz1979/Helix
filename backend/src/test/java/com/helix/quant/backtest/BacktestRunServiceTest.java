package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.util.LinkedHashMap;
import org.springframework.dao.DuplicateKeyException;
import com.helix.quant.entitlement.PointsHold;
import com.helix.quant.entitlement.PointsInsufficientException;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.BacktestQuotaReservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class BacktestRunServiceTest {

    private BacktestRunRepository repository;
    private BacktestRunService service;
    private BacktestQuoteService quoteService;
    private PointsLedgerRepository points;

    @BeforeEach
    void setUp() {
        repository = mock(BacktestRunRepository.class);
        service = new BacktestRunService(repository, new ObjectMapper());
        quoteService = mock(BacktestQuoteService.class);
        points = mock(PointsLedgerRepository.class);
    }

    @Test
    void reportsEarlierWaitingRunsOnlyWhileTheRunIsStillWaiting() {
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-10-02T10:00:00Z");
        when(repository.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(new BacktestRunSnapshot(
                "bt_1", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued", "idem", Map.of(), createdAt)));
        when(repository.countQueuedAhead(createdAt, "bt_1")).thenReturn(3);

        assertThat(service.get("bt_1", "user-1").queuedAhead()).isEqualTo(3);

        when(repository.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(new BacktestRunSnapshot(
                "bt_1", "user-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "completed", "idem", Map.of(), createdAt)));

        assertThat(service.get("bt_1", "user-1").queuedAhead()).isNull();
        verify(repository, times(1)).countQueuedAhead(createdAt, "bt_1");
    }

    @Test
    void returnsPersistedResultMetricsInRunDetail() {
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-10-02T10:00:00Z");
        BacktestRunSnapshot snapshot = new BacktestRunSnapshot(
                "bt_1", "user-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "completed",
                "idem", Map.of(), createdAt);
        when(repository.findDetailByIdForOwner("bt_1", "user-1"))
                .thenReturn(Optional.of(BacktestRunResponse.from(snapshot, "趋势策略", "A股日线", 0.128, -0.041)));

        BacktestRunResponse response = service.get("bt_1", "user-1");

        assertThat(response.totalReturn()).isEqualTo(0.128);
        assertThat(response.maxDrawdown()).isEqualTo(-0.041);
        assertThat(response.datasetDisplayName()).isEqualTo("A股日线");
    }

    @Test
    void listsRunsWithNormalizedStatusAndCursorParameters() {
        BacktestRunPage expected = new BacktestRunPage(List.of(), new com.helix.quant.strategy.PageInfo(null, false, 25, 0));
        when(repository.findPage("user-1", "running", "cursor-1", 25)).thenReturn(expected);

        assertThat(service.list("user-1", "RUNNING", "cursor-1", 25)).isSameAs(expected);
        verify(repository).findPage("user-1", "running", "cursor-1", 25);
    }

    @Test
    void rejectsInvalidRunListStatusAndPageSize() {
        assertThatThrownBy(() -> service.list("user-1", "unknown", null, 25))
                .isInstanceOf(BacktestValidationException.class);
        assertThatThrownBy(() -> service.list("user-1", null, null, 201))
                .isInstanceOf(BacktestValidationException.class);
    }

    @Test
    void createsImmutableRequestSnapshotInCreatedState() {
        CreateBacktestRequest request = request();
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(points.hold(anyString(), anyString(), any(BigDecimal.class))).thenReturn(
                new PointsHold("pts_user-1", "bt_1", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "BACKTEST_HOLD:bt_1"));

        BacktestRunResponse response = service.create("user-1", "idem-123", request);

        assertThat(response.status()).isEqualTo(BacktestRunStatus.CREATED);
        assertThat(response.ownerId()).isEqualTo("user-1");
        assertThat(response.requestSnapshot()).containsEntry("strategyVersionId", "sv-1");
        assertThat(response.requestSnapshot()).containsKey("dataset");
        assertThat(((Map<?, ?>) response.requestSnapshot().get("runtime")).get("qwesdkVersion"))
                .isEqualTo(QweSdkRuntimeVersion.CURRENT);
        assertThat(response.requestSnapshot()).containsEntry("symbols", List.of("000001.SZ", "600000.SH"));
        assertThat(response.requestSnapshot()).containsKey("timeoutPolicy");
        assertThat(((Map<?, ?>) response.requestSnapshot().get("timeoutPolicy")).get("estimatedSeconds"))
                .isEqualTo(((Map<?, ?>) response.requestSnapshot().get("limits")).get("wallSeconds"));
        assertThat(((Map<?, ?>) response.requestSnapshot().get("limits")).get("maxOutputBytes"))
                .isEqualTo(16 * 1024 * 1024);
        verify(repository).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void acceptsBacktestWithoutRequestSymbolsAndPreservesAutomaticUniverseSnapshot() {
        CreateBacktestRequest empty = new CreateBacktestRequest(
                "sv-1", Map.of(), List.of(), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null);
        CreateBacktestRequest missing = new CreateBacktestRequest(
                "sv-1", Map.of(), null, request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null);

        when(repository.findByIdempotencyKey("user-1", "idem-empty-symbols")).thenReturn(Optional.empty());
        when(repository.findByIdempotencyKey("user-1", "idem-null-symbols")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse emptyResponse = service.create("user-1", "idem-empty-symbols", empty);
        BacktestRunResponse missingResponse = service.create("user-1", "idem-null-symbols", missing);

        assertThat(emptyResponse.requestSnapshot()).containsEntry("symbols", List.of());
        assertThat(missingResponse.requestSnapshot()).containsEntry("symbols", List.of());
        verify(repository, times(2)).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void idempotentCreateReturnsExistingRunWithoutSecondInsert() {
        BacktestRunSnapshot existing = snapshot("bt_existing", "user-1", "idem-123");
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.of(existing));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.runId()).isEqualTo("bt_existing");
        verify(repository, never()).insert(any());
    }

    @Test
    void concurrentIdempotentCreateReloadsRunAfterUniqueKeyRace() {
        BacktestRunSnapshot existing = snapshot("bt_raced", "user-1", "idem-123");
        when(repository.findByIdempotencyKey("user-1", "idem-123"))
                .thenReturn(Optional.empty(), Optional.of(existing));
        when(repository.insert(any(BacktestRunSnapshot.class)))
                .thenThrow(new DuplicateKeyException("duplicate"));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.runId()).isEqualTo("bt_raced");
        verify(repository).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void rejectsDatasetWithoutManifestHash() {
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", Map.of(),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", "", "前复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                new BigDecimal("100000"), "000300.SH", null, null);

        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("manifestHash");
    }

    @Test
    void rejectsExecutionModeContradictingDerivedMode() {
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", Map.of(), List.of("000001.SZ"), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_script", "none");

        // 没有装配 catalog/编译器时推导不出双口径，执行口径只能是信号口径；
        // 显式给出一个与推导值冲突的值必须被拒，否则会出现「声称 raw、实际按复权价成交」。
        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("推导出的执行口径");
    }

    @Test
    void rejectsUnsupportedExecutionAdjustmentMode() {
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", Map.of(), List.of("000001.SZ"), request().dataset(), request().dateRange(),
                request().initialCapital(), request().benchmark(), null, null, "qwesdk_script_v2", "raw");

        assertThatThrownBy(() -> service.create("user-1", "idem-123", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("执行复权方式");
    }

    @Test
    void callbackV1FreezesHfqSignalsAndRawExecutionWhenModeIsAbsent() {
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(points.hold(anyString(), anyString(), any(BigDecimal.class))).thenReturn(
                new PointsHold("pts_user-1", "bt_1", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "BACKTEST_HOLD:bt_1"));

        CreateBacktestRequest input = callbackRequest("后复权", null);
        BacktestRunResponse response = service.create("user-1", "idem-123", input);

        assertThat(((Map<?, ?>) response.requestSnapshot().get("dataset")).get("adjustmentMode"))
                .isEqualTo("hfq");
        assertThat(response.requestSnapshot()).containsEntry("executionAdjustmentMode", "none");
    }

    @Test
    void callbackV1RejectsNonHfqDataset() {
        CreateBacktestRequest input = callbackRequest("前复权", null);

        assertThatThrownBy(() -> service.create("user-1", "idem-callback-qfq", input))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("HFQ");
    }

    @Test
    void callbackV1RejectsAdjustedExecutionMode() {
        CreateBacktestRequest input = callbackRequest("后复权", "hfq");

        assertThatThrownBy(() -> service.create("user-1", "idem-callback-execution", input))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("executionAdjustmentMode=none");
    }

    @Test
    void allowsMissingBenchmarkAndPreservesNullAcrossRetry() {
        CreateBacktestRequest input = requestWithBenchmark(null);
        when(repository.findByIdempotencyKey("user-1", "idem-no-benchmark")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse created = service.create("user-1", "idem-no-benchmark", input);

        assertThat(created.requestSnapshot()).containsEntry("benchmark", null);

        Map<String, Object> failedSnapshot = new LinkedHashMap<>(created.requestSnapshot());
        BacktestRunSnapshot failed = new BacktestRunSnapshot(
                "bt_no_benchmark", "user-1", "sv-1", BacktestRunStatus.FAILED, 100, "failed",
                "idem-no-benchmark", failedSnapshot, OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForOwner("bt_no_benchmark", "user-1")).thenReturn(Optional.of(failed));
        when(repository.findByIdempotencyKey("user-1", "retry-no-benchmark")).thenReturn(Optional.empty());

        service.retry("user-1", "bt_no_benchmark", "retry-no-benchmark");

        ArgumentCaptor<BacktestRunSnapshot> captor = ArgumentCaptor.forClass(BacktestRunSnapshot.class);
        verify(repository, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues().get(1).requestSnapshot()).containsEntry("benchmark", null);
    }

    @Test
    void freezesBundleReferenceButPointsRunSpecAtExpandedLeafDataset() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetVersionRecord primary = primaryDataset();
        DatasetVersionRecord bundle = bundleDataset();
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-1", "strategy-1", "user-1", 1, "sha256:strategy", "published",
                Map.of(), null, null, "测试策略")));
        when(catalog.findDatasetVersion(bundle.id(), bundle.version())).thenReturn(Optional.of(bundle));
        when(catalog.findDatasetVersion(primary.id(), primary.version())).thenReturn(Optional.of(primary));
        service = new BacktestRunService(repository, catalog, null, null,
                mock(com.helix.quant.entitlement.DatasetAuthorizationChecker.class), new ObjectMapper());
        CreateBacktestRequest base = requestWithBenchmark(null);
        CreateBacktestRequest input = new CreateBacktestRequest(
                base.strategyVersionId(), base.parameters(), List.of("000001.SZ"),
                new CreateBacktestRequest.Dataset(bundle.id(), bundle.version(), bundle.manifestHash(), "hfq"),
                base.dateRange(),
                base.initialCapital(), null, null, null, "qwesdk_callback_v1", null, null, null);
        when(repository.findByIdempotencyKey("user-1", "idem-bundle")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-bundle", input);

        // RunSpec 必须指向展开后的叶数据集，否则 Worker 会去读没有行情表的组合包
        @SuppressWarnings("unchecked")
        Map<String, Object> frozenDataset =
                (Map<String, Object>) response.requestSnapshot().get("dataset");
        assertThat(frozenDataset).containsEntry("id", primary.id())
                .containsEntry("version", primary.version())
                .containsEntry("manifestHash", primary.manifestHash());
        // 组合引用只进审计快照，便于追溯这次回测用了哪一版组合包
        assertThat(response.requestSnapshot()).containsEntry("selectedBundle", Map.of(
                "id", bundle.id(),
                "version", bundle.version(),
                "bundleHash", bundle.manifestHash()));
    }

    @Test
    void freezesStockPoolAndAuxiliaryDatasetVersionsIntoTheRunSpec() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetVersionRecord primary = primaryDataset();
        DatasetVersionRecord industry = industryDataset();
        when(catalog.findStrategyVersion("sv-1")).thenReturn(Optional.of(new StrategyVersionRecord(
                "sv-1", "strategy-1", "user-1", 1, "sha256:strategy", "published",
                Map.of(), null, null, "测试策略")));
        when(catalog.findDatasetVersion(primary.id(), primary.version())).thenReturn(Optional.of(primary));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry));
        service = new BacktestRunService(repository, catalog, null, null,
                mock(com.helix.quant.entitlement.DatasetAuthorizationChecker.class), new ObjectMapper());
        CreateBacktestRequest base = requestWithBenchmark(null);
        CreateBacktestRequest input = new CreateBacktestRequest(
                base.strategyVersionId(), base.parameters(), List.of(),
                new CreateBacktestRequest.Dataset(primary.id(), primary.version(), primary.manifestHash(), "hfq"),
                base.dateRange(),
                base.initialCapital(), null, null, null, "qwesdk_callback_v1", null,
                Map.of("type", "sw_industry", "industryPath", List.of("电子")),
                List.of(new AuxiliaryDatasetSummary(
                        "industryConstituents", "client-spoof", "forged", "sha256:" + "0".repeat(64),
                        "sha256:" + "0".repeat(64),
                        Map.of("start", "1900-01-01", "end", "2099-12-31"), "ready", false,
                        Map.of("industryConstituents", "qv_spoofed"))));
        when(repository.findByIdempotencyKey("user-1", "idem-auxiliary")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-auxiliary", input);

        assertThat(response.requestSnapshot()).containsEntry("stockPool", Map.of(
                "type", "sw_industry", "industryPath", List.of("电子")));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> auxiliaryComponents =
                (List<Map<String, Object>>) response.requestSnapshot().get("auxiliaryComponents");
        assertThat(auxiliaryComponents).extracting(component -> component.get("role"))
                .containsExactlyInAnyOrder("industryClassification", "industryConstituents");
        assertThat(auxiliaryComponents).allSatisfy(component -> {
            assertThat(component).containsEntry("id", "cn-sw-industry")
                    .containsEntry("version", industry.version())
                    .containsEntry("manifestHash", industry.manifestHash());
        });
        @SuppressWarnings("unchecked")
        Map<String, Object> frozenDataset =
                (Map<String, Object>) response.requestSnapshot().get("dataset");
        assertThat(frozenDataset)
                .containsEntry("auxiliaryComponents", response.requestSnapshot().get("auxiliaryComponents"));
    }

    @Test
    void retryRestoresTheFrozenAuxiliaryVersionAndStockPool() {
        Map<String, Object> auxiliary = Map.of(
                "role", "indexConstituents",
                "id", "cn-index-daily",
                "version", "2026-10-29",
                "manifestHash", "sha256:" + "b".repeat(64),
                "coverage", Map.of("start", "2010-01-01", "end", "2026-10-29"),
                "qualityStatus", "ready",
                "pointInTime", false);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("strategyVersionId", "sv-1");
        snapshot.put("parameters", Map.of());
        snapshot.put("symbols", List.of());
        snapshot.put("stockPool", Map.of("type", "index", "indexName", "沪深300"));
        snapshot.put("auxiliaryComponents", List.of(auxiliary));
        snapshot.put("dataset", Map.of(
                "id", "cn-stock-daily", "version", "2026-08-11",
                "manifestHash", "sha256:manifest", "adjustmentMode", "后复权",
                "auxiliaryComponents", List.of(auxiliary)));
        snapshot.put("dateRange", Map.of("start", "2024-01-01", "end", "2024-01-02"));
        snapshot.put("initialCapital", "100");
        snapshot.put("benchmark", "000300.SH");
        BacktestRunSnapshot failed = new BacktestRunSnapshot(
                "bt_aux", "user-1", "sv-1", BacktestRunStatus.FAILED, 100, "failed",
                "bt_aux-idem", snapshot, OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForOwner("bt_aux", "user-1")).thenReturn(Optional.of(failed));
        when(repository.findByIdempotencyKey("user-1", "retry-aux")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.retry("user-1", "bt_aux", "retry-aux");

        ArgumentCaptor<BacktestRunSnapshot> captor = ArgumentCaptor.forClass(BacktestRunSnapshot.class);
        verify(repository).insert(captor.capture());
        assertThat(captor.getValue().requestSnapshot()).containsEntry("stockPool", snapshot.get("stockPool"));
        assertThat(captor.getValue().requestSnapshot()).containsEntry("auxiliaryComponents", List.of());
    }

    private static CreateBacktestRequest callbackRequest(String adjustmentMode, String executionAdjustmentMode) {
        CreateBacktestRequest base = request();
        return new CreateBacktestRequest(
                base.strategyVersionId(), base.parameters(), base.symbols(),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", "sha256:manifest", adjustmentMode),
                base.dateRange(), base.initialCapital(), base.benchmark(), base.costModelVersionId(),
                base.riskRuleSetVersionId(), "qwesdk_callback_v1", executionAdjustmentMode);
    }

    @Test
    void allowsOptionalCostAndRiskVersionsToBeAbsent() {
        CreateBacktestRequest input = request();
        CreateBacktestRequest optionalVersions = new CreateBacktestRequest(
                input.strategyVersionId(), input.parameters(), input.dataset(), input.dateRange(),
                input.initialCapital(), input.benchmark(), null, null);
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.create("user-1", "idem-123", optionalVersions);

        assertThat(response.requestSnapshot()).containsEntry("costModelVersionId", null);
        assertThat(response.requestSnapshot()).containsEntry("riskRuleSetVersionId", null);
    }

    @Test
    void writesSubmitRequestedOutboxEventWithRunSnapshot() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        BacktestRunService outboxService = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        outboxService.create("user-1", "idem-123", request());

        verify(outbox).insert(argThat(event -> event.eventType().equals("BACKTEST_SUBMIT_REQUESTED")
                && event.aggregateType().equals("backtest_run")
                && event.aggregateId().startsWith("bt_")));
    }

    @Test
    void replayRequeuesOriginalSubmissionWithoutCreatingOrRewritingTheRun() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        Map<String, Object> snapshot = Map.of("strategyVersionId", "sv-1", "symbols", List.of("000001.SZ"));
        BacktestRunSnapshot queued = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued",
                "idem-original", snapshot, OffsetDateTime.now(ZoneOffset.UTC),
                new BigDecimal("10"), new BigDecimal("10"), 7, OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(Optional.of(queued));
        when(outbox.requeueSubmission("bt_replay")).thenReturn(true);

        BacktestRunResponse response = service.replay("user-1", "bt_replay");

        assertThat(response.runId()).isEqualTo("bt_replay");
        assertThat(response.status()).isEqualTo(BacktestRunStatus.QUEUED);
        assertThat(response.idempotencyKey()).isEqualTo("idem-original");
        assertThat(response.requestSnapshot()).isSameAs(snapshot);
        assertThat(response.quotedPoints()).isEqualByComparingTo("10");
        assertThat(response.heldPoints()).isEqualByComparingTo("10");
        verify(outbox).requeueSubmission("bt_replay");
        verify(repository, never()).insert(any(BacktestRunSnapshot.class));
        verify(repository, never()).markQueued(anyString(), any(ExecutionGatewaySubmission.class));
    }

    @Test
    void replayIsSafeToRequestRepeatedlyForTheSameQueuedRun() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        BacktestRunSnapshot queued = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued",
                "idem-original", Map.of("strategyVersionId", "sv-1"),
                OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(Optional.of(queued));
        when(outbox.requeueSubmission("bt_replay")).thenReturn(true);

        service.replay("user-1", "bt_replay");
        service.replay("user-1", "bt_replay");

        verify(outbox, times(2)).requeueSubmission("bt_replay");
        verify(repository, never()).insert(any(BacktestRunSnapshot.class));
    }

    @Test
    void replayHidesAnotherOwnersRun() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        BacktestRunSnapshot queued = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued",
                "idem-original", Map.of(), OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(Optional.of(queued));

        assertThatThrownBy(() -> service.replay("user-2", "bt_replay"))
                .isInstanceOf(BacktestNotFoundException.class);
        verify(outbox, never()).requeueSubmission(anyString());
    }

    @Test
    void replayRejectsRunThatIsNoLongerQueued() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        BacktestRunSnapshot failed = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.FAILED, 100, "failed",
                "idem-original", Map.of(), OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(Optional.of(failed));

        assertThatThrownBy(() -> service.replay("user-1", "bt_replay"))
                .isInstanceOf(BacktestReplayConflictException.class);
        verify(outbox, never()).requeueSubmission(anyString());
    }

    @Test
    void replayFailsClearlyWhenOriginalSubmissionEventIsMissing() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, new ObjectMapper());
        BacktestRunSnapshot queued = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued",
                "idem-original", Map.of(), OffsetDateTime.now(ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(Optional.of(queued));
        when(outbox.requeueSubmission("bt_replay")).thenReturn(false);

        assertThatThrownBy(() -> service.replay("user-1", "bt_replay"))
                .isInstanceOf(BacktestReplayConflictException.class)
                .hasMessageContaining("原始提交事件不存在");
    }

    @Test
    void onlyOwnerCanReadRun() {
        BacktestRunSnapshot existing = snapshot("bt_existing", "user-1", "idem-123");
        when(repository.findByIdForOwner("bt_existing", "user-2")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get("bt_existing", "user-2"))
                .isInstanceOf(BacktestNotFoundException.class);
    }

    @Test
    void createsRunWithServerQuoteAndSinglePointsHold() {
        service = new BacktestRunService(repository, null, null, null, null, quoteService, points, new ObjectMapper());
        BacktestQuote quote = new BacktestQuote(new BigDecimal("10.0000"), new BigDecimal("50"),
                new BigDecimal("2"), 7, OffsetDateTime.now(ZoneOffset.UTC),
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5), Map.of("basePoints", 10), Map.of());
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(quoteService.quoteAfterAdmission("user-1", request())).thenReturn(quote);
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(points.hold(anyString(), anyString(), eq(new BigDecimal("10.0000"))))
                .thenAnswer(invocation -> new PointsHold("pts_user-1", invocation.getArgument(1),
                        new BigDecimal("10.0000"), new BigDecimal("40"), new BigDecimal("12"),
                        "BACKTEST_HOLD:" + invocation.getArgument(1)));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.quotedPoints()).isEqualByComparingTo("10");
        assertThat(response.heldPoints()).isEqualByComparingTo("10");
        assertThat(response.pricingPolicyVersion()).isEqualTo(7);
        verify(points).hold(anyString(), anyString(), eq(new BigDecimal("10.0000")));
    }

    @Test
    void rejectsInsufficientPointsBeforeWritingRun() {
        service = new BacktestRunService(repository, null, null, null, null, quoteService, points, new ObjectMapper());
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(quoteService.quoteAfterAdmission("user-1", request())).thenReturn(new BacktestQuote(
                new BigDecimal("10"), new BigDecimal("3"), BigDecimal.ZERO, 1,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5), Map.of(), Map.of()));

        assertThatThrownBy(() -> service.create("user-1", "idem-123", request()))
                .isInstanceOf(PointsInsufficientException.class);
        verify(repository, never()).insert(any());
        verify(points, never()).hold(anyString(), anyString(), any());
    }

    @Test
    void reservesQuotaAfterRunInsertInTheSameUseCase() {
        BacktestQuotaService quota = mock(BacktestQuotaService.class);
        service = new BacktestRunService(repository, null, null, null, null, quoteService, points, quota, new ObjectMapper());
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(Optional.empty());
        when(quoteService.quoteAfterAdmission("user-1", request())).thenReturn(new BacktestQuote(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 1,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5), Map.of(), Map.of()));
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(quota.reserve(anyString(), anyString())).thenReturn(
                new BacktestQuotaReservation("bt_1", java.time.LocalDate.now(), 2, 3, 1, 1));
        when(points.hold(anyString(), anyString(), any(BigDecimal.class))).thenReturn(
                new PointsHold("pts_user-1", "bt_1", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "BACKTEST_HOLD:bt_1"));

        BacktestRunResponse response = service.create("user-1", "idem-123", request());

        assertThat(response.status()).isEqualTo(BacktestRunStatus.CREATED);
        verify(quota).reserve(eq("user-1"), startsWith("bt_"));
    }

    @Test
    void retriesTerminalRunFromImmutableSnapshotAndLinksParent() {
        BacktestRunSnapshot failed = terminalSnapshot("bt_failed", "user-1", BacktestRunStatus.FAILED, 0);
        when(repository.findByIdForOwner("bt_failed", "user-1")).thenReturn(Optional.of(failed));
        when(repository.findByIdempotencyKey("user-1", "retry-key")).thenReturn(Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestRunResponse response = service.retry("user-1", "bt_failed", "retry-key");

        assertThat(response.status()).isEqualTo(BacktestRunStatus.CREATED);
        assertThat(response.parentRunId()).isEqualTo("bt_failed");
        assertThat(response.retryNo()).isEqualTo(1);
        assertThat(response.requestSnapshot()).containsEntry("strategyVersionId", "sv-1");
        ArgumentCaptor<BacktestRunSnapshot> captor = ArgumentCaptor.forClass(BacktestRunSnapshot.class);
        verify(repository).insert(captor.capture());
        BacktestRunSnapshot retried = captor.getValue();
        assertThat(retried.parentRunId()).isEqualTo("bt_failed");
        assertThat(retried.retryNo()).isEqualTo(1);
        assertThat(retried.requestSnapshot()).containsEntry("strategyVersionId", "sv-1");
        assertThat(retried.requestSnapshot().get("dataset")).isEqualTo(
                Map.of("id", "data", "version", "v1", "manifestHash", "sha256:manifest",
                        "adjustmentMode", "hfq", "auxiliaryComponents", List.of()));
        assertThat(retried.requestSnapshot().get("dateRange").toString())
                .contains("2024-01-01", "2024-01-02");
        assertThat(retried.requestSnapshot().get("parameters")).isEqualTo(failed.requestSnapshot().get("parameters"));
    }

    @Test
    void rejectsRetryForNonTerminalRun() {
        BacktestRunSnapshot running = terminalSnapshot("bt_running", "user-1", BacktestRunStatus.RUNNING, 0);
        when(repository.findByIdForOwner("bt_running", "user-1")).thenReturn(Optional.of(running));

        assertThatThrownBy(() -> service.retry("user-1", "bt_running", "retry-key"))
                .isInstanceOf(BacktestRetryConflictException.class);
        verify(repository, never()).insert(any());
    }

    @Test
    void retryIsIdempotentByClientKey() {
        BacktestRunSnapshot existing = terminalSnapshot("bt_retry", "user-1", BacktestRunStatus.CREATED, 1);
        when(repository.findByIdempotencyKey("user-1", "retry-key")).thenReturn(Optional.of(existing));

        BacktestRunResponse response = service.retry("user-1", "bt_failed", "retry-key");

        assertThat(response.runId()).isEqualTo("bt_retry");
        verify(repository, never()).findByIdForOwner(anyString(), anyString());
        verify(repository, never()).insert(any());
    }

    private static CreateBacktestRequest request() {
        return new CreateBacktestRequest(
                "sv-1", Map.of("shortWindow", 5, "longWindow", 20),
                List.of("000001.SZ", "600000.SH"),
                new CreateBacktestRequest.Dataset("cn-stock-daily", "2026-08-11", "sha256:manifest", "后复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                new BigDecimal("100000"), "000300.SH", "cm-1", "rr-1");
    }

    private static CreateBacktestRequest requestWithBenchmark(String benchmark) {
        CreateBacktestRequest base = request();
        return new CreateBacktestRequest(
                base.strategyVersionId(), base.parameters(), base.symbols(), base.dataset(), base.dateRange(),
                base.initialCapital(), benchmark, base.costModelVersionId(), base.riskRuleSetVersionId());
    }

    private static BacktestRunSnapshot snapshot(String id, String owner, String idempotencyKey) {
        return new BacktestRunSnapshot(
                id, owner, "sv-1", BacktestRunStatus.CREATED, 0, null, idempotencyKey,
                Map.of("strategyVersionId", "sv-1"), OffsetDateTime.now(ZoneOffset.UTC));
    }

    private static DatasetVersionRecord primaryDataset() {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", "cn-stock-daily");
        manifest.put("releaseVersion", "2026-10-30");
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", List.of("none", "qfq", "hfq"));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        manifest.put("capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false));
        manifest.put("components", Map.of("daily", Map.of("database", "default", "tables", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"))));
        manifest.put("sourceCutoffs", Map.of("stock_daily", "1"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(
                        "none", "qv_cn_stock_daily_stock_daily_v",
                        "qfq", "qv_cn_stock_daily_stock_daily_qfq_v",
                        "hfq", "qv_cn_stock_daily_stock_daily_hfq_v"),
                "auxiliary", Map.of()));
        String hash = ManifestHashing.sha256(manifest, new ObjectMapper());
        return new DatasetVersionRecord(
                "cn-stock-daily", "2026-10-30", hash, "hfq",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"), "ready", "ready",
                "v2", manifest, Map.of(), LocalDate.parse("2026-10-30"),
                LocalDate.parse("2026-10-30"), Map.of(), "versioned_view");
    }

    /** 组合数据集：冻结主行情成员引用，本身没有行情表。 */
    private static DatasetVersionRecord bundleDataset() {
        DatasetVersionRecord primary = primaryDataset();
        Map<String, Object> member = new LinkedHashMap<>();
        member.put("datasetId", primary.id());
        member.put("version", primary.version());
        member.put("manifestHash", primary.manifestHash());
        member.put("role", "primaryStockDaily");
        member.put("required", true);
        member.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        member.put("qualityStatus", "ready");
        member.put("storageMode", "current_view");
        member.put("market", "CN_A_SHARE");

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "dataset_bundle");
        manifest.put("schemaVersion", "dataset-bundle-v1");
        manifest.put("datasetId", "cn-all-in-one");
        manifest.put("releaseVersion", "2026-11-05-b1");
        manifest.put("storageMode", "bundle");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("qualityStatus", "ready");
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        manifest.put("marketSelection", Map.of(
                "CN_A_SHARE", "cn-stock-daily", "CN_A_ETF", "cn-etf-daily"));
        manifest.put("members", List.of(member));
        String hash = ManifestHashing.sha256Excluding(manifest, "bundleHash", new ObjectMapper());
        manifest.put("bundleHash", hash);
        return new DatasetVersionRecord(
                "cn-all-in-one", "2026-11-05-b1", hash, "hfq",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"), "ready", "ready",
                "dataset-bundle-v1", manifest, null,
                LocalDate.parse("2026-10-30"), LocalDate.parse("2026-10-30"),
                Map.of("financials", true, "indexConstituents", false), "bundle", "全部数据集");
    }

    private static DatasetVersionRecord industryDataset() {
        List<String> tables = List.of("sw_industry_data_v", "sw_industry_stocks_v", "sw_index_v");
        List<Map<String, Object>> objects = tables.stream().map(name -> Map.<String, Object>of(
                "name", name,
                "objectType", "view",
                "engine", "View",
                "columns", List.of(),
                "ddl", "CREATE VIEW default." + name + " AS SELECT 1",
                "ddlHash", "sha256:" + "1".repeat(64),
                "semanticRole", "industry",
                "pointInTimeSafe", false,
                "limitations", List.of())).toList();
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", "cn-sw-industry");
        manifest.put("releaseVersion", "2026-10-30");
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("coverage", Map.of("start", "2010-01-01", "end", "2026-10-30"));
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("components", Map.of("industry", Map.of("database", "default", "tables", tables)));
        manifest.put("sourceCutoffs", Map.of("sw_industry_data", "1"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of(
                        "industryClassification", "qv_cn_sw_industry_sw_industry_data_v",
                        "industryConstituents", "qv_cn_sw_industry_sw_industry_stocks_v",
                        "industryIndex", "qv_cn_sw_industry_sw_index_v")));
        manifest.put("structureCatalog", Map.of(
                "database", "default", "objects", objects, "catalogHash", "sha256:" + "2".repeat(64)));
        String hash = ManifestHashing.sha256(manifest, new ObjectMapper());
        return new DatasetVersionRecord(
                "cn-sw-industry", "2026-10-30", hash, "none",
                LocalDate.parse("2010-01-01"), LocalDate.parse("2026-10-30"), "ready", "ready",
                "v2", manifest, Map.of(), LocalDate.parse("2026-10-30"),
                LocalDate.parse("2026-10-30"), Map.of(), "versioned_view");
    }

    private static BacktestRunSnapshot terminalSnapshot(String id, String owner,
                                                        BacktestRunStatus status, int retryNo) {
        Map<String, Object> snapshot = Map.of(
                "strategyVersionId", "sv-1",
                "parameters", Map.of("shortWindow", 5),
                "symbols", List.of("000001.SZ"),
                "dataset", Map.of("id", "data", "version", "v1",
                        "manifestHash", "sha256:manifest", "adjustmentMode", "后复权"),
                "dateRange", Map.of("start", "2024-01-01", "end", "2024-01-02"),
                "initialCapital", "100",
                "benchmark", "000300.SH",
                "costModelVersionId", "cm-1",
                "riskRuleSetVersionId", "rr-1");
        return new BacktestRunSnapshot(id, owner, "sv-1", status,
                status == BacktestRunStatus.CREATED ? 0 : 100, null, id + "-idem", snapshot,
                OffsetDateTime.now(ZoneOffset.UTC), BigDecimal.ZERO, BigDecimal.ZERO, 0, null,
                retryNo == 0 ? null : "bt_failed", retryNo);
    }
}
