package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.List;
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
                .isEqualTo("1.0.75");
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
        when(quoteService.quote("user-1", request())).thenReturn(quote);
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
        when(quoteService.quote("user-1", request())).thenReturn(new BacktestQuote(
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
        when(quoteService.quote("user-1", request())).thenReturn(new BacktestQuote(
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
                Map.of("id", "data", "version", "v1", "manifestHash", "sha256:manifest", "adjustmentMode", "hfq"));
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

    private static BacktestRunSnapshot snapshot(String id, String owner, String idempotencyKey) {
        return new BacktestRunSnapshot(
                id, owner, "sv-1", BacktestRunStatus.CREATED, 0, null, idempotencyKey,
                Map.of("strategyVersionId", "sv-1"), OffsetDateTime.now(ZoneOffset.UTC));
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
