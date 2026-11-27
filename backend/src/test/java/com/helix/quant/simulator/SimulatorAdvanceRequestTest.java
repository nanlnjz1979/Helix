package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.backtest.BacktestCatalogRepository;
import com.helix.quant.backtest.BacktestRunRepository;
import com.helix.quant.backtest.BacktestRunSnapshot;
import com.helix.quant.backtest.BacktestRunStatus;
import com.helix.quant.backtest.DatasetVersionRecord;
import com.helix.quant.backtest.ExecutionGatewaySubmission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class SimulatorAdvanceRequestTest {
    @Mock SimulatorDayAdvanceRepository advances;
    @Mock SimulatorSessionRepository sessions;
    @Mock SimulatorLedgerRepository ledger;
    @Mock SimulatorGatewayClient gateway;
    @Mock BacktestCatalogRepository catalog;
    @Mock BacktestRunRepository backtests;

    private SimulatorAdvanceService service;
    private final AtomicReference<SimulatorDayAdvanceRecord> stored = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);
        service = new SimulatorAdvanceService(advances, sessions, ledger, gateway, null,
                new SimulatorRiskEvaluator(), null, clock, catalog);
        lenient().when(advances.insert(any())).thenAnswer(invocation -> {
            SimulatorDayAdvanceRecord record = invocation.getArgument(0);
            stored.set(record);
            return record;
        });
        lenient().when(advances.findById(anyString())).thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        lenient().doAnswer(invocation -> {
            SimulatorDayAdvanceRecord current = stored.get();
            if (current != null) {
                stored.set(new SimulatorDayAdvanceRecord(
                        current.id(), current.sessionId(), current.tradeDate(), "RUNNING",
                        current.idempotencyKey(), current.request(), current.gatewayRequestId(),
                        current.celeryTaskId(), current.errorCode(), current.resultSummary(),
                        current.portfolioStateVersionBefore(), current.portfolioStateVersionAfter(),
                        current.createdAt(), current.finishedAt()));
            }
            return null;
        }).when(advances).markRunning(anyString());
        lenient().doAnswer(invocation -> {
            SimulatorDayAdvanceRecord current = stored.get();
            if (current != null) {
                stored.set(new SimulatorDayAdvanceRecord(
                        current.id(), current.sessionId(), current.tradeDate(), current.status(),
                        current.idempotencyKey(), current.request(), invocation.getArgument(1),
                        invocation.getArgument(2), current.errorCode(), current.resultSummary(),
                        current.portfolioStateVersionBefore(), current.portfolioStateVersionAfter(),
                        current.createdAt(), current.finishedAt()));
            }
            return null;
        }).when(advances).attachGateway(anyString(), anyString(), anyString());
    }

    @Test
    void requestAdvanceSubmitsSimDaySpecToGateway() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(runningSession()));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        assertThat(response.status()).isEqualTo("RUNNING");
        assertThat(response.gatewayRequestId()).isEqualTo("gw_1");
        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(),
                argThat(key -> key.startsWith("sims_1:2026-10-08:sha256:")));
        assertThat(spec.getValue()).containsEntry("tradeDate", "2026-10-08");
        assertThat(spec.getValue()).containsEntry("expectedPortfolioStateVersion", 0L);
        assertThat(response.id()).startsWith("simadv_");
    }

    @Test
    void requestAdvancePersistsGatewaySubmissionErrorMessageForTheUi() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(runningSession()));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("Execution Gateway 尚未配置"))
                .when(gateway).submitSimDay(anyString(), any(), anyString());

        service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        verify(advances).markFailed(anyString(), eq("GATEWAY_SUBMIT_FAILED"),
                argThat(summary -> "GATEWAY_SUBMIT_FAILED".equals(summary.get("errorCode"))
                        && "Execution Gateway 尚未配置".equals(summary.get("errorMessage"))));
    }

    @Test
    void requestAdvanceRetriesFailedSameTradeDateWithoutInsert() {
        SimulatorDayAdvanceRecord failed = new SimulatorDayAdvanceRecord(
                "simadv_failed", "sims_1", LocalDate.of(2026, 10, 8), "FAILED",
                "sims_1:2026-10-08", Map.of(), "gw_old", "celery_old", "GATEWAY_SUBMIT_FAILED",
                Map.of("message", "404"), 0L, null,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        stored.set(failed);
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(runningSession()));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.of(failed));
        stubRequeueFailed(failed);
        when(gateway.submitSimDay(eq("simadv_failed"), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_retry", "celery_retry", "sim"));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        assertThat(response.id()).isEqualTo("simadv_failed");
        assertThat(response.status()).isEqualTo("RUNNING");
        verify(advances, never()).insert(any());
        ArgumentCaptor<String> persistedKey = ArgumentCaptor.forClass(String.class);
        verify(advances).requeueFailed(eq("simadv_failed"), any(), persistedKey.capture(), eq(0L));
        ArgumentCaptor<String> submittedKey = ArgumentCaptor.forClass(String.class);
        verify(gateway).submitSimDay(eq("simadv_failed"), any(), submittedKey.capture());
        assertThat(submittedKey.getValue())
                .startsWith("sims_1:2026-10-08:sha256:")
                .isNotEqualTo(failed.idempotencyKey())
                .isEqualTo(persistedKey.getValue());
    }

    @Test
    void failedRetryReusesDigestKeyWhenRebuiltRequestIsUnchanged() {
        SimulatorDayAdvanceRecord failed = failedAdvance();
        stored.set(failed);
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(runningSession()));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.of(failed));
        stubRequeueFailed(failed);
        when(gateway.submitSimDay(eq("simadv_failed"), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_retry", "celery_retry", "sim"));

        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));
        stored.set(failed);
        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(gateway, times(2)).submitSimDay(eq("simadv_failed"), any(), keys.capture());
        assertThat(keys.getAllValues()).hasSize(2);
        assertThat(keys.getAllValues().get(0)).isEqualTo(keys.getAllValues().get(1));
    }

    @Test
    void failedRetryChangesDigestKeyWhenRebuiltRequestChanges() {
        SimulatorDayAdvanceRecord failed = failedAdvance();
        SimulatorSessionRecord original = runningSession();
        SimulatorSessionRecord changed = withPortfolioState(original,
                portfolioState("99999.00"));
        stored.set(failed);
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(original), Optional.of(changed));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.of(failed));
        stubRequeueFailed(failed);
        when(gateway.submitSimDay(eq("simadv_failed"), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_retry", "celery_retry", "sim"));

        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));
        stored.set(failed);
        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(gateway, times(2)).submitSimDay(eq("simadv_failed"), any(), keys.capture());
        assertThat(keys.getAllValues()).hasSize(2);
        assertThat(keys.getAllValues().get(0))
                .startsWith("sims_1:2026-10-08:sha256:")
                .isNotEqualTo(keys.getAllValues().get(1));
    }

    @Test
    void requestAdvanceReturnsInFlightSameTradeDate() {
        SimulatorDayAdvanceRecord running = new SimulatorDayAdvanceRecord(
                "simadv_running", "sims_1", LocalDate.of(2026, 10, 8), "RUNNING",
                "sims_1:2026-10-08", Map.of(), "gw_1", "celery_1", null, Map.of(), 0L, null,
                OffsetDateTime.now(ZoneOffset.UTC), null);
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(runningSession()));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.of(running));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        assertThat(response.id()).isEqualTo("simadv_running");
        assertThat(response.status()).isEqualTo("RUNNING");
        verify(advances, never()).insert(any());
        verify(gateway, never()).submitSimDay(anyString(), any(), anyString());
    }

    @Test
    void requestAdvanceRejectsWhenNotRunning() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(
                session("CREATED", null)));

        assertThatThrownBy(() -> service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("RUNNING");
        verify(gateway, never()).submitSimDay(anyString(), any(), anyString());
    }

    @Test
    void plannedCatchUpDatesMatchTheWeekdayResolverAndBoundThePlan() {
        assertThat(service.plannedCatchUpDates(runningSession(), 20))
                .containsExactly(LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 9));
    }

    @Test
    void requestAdvanceMergesSourceParametersPerKeyAndUsesCoverageClampedAbsoluteWarmup() {
        Map<String, Object> sourceParameters = new LinkedHashMap<>();
        sourceParameters.put("beforeStartDays", 180);
        sourceParameters.put("sector", "source");
        sourceParameters.put("holdDays", 5);
        Map<String, Object> sourceExtraction = new LinkedHashMap<>();
        sourceExtraction.put("northbound", false);
        sourceExtraction.put("financial", true);
        Map<String, Object> sourceSnapshot = new LinkedHashMap<>();
        sourceSnapshot.put("parameters", sourceParameters);
        sourceSnapshot.put("dataExtraction", sourceExtraction);
        sourceSnapshot.put("dateRange", Map.of("start", "2026-01-01", "end", "2026-09-30"));
        when(backtests.findById("bt_1")).thenReturn(Optional.of(new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "done", "idem",
                sourceSnapshot, OffsetDateTime.now(ZoneOffset.UTC))));
        Map<String, Object> sessionParameters = Map.of("sector", "session");
        Map<String, Object> sessionExtraction = Map.of("northbound", true);
        Map<String, Object> dataset = Map.of(
                "id", "V", "latestCompleteTradingDate", "2026-10-09",
                "coverageStart", "2025-09-01", "coverageEnd", "2026-10-09");
        SimulatorSessionRecord session = strategySession("RUNNING", null, dataset,
                sessionParameters, sessionExtraction, LocalDate.of(2026, 1, 1));
        SimulatorAdvanceService sourceAware = sourceAwareService();
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        sourceAware.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(), anyString());
        assertThat(spec.getValue()).containsEntry("warmupDays", 402);
        @SuppressWarnings("unchecked")
        Map<String, Object> parameters = (Map<String, Object>) spec.getValue().get("parameters");
        assertThat(parameters).containsEntry("beforeStartDays", 180)
                .containsEntry("sector", "session")
                .containsEntry("holdDays", 5);
        @SuppressWarnings("unchecked")
        Map<String, Object> extraction = (Map<String, Object>) spec.getValue().get("dataExtraction");
        assertThat(extraction).containsEntry("northbound", true)
                .containsEntry("financial", true);
        assertThat(sourceParameters).containsEntry("sector", "source").containsEntry("holdDays", 5);
        assertThat(sourceExtraction).containsEntry("northbound", false);
    }

    @Test
    void requestAdvanceAcceptsStringBeforeStartDaysAndFallsBackFromInvalidSessionValue() {
        when(backtests.findById("bt_1")).thenReturn(Optional.of(new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "done", "idem",
                Map.of("parameters", Map.of("beforeStartDays", 180),
                        "dateRange", Map.of("start", "2026-05-30")),
                OffsetDateTime.now(ZoneOffset.UTC))));
        Map<String, Object> dataset = Map.of("id", "V", "latestCompleteTradingDate", "2026-10-09");
        SimulatorSessionRecord stringSession = strategySession("RUNNING", null, dataset,
                Map.of("beforeStartDays", "30"), Map.of(), LocalDate.of(2026, 5, 30));
        SimulatorSessionRecord invalidSession = strategySession("RUNNING", null, dataset,
                Map.of("beforeStartDays", "invalid"), Map.of(), LocalDate.of(2026, 5, 30));
        SimulatorAdvanceService sourceAware = sourceAwareService();
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(stringSession), Optional.of(invalidSession));
        when(advances.findBySessionAndTradeDate(anyString(), any())).thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        sourceAware.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));
        sourceAware.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway, times(2)).submitSimDay(anyString(), spec.capture(), anyString());
        assertThat(spec.getAllValues().get(0)).containsEntry("warmupDays", 161);
        assertThat(spec.getAllValues().get(1)).containsEntry("warmupDays", 311);
        @SuppressWarnings("unchecked")
        Map<String, Object> firstParameters =
                (Map<String, Object>) spec.getAllValues().get(0).get("parameters");
        assertThat(firstParameters).containsEntry("beforeStartDays", 30);
        @SuppressWarnings("unchecked")
        Map<String, Object> fallbackParameters =
                (Map<String, Object>) spec.getAllValues().get(1).get("parameters");
        assertThat(fallbackParameters).containsEntry("beforeStartDays", 180);
    }

    @Test
    void consecutiveAdvancesKeepTheSameAbsoluteWarmupAnchor() {
        when(backtests.findById("bt_1")).thenReturn(Optional.of(new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "done", "idem",
                Map.of("parameters", Map.of("beforeStartDays", "180"),
                        "dateRange", Map.of("start", "2026-05-30")),
                OffsetDateTime.now(ZoneOffset.UTC))));
        Map<String, Object> dataset = Map.of("id", "V", "latestCompleteTradingDate", "2026-10-09");
        SimulatorSessionRecord session = strategySession("RUNNING", null, dataset,
                Map.of(), Map.of(), null);
        SimulatorAdvanceService sourceAware = sourceAwareService();
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session));
        when(advances.findBySessionAndTradeDate(anyString(), any())).thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        sourceAware.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(LocalDate.of(2026, 10, 8)));
        sourceAware.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(LocalDate.of(2026, 10, 9)));

        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway, times(2)).submitSimDay(anyString(), spec.capture(), anyString());
        assertThat(spec.getAllValues().get(0)).containsEntry("warmupDays", 311);
        assertThat(spec.getAllValues().get(1)).containsEntry("warmupDays", 312);
    }

    @Test
    void requestAdvanceIgnoresMalformedCoverageDates() {
        Map<String, Object> dataset = Map.of(
                "id", "V", "coverageStart", "not-a-date", "coverageEnd", "definitely-not-a-date");
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(sessionWithDataset("RUNNING", null, dataset)));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        verify(gateway).submitSimDay(anyString(), any(), anyString());
    }

    @Test
    void requestAdvanceFollowsNewestReadyDatasetVersion() {
        // 会话冻结在旧版本 V@1（最新完整日 2026-10-08）；
        // 数据已发布新版本 V@2（最新完整日 2026-10-09）。
        // 推进应使用新版本：上限放宽到 10-09，且提交给 Worker 的 dataset 载荷换成新版本。
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session("RUNNING", LocalDate.of(2026, 10, 8), "1")));
        when(catalog.findLatestReadyDataset("V")).thenReturn(Optional.of(datasetVersion("V", "2",
                LocalDate.of(2026, 10, 9))));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 9)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        // 会话已推进到 10-08，下一交易日是 10-09；旧版本上限只到 10-08，本来会被拦下。
        assertThat(response.tradeDate()).isEqualTo(LocalDate.of(2026, 10, 9));
        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(),
                argThat(key -> key.startsWith("sims_1:2026-10-09:sha256:")));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) spec.getValue().get("dataset");
        assertThat(dataset).containsEntry("version", "2");
        assertThat(dataset).containsEntry("latestCompleteTradingDate", "2026-10-09");
        // Worker 按 manifest 里的 executionMappings 解析行情视图，manifest 必须整体换新
        @SuppressWarnings("unchecked")
        Map<String, Object> manifest = (Map<String, Object>) dataset.get("manifest");
        assertThat(manifest).containsEntry("releaseVersion", "2");
        // Worker 只接受 v2 安全执行投影：完整 Manifest 会被 QWeSDK 拒收
        assertThat(manifest).containsKey("projectionVersion");
        assertThat(manifest).containsEntry("sourceManifestHash", "sha256:2");
    }

    @Test
    void requestAdvanceRebuildsVersionedBaseAuxiliaryProjectionForLegacySession() {
        Map<String, Object> oldAuxiliary = legacyAuxiliaryComponent();
        Map<String, Object> pinnedDataset = new LinkedHashMap<>();
        pinnedDataset.put("id", "V");
        pinnedDataset.put("version", "1");
        pinnedDataset.put("auxiliaryComponents", List.of(oldAuxiliary));
        SimulatorSessionRecord session = sessionWithDataset("RUNNING", null, pinnedDataset);

        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session));
        when(catalog.findLatestReadyDataset("V")).thenReturn(Optional.of(datasetVersion(
                "V", "2", LocalDate.of(2026, 10, 9), "current_view")));
        when(catalog.findDatasetVersion("cn-index-daily", "2026-11-06-v2"))
                .thenReturn(Optional.of(auxiliaryVersion(
                        "cn-index-daily", "2026-11-06-v2", "index_daily",
                        Map.of("index_daily", "20261106"))));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(),
                argThat(key -> key.startsWith("sims_1:2026-10-08:sha256:")));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) spec.getValue().get("dataset");
        @SuppressWarnings("unchecked")
        Map<String, Object> primaryManifest = (Map<String, Object>) dataset.get("manifest");
        assertThat(primaryManifest).containsEntry("storageMode", "current_view");

        assertThat(dataset.get("auxiliaryComponents")).isInstanceOf(List.class);
        List<?> components = (List<?>) dataset.get("auxiliaryComponents");
        assertThat(components).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> rebuilt = (Map<String, Object>) components.get(0);
        assertThat(rebuilt).containsOnlyKeys(
                "role", "id", "version", "manifestHash", "projectionHash", "coverage",
                "qualityStatus", "pointInTime", "executionMappings", "storageMode", "sourceCutoffs");
        assertThat(rebuilt).containsEntry("storageMode", "versioned_base")
                .containsEntry("manifestHash", "sha256:2026-11-06-v2")
                .containsEntry("executionMappings", Map.of("marketIndexDaily", "index_daily"))
                .containsEntry("sourceCutoffs", Map.of("index_daily", "20261106"));
        @SuppressWarnings("unchecked")
        Map<String, Object> projectionHashInput = new LinkedHashMap<>((Map<String, Object>) rebuilt);
        assertThat(rebuilt.get("projectionHash")).isEqualTo(
                ManifestHashing.sha256Excluding(projectionHashInput, "projectionHash", new ObjectMapper()));

        // 重建只作用于提交副本，不把旧会话或来源回测的冻结快照就地改掉。
        @SuppressWarnings("unchecked")
        Map<String, Object> original =
                (Map<String, Object>) ((List<?>) pinnedDataset.get("auxiliaryComponents")).get(0);
        assertThat(original).isSameAs(oldAuxiliary);
        assertThat(original).containsEntry("storageMode", null).containsEntry("sourceCutoffs", null);
    }

    @Test
    void requestAdvanceReusesAlreadyValidBaseAuxiliaryProjectionIdempotently() {
        Map<String, Object> currentDataset = new LinkedHashMap<>();
        currentDataset.put("id", "V");
        currentDataset.put("version", "2");
        DatasetVersionRecord primary = datasetVersion(
                "V", "2", LocalDate.of(2026, 10, 9), "current_view");
        DatasetVersionRecord auxiliary = auxiliaryVersion(
                "cn-index-daily", "2026-11-06-v2", "index_daily",
                Map.of("index_daily", "20261106"));
        Map<String, Object> component = baseAuxiliaryComponent(auxiliary, "marketIndexDaily");
        currentDataset.put("auxiliaryComponents", List.of(component));

        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(
                sessionWithDataset("RUNNING", null, currentDataset)));
        when(catalog.findLatestReadyDataset("V")).thenReturn(Optional.of(primary));
        when(catalog.findDatasetVersion("cn-index-daily", "2026-11-06-v2"))
                .thenReturn(Optional.of(auxiliary));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        service.requestAdvance("owner-1", "sims_1", new CreateSimulatorAdvanceRequest(null));

        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(),
                argThat(key -> key.startsWith("sims_1:2026-10-08:sha256:")));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) spec.getValue().get("dataset");
        Map<?, ?> rebuilt = (Map<?, ?>) ((List<?>) dataset.get("auxiliaryComponents")).get(0);
        assertThat(rebuilt.get("projectionHash")).isEqualTo(component.get("projectionHash"));
        assertThat(rebuilt).isEqualTo(component);
    }

    @Test
    void requestAdvanceRejectsAuxiliaryMappingOutsideSourceCutoffs() {
        Map<String, Object> pinnedDataset = new LinkedHashMap<>();
        pinnedDataset.put("id", "V");
        pinnedDataset.put("version", "1");
        pinnedDataset.put("auxiliaryComponents", List.of(legacyAuxiliaryComponent()));
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(sessionWithDataset("RUNNING", null, pinnedDataset)));
        when(catalog.findLatestReadyDataset("V")).thenReturn(Optional.of(datasetVersion(
                "V", "2", LocalDate.of(2026, 10, 9), "current_view")));
        when(catalog.findDatasetVersion("cn-index-daily", "2026-11-06-v2"))
                .thenReturn(Optional.of(auxiliaryVersion(
                        "cn-index-daily", "2026-11-06-v2", "index_daily",
                        Map.of("other_table", "20261106"))));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sourceCutoffs");
        verify(gateway, never()).submitSimDay(anyString(), any(), anyString());
    }

    @Test
    void requestAdvanceFallsBackToPinnedVersionWhenNoNewerReadyVersion() {
        // 没有更新版本时退���会话冻结的版本，不应失败。
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session("RUNNING", null, "1")));
        when(catalog.findLatestReadyDataset("V")).thenReturn(Optional.empty());
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(datasetVersion("V", "1",
                LocalDate.of(2026, 10, 8))));
        when(advances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(advances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        assertThat(response.tradeDate()).isEqualTo(LocalDate.of(2026, 10, 8));
        ArgumentCaptor<Map<String, Object>> spec = ArgumentCaptor.forClass(Map.class);
        verify(gateway).submitSimDay(anyString(), spec.capture(),
                argThat(key -> key.startsWith("sims_1:2026-10-08:sha256:")));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) spec.getValue().get("dataset");
        assertThat(dataset).containsEntry("version", "1");
    }

    private DatasetVersionRecord datasetVersion(String id, String version, LocalDate latestComplete) {
        return datasetVersion(id, version, latestComplete, "versioned_view");
    }

    private DatasetVersionRecord datasetVersion(String id, String version, LocalDate latestComplete,
                                                String storageMode) {
        // v2 完整 Manifest：投影时会被裁成执行投影，Worker 不接受完整形状。
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", storageMode);
        manifest.put("manifestHash", "sha256:" + version);
        manifest.put("rowCounts", Map.of("stock_daily", 1));
        return new DatasetVersionRecord(id, version, "sha256:" + version, "hfq",
                LocalDate.of(2024, 1, 1), latestComplete, "ready", "ready", "v2",
                manifest, Map.of(), latestComplete, latestComplete,
                Map.of(), storageMode, "A股");
    }

    private DatasetVersionRecord auxiliaryVersion(String id, String version, String table,
                                                 Map<String, String> sourceCutoffs) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("executionMappings", Map.of("auxiliary", Map.of(
                "marketIndexDaily", table)));
        manifest.put("sourceCutoffs", sourceCutoffs);
        return new DatasetVersionRecord(id, version, "sha256:" + version, "none",
                LocalDate.of(2024, 1, 1), LocalDate.of(2026, 11, 6), "ready", "ready", "v2",
                manifest, Map.of(), LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 6),
                Map.of("indexConstituents", true), "versioned_base", "辅助数据集");
    }

    private Map<String, Object> legacyAuxiliaryComponent() {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("role", "marketIndexDaily");
        component.put("id", "cn-index-daily");
        component.put("version", "2026-11-06-v2");
        component.put("manifestHash", "sha256:old");
        component.put("projectionHash", "sha256:old");
        component.put("coverage", Map.of("start", "2010-01-01", "end", "2026-11-06"));
        component.put("qualityStatus", "ready");
        component.put("pointInTime", false);
        component.put("executionMappings", Map.of("marketIndexDaily", "index_daily"));
        component.put("storageMode", null);
        component.put("sourceCutoffs", null);
        return component;
    }

    private Map<String, Object> baseAuxiliaryComponent(DatasetVersionRecord record, String role) {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("role", role);
        component.put("id", record.id());
        component.put("version", record.version());
        component.put("manifestHash", record.manifestHash());
        component.put("coverage", Map.of("start", "2024-01-01", "end", "2026-11-06"));
        component.put("qualityStatus", "ready");
        component.put("pointInTime", true);
        component.put("executionMappings", Map.of(role, "index_daily"));
        component.put("storageMode", "versioned_base");
        component.put("sourceCutoffs", Map.of("index_daily", "20261106"));
        component.put("projectionHash", ManifestHashing.sha256Excluding(
                component, "projectionHash", new ObjectMapper()));
        return component;
    }

    private SimulatorDayAdvanceRecord failedAdvance() {
        return new SimulatorDayAdvanceRecord(
                "simadv_failed", "sims_1", LocalDate.of(2026, 10, 8), "FAILED",
                "sims_1:2026-10-08", Map.of(), "gw_old", "celery_old", "GATEWAY_SUBMIT_FAILED",
                Map.of("message", "409"), 0L, null,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void stubRequeueFailed(SimulatorDayAdvanceRecord failed) {
        when(advances.requeueFailed(eq("simadv_failed"), any(), anyString(), eq(0L)))
                .thenAnswer(invocation -> {
                    stored.set(new SimulatorDayAdvanceRecord(
                            failed.id(), failed.sessionId(), failed.tradeDate(), "QUEUED",
                            invocation.getArgument(2), invocation.getArgument(1), null, null, null,
                            Map.of(), invocation.getArgument(3), null, failed.createdAt(), null));
                    return stored.get();
                });
    }

    private SimulatorSessionRecord withPortfolioState(SimulatorSessionRecord session,
                                                       Map<String, Object> portfolioState) {
        return new SimulatorSessionRecord(
                session.id(), session.ownerId(), session.strategyVersionId(),
                session.sourceBacktestRunId(), session.status(), session.entryPoint(),
                session.dataset(), session.symbols(), session.costModel(), session.riskRuleSet(),
                session.strategyCode(), session.strategyCodeHash(), session.initialCapital(),
                session.startDate(), session.asofDate(), portfolioState,
                session.portfolioStateVersion(), session.qwesdkVersion(), session.agreementVersion(),
                session.createdAt(), session.updatedAt(), session.sourceStrategyName(),
                session.sourceDateRangeStart(), session.sourceDateRangeEnd(), session.parameters(),
                session.dataExtraction(), session.benchmark(), session.executionAdjustmentMode());
    }

    private Map<String, Object> portfolioState(String cash) {
        return Map.of("schemaVersion", "1.0", "cash", cash, "positions", Map.of(),
                "nextOrderId", 1, "strategyContext", Map.of(),
                "meta", Map.of("capitalBase", "100000"));
    }

    private SimulatorSessionRecord runningSession() {
        return session("RUNNING", null);
    }

    private SimulatorSessionRecord session(String status, LocalDate asof) {
        return session(status, asof, null);
    }

    private SimulatorSessionRecord session(String status, LocalDate asof, String datasetVersion) {
        Map<String, Object> dataset = datasetVersion == null
                ? Map.of("id", "V")
                : Map.of("id", "V", "version", datasetVersion,
                        "latestCompleteTradingDate", "2026-10-08");
        return sessionWithDataset(status, asof, dataset);
    }

    private SimulatorAdvanceService sourceAwareService() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);
        return new SimulatorAdvanceService(advances, sessions, ledger, backtests, gateway, null,
                new SimulatorRiskEvaluator(), null, clock, null);
    }

    private SimulatorSessionRecord strategySession(String status, LocalDate asof,
                                                    Map<String, Object> dataset,
                                                    Map<String, Object> parameters,
                                                    Map<String, Object> dataExtraction,
                                                    LocalDate sourceDateRangeStart) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", status, "qwesdk_callback_v1",
                dataset, List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), asof,
                Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(),
                        "meta", Map.of("capitalBase", "100000")),
                0L, "1.0.14", "sim-agreement-v1",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null,
                sourceDateRangeStart, null, parameters, dataExtraction, null, null);
    }

    private SimulatorSessionRecord sessionWithDataset(String status, LocalDate asof,
                                                       Map<String, Object> dataset) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", status, "qwesdk_callback_v1",
                dataset, List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), asof,
                Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(),
                        "meta", Map.of("capitalBase", "100000")),
                0L, "1.0.14", "sim-agreement-v1",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }
}
