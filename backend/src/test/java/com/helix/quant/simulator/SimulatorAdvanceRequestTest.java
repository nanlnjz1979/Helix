package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestCatalogRepository;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulatorAdvanceRequestTest {
    @Mock SimulatorDayAdvanceRepository advances;
    @Mock SimulatorSessionRepository sessions;
    @Mock SimulatorLedgerRepository ledger;
    @Mock SimulatorGatewayClient gateway;
    @Mock BacktestCatalogRepository catalog;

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
        verify(gateway).submitSimDay(anyString(), spec.capture(), eq("sims_1:2026-10-08"));
        assertThat(spec.getValue()).containsEntry("tradeDate", "2026-10-08");
        assertThat(spec.getValue()).containsEntry("expectedPortfolioStateVersion", 0L);
        assertThat(response.id()).startsWith("simadv_");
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
        when(advances.requeueFailed(eq("simadv_failed"), any(), eq(0L))).thenAnswer(invocation -> {
            stored.set(new SimulatorDayAdvanceRecord(
                    failed.id(), failed.sessionId(), failed.tradeDate(), "QUEUED",
                    failed.idempotencyKey(), invocation.getArgument(1), null, null, null, Map.of(),
                    invocation.getArgument(2), null, failed.createdAt(), null));
            return stored.get();
        });
        when(gateway.submitSimDay(eq("simadv_failed"), any(), eq("sims_1:2026-10-08")))
                .thenReturn(new ExecutionGatewaySubmission("gw_retry", "celery_retry", "sim"));

        SimulatorAdvanceResponse response = service.requestAdvance("owner-1", "sims_1",
                new CreateSimulatorAdvanceRequest(null));

        assertThat(response.id()).isEqualTo("simadv_failed");
        assertThat(response.status()).isEqualTo("RUNNING");
        verify(advances, never()).insert(any());
        verify(gateway).submitSimDay(eq("simadv_failed"), any(), eq("sims_1:2026-10-08"));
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
        verify(gateway).submitSimDay(anyString(), spec.capture(), eq("sims_1:2026-10-09"));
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
        verify(gateway).submitSimDay(anyString(), spec.capture(), eq("sims_1:2026-10-08"));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = (Map<String, Object>) spec.getValue().get("dataset");
        assertThat(dataset).containsEntry("version", "1");
    }

    private DatasetVersionRecord datasetVersion(String id, String version, LocalDate latestComplete) {
        // v2 完整 Manifest：投影时会被裁成执行投影，Worker 不接受完整形状。
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("manifestHash", "sha256:" + version);
        manifest.put("rowCounts", Map.of("stock_daily", 1));
        return new DatasetVersionRecord(id, version, "sha256:" + version, "hfq",
                LocalDate.of(2024, 1, 1), latestComplete, "ready", "ready", "v2",
                manifest, Map.of(), latestComplete, latestComplete,
                Map.of(), "versioned_view", "A股");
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
