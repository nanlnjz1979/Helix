package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.backtest.BacktestCatalogRepository;
import com.helix.quant.backtest.BacktestResult;
import com.helix.quant.backtest.BacktestResultRepository;
import com.helix.quant.backtest.BacktestRunRepository;
import com.helix.quant.backtest.BacktestRunSnapshot;
import com.helix.quant.backtest.BacktestRunStatus;
import com.helix.quant.backtest.DatasetVersionRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
class SimulatorSessionServiceTest {
    @Mock SimulatorSessionRepository sessions;
    @Mock BacktestRunRepository backtests;
    @Mock BacktestCatalogRepository catalog;
    @Mock BacktestResultRepository results;

    private SimulatorSessionService service;

    @BeforeEach
    void setUp() {
        service = new SimulatorSessionService(sessions, backtests, catalog, null, null, results);
        lenient().when(results.findByRunId("bt_1")).thenReturn(Optional.of(backtestResult(
                Map.of("resolvedSymbols", List.of("000001", "000002")))));
    }

    @Test
    void freezesResolvedSymbolsParametersAndV2StrategyContext() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2023, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        ArgumentCaptor<SimulatorSessionRecord> captor = ArgumentCaptor.forClass(SimulatorSessionRecord.class);
        verify(sessions).insert(captor.capture());
        SimulatorSessionRecord created = captor.getValue();
        assertThat(created.symbols()).containsExactly("000001", "000002");
        assertThat(created.parameters()).containsEntry("beforeStartDays", 300)
                .containsEntry("entryWindow", 20);
        assertThat(created.dataset())
                .containsEntry("frozenSourceVersion", "1")
                .containsEntry("frozenManifestHash", "sha256:x");
        assertThat(strategyContext(created))
                .containsEntry("contextStateVersion", "2.0")
                .containsEntry("priceWarmupStartDate", "2023-03-08")
                .containsEntry("frozenSymbols", List.of("000001", "000002"));
    }

    @Test
    void rejectsSourceResultWithoutResolvedSymbols() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(backtestResult(Map.of())));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("resolvedSymbols");
        verify(sessions, never()).insert(any());
    }

    @Test
    void rejectsSourceSnapshotWithoutStrategyCapabilities() {
        Map<String, Object> snapshot = new LinkedHashMap<>(succeededRun().requestSnapshot());
        snapshot.remove("parameterSchema");
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(runWithSnapshot(snapshot)));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2023, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("strategyStateContractVersion");
        verify(sessions, never()).insert(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSourceCapabilitiesWithoutPositionLedger() {
        Map<String, Object> snapshot = new LinkedHashMap<>(succeededRun().requestSnapshot());
        Map<String, Object> capabilities = new LinkedHashMap<>(
                (Map<String, Object>) snapshot.get("parameterSchema"));
        capabilities.put("declaredStateKeys", List.of(Map.of(
                "key", "custom_state", "role", "custom", "positionsPath", "positions")));
        snapshot.put("parameterSchema", capabilities);
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(runWithSnapshot(snapshot)));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2023, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("positionLedger");
        verify(sessions, never()).insert(any());
    }

    @Test
    void defaultsStartDateToNextTradingDayAfterBacktestEnd() {
        // backtest dateRange.end = 2024-06-30 (Sun) → next weekday 2024-07-01
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        assertThat(response.startDate()).isEqualTo(LocalDate.of(2024, 7, 1));
        assertThat(response.status()).isEqualTo("CREATED");
        assertThat(response.portfolioStateVersion()).isZero();
        assertThat(response.cash()).isEqualByComparingTo("100000");

        ArgumentCaptor<SimulatorSessionRecord> captor = ArgumentCaptor.forClass(SimulatorSessionRecord.class);
        verify(sessions).insert(captor.capture());
        assertThat(captor.getValue().portfolioState().get("positions")).isEqualTo(Map.of());
        assertThat(captor.getValue().dataset()).containsEntry("latestCompleteTradingDate", "2026-10-01");
    }

    @Test
    void allowsDefaultStartBeyondCurrentLatestCompleteUntilDataIsPublished() {
        // backtest end = latestComplete = 2026-10-01 (Thu) → 默认开始日 2026-10-02，
        // 先允许创建，待该日行情发布后再由推进流程继续执行。
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun(
                Map.of("start", "2026-09-01", "end", "2026-10-01"))));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(response.status()).isEqualTo("CREATED");
        verify(sessions).insert(any());
    }

    @Test
    void allowsExplicitStartDateAfterCurrentLatestComplete() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", LocalDate.of(2026, 10, 2),
                        SimulatorSessionService.AGREEMENT_VERSION, null));

        assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 10, 2));
        verify(sessions).insert(any());
    }

    @Test
    void rejectsStartDateBeforeCoverageStart() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", LocalDate.of(2023, 12, 29),
                        SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("coverageStart");
    }

    @Test
    void fallsBackToCoverageEndWhenLatestCompleteMissing() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                null)));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        assertThat(response.startDate()).isEqualTo(LocalDate.of(2024, 7, 1));
        ArgumentCaptor<SimulatorSessionRecord> captor = ArgumentCaptor.forClass(SimulatorSessionRecord.class);
        verify(sessions).insert(captor.capture());
        assertThat(captor.getValue().dataset()).containsEntry("latestCompleteTradingDate", "2026-10-02");
    }

    @Test
    void createsEmptyPortfolioSessionFromSucceededBacktest() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion(eq("V"), eq("1"))).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        assertThat(response.qwesdkVersion()).isEqualTo("1.0.14");
        ArgumentCaptor<SimulatorSessionRecord> captor = ArgumentCaptor.forClass(SimulatorSessionRecord.class);
        verify(sessions).insert(captor.capture());
        assertThat(captor.getValue().strategyCode()).contains("handle_data");
    }

    @Test
    void freezesStrategyNameAndDateRangeFromSucceededBacktestSnapshot() throws Exception {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));
        when(sessions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));

        SimulatorSessionResponse response = service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null));

        JsonNode json = new ObjectMapper().findAndRegisterModules().valueToTree(response);
        assertThat(json.path("sourceStrategyName").asText()).isEqualTo("趋势策略");
        assertThat(response.sourceDateRange().start()).isEqualTo(LocalDate.of(2024, 1, 2));
        assertThat(response.sourceDateRange().end()).isEqualTo(LocalDate.of(2024, 6, 30));
        ArgumentCaptor<SimulatorSessionRecord> captor = ArgumentCaptor.forClass(SimulatorSessionRecord.class);
        verify(sessions).insert(captor.capture());
        assertThat(captor.getValue().sourceStrategyName()).isEqualTo("趋势策略");
        assertThat(captor.getValue().sourceDateRangeStart()).isEqualTo(LocalDate.of(2024, 1, 2));
        assertThat(captor.getValue().sourceDateRangeEnd()).isEqualTo(LocalDate.of(2024, 6, 30));
    }

    @Test
    void rejectsNonSucceededBacktest() {
        BacktestRunSnapshot run = new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.FAILED, 100, "failed", "idem",
                Map.of(), OffsetDateTime.now(ZoneOffset.UTC));
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(run));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("成功回测");
    }

    @Test
    void rejectsWrongAgreementVersion() {
        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, "old", null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("协议");
    }

    @Test
    void deletesStoppedSessionAndItsHistory() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(sessionRecord("STOPPED")));
        when(sessions.hasInFlightWork("sims_1")).thenReturn(false);
        when(sessions.deleteByIdForOwner("sims_1", "owner-1")).thenReturn(true);

        service.delete("owner-1", "sims_1");

        verify(sessions, never()).updateStatus(anyString(), anyString(), anyString());
        verify(sessions).deleteByIdForOwner("sims_1", "owner-1");
    }

    @Test
    void stopsAndSettlesBeforeDeletingARunningSession() {
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(sessionRecord("RUNNING")));
        when(sessions.hasInFlightWork("sims_1")).thenReturn(false);
        when(sessions.updateStatus("sims_1", "owner-1", "RUNNING", "STOPPED")).thenReturn(true);
        when(sessions.deleteByIdForOwner("sims_1", "owner-1")).thenReturn(true);

        service.delete("owner-1", "sims_1");

        verify(sessions).updateStatus("sims_1", "owner-1", "RUNNING", "STOPPED");
        verify(sessions).deleteByIdForOwner("sims_1", "owner-1");
    }

    @Test
    void aSecondConcurrentStopLosesTheStateTransitionInsteadOfSettlingAgain() {
        // 两个并发 stop 都读到 RUNNING；只有第一个能把状态改成 STOPPED 并结算，
        // 第二个的条件更新影响 0 行，必须抛冲突而不是再结算一次。
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(sessionRecord("RUNNING")));
        when(sessions.updateStatus("sims_1", "owner-1", "RUNNING", "STOPPED")).thenReturn(false);

        assertThatThrownBy(() -> service.stop("owner-1", "sims_1", false))
                .isInstanceOf(SimulatorStateConflictException.class);
    }

    @Test
    void refusesToDeleteWhileAnAdvanceIsInFlight() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(sessionRecord("RUNNING")));
        when(sessions.hasInFlightWork("sims_1")).thenReturn(true);

        assertThatThrownBy(() -> service.delete("owner-1", "sims_1"))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("正在进行的推进");
        verify(sessions, never()).deleteByIdForOwner(anyString(), anyString());
    }

    @Test
    void rejectsDeletingAnotherUsersSession() {
        when(sessions.findByIdForOwner("sims_1", "owner-2")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete("owner-2", "sims_1"))
                .isInstanceOf(SimulatorNotFoundException.class);
        verify(sessions, never()).deleteByIdForOwner(anyString(), anyString());
    }

    private SimulatorSessionRecord sessionRecord(String status) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1", status,
                "qwesdk_callback_v1", Map.of(), List.of("000651"), Map.of(), Map.of(),
                "code", "sha256:x", new BigDecimal("100000"), LocalDate.of(2024, 7, 1), null,
                SimulatorSessionService.initialPortfolioState(new BigDecimal("100000")), 0L, "1.0.14",
                SimulatorSessionService.AGREEMENT_VERSION, now, now, "趋势策略",
                LocalDate.of(2024, 1, 2), LocalDate.of(2024, 6, 30));
    }

    private BacktestRunSnapshot succeededRun() {
        return succeededRun(Map.of("start", "2024-01-02", "end", "2024-06-30"));
    }

    private BacktestRunSnapshot succeededRun(Map<String, String> dateRange) {
        Map<String, Object> capabilities = Map.of(
                "strategyStateContractVersion", "2.0",
                "declaredStateKeys", List.of(Map.of(
                        "key", "turtle_state",
                        "role", "positionLedger",
                        "positionsPath", "positions")),
                "requiredIndicatorDays", 200,
                "auxiliaryWarmupDays", 500);
        Map<String, Object> snapshot = Map.ofEntries(
                Map.entry("strategyName", "趋势策略"),
                Map.entry("strategyCode", "def initialize(context):\n    pass\ndef handle_data(context, data):\n    pass\n"),
                Map.entry("strategyCodeHash", "sha256:abc"),
                Map.entry("strategyEntryPoint", "qwesdk_callback_v1"),
                Map.entry("symbols", List.of("000651")),
                Map.entry("parameters", Map.of("beforeStartDays", 300, "entryWindow", 20)),
                Map.entry("parameterSchema", capabilities),
                Map.entry("initialCapital", "100000"),
                Map.entry("dataset", Map.of("id", "V", "version", "1", "manifestHash", "sha256:x", "adjustmentMode", "qfq")),
                Map.entry("dateRange", dateRange),
                Map.entry("costModel", Map.of()),
                Map.entry("riskRuleSet", Map.of()),
                Map.entry("benchmark", "000300.SH"),
                Map.entry("executionAdjustmentMode", "none"),
                Map.entry("runtime", Map.of("qwesdkVersion", "1.0.4")));
        return new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "completed", "idem",
                snapshot, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private BacktestRunSnapshot runWithSnapshot(Map<String, Object> snapshot) {
        return new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "completed", "idem",
                snapshot, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private BacktestResult backtestResult(Map<String, Object> runtime) {
        return new BacktestResult(
                "result-1", "bt_1", "1.0", "succeeded", OffsetDateTime.now(ZoneOffset.UTC),
                Map.of(), Map.of(), Map.of(), runtime, "sha256:result");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> strategyContext(SimulatorSessionRecord session) {
        return (Map<String, Object>) session.portfolioState().get("strategyContext");
    }

    private DatasetVersionRecord dataset(LocalDate coverageStart, LocalDate coverageEnd, LocalDate latestComplete) {
        return new DatasetVersionRecord(
                "V", "1", "sha256:x", "qfq", coverageStart, coverageEnd, "ready", "ready",
                "v1", Map.of(), Map.of(), latestComplete, coverageEnd, Map.of(), "immutable_table", "A股");
    }
}
