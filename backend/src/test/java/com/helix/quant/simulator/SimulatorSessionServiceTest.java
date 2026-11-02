package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.backtest.BacktestCatalogRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulatorSessionServiceTest {
    @Mock SimulatorSessionRepository sessions;
    @Mock BacktestRunRepository backtests;
    @Mock BacktestCatalogRepository catalog;

    private SimulatorSessionService service;

    @BeforeEach
    void setUp() {
        service = new SimulatorSessionService(sessions, backtests, catalog);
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
    void rejectsDefaultStartBeyondLatestComplete() {
        // backtest end = latestComplete = 2026-10-01 (Thu) → 默认开始日 2026-10-02，超出最新完整日。
        //
        // 以前这里会放行（注释写「等数据就绪再推进」），但数据集版本不可变，会话建成后
        // 永远锁在旧版本上，等数据发布新版本也用不上 —— 只会造出推不动的会话。
        // 现在改为创建时直接拦下，并说明后续该怎么做。
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun(
                Map.of("start", "2026-09-01", "end", "2026-10-01"))));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", null, SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("2026-10-02")
                .hasMessageContaining("最新完整交易日 2026-10-01")
                .hasMessageContaining("重建会话");
        verify(sessions, never()).insert(any());
    }

    @Test
    void rejectsExplicitStartDateAfterLatestComplete() {
        when(backtests.findByIdForOwner("bt_1", "owner-1")).thenReturn(Optional.of(succeededRun()));
        when(catalog.findDatasetVersion("V", "1")).thenReturn(Optional.of(dataset(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1))));

        assertThatThrownBy(() -> service.create("owner-1",
                new CreateSimulatorSessionRequest("bt_1", LocalDate.of(2026, 10, 2),
                        SimulatorSessionService.AGREEMENT_VERSION, null)))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("最新完整交易日");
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
        Map<String, Object> snapshot = Map.ofEntries(
                Map.entry("strategyName", "趋势策略"),
                Map.entry("strategyCode", "def initialize(context):\n    pass\ndef handle_data(context, data):\n    pass\n"),
                Map.entry("strategyCodeHash", "sha256:abc"),
                Map.entry("strategyEntryPoint", "qwesdk_callback_v1"),
                Map.entry("symbols", List.of("000651")),
                Map.entry("initialCapital", "100000"),
                Map.entry("dataset", Map.of("id", "V", "version", "1", "manifestHash", "sha256:x", "adjustmentMode", "qfq")),
                Map.entry("dateRange", dateRange),
                Map.entry("costModel", Map.of()),
                Map.entry("riskRuleSet", Map.of()),
                Map.entry("runtime", Map.of("qwesdkVersion", "1.0.4")));
        return new BacktestRunSnapshot(
                "bt_1", "owner-1", "sv-1", BacktestRunStatus.SUCCEEDED, 100, "completed", "idem",
                snapshot, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private DatasetVersionRecord dataset(LocalDate coverageStart, LocalDate coverageEnd, LocalDate latestComplete) {
        return new DatasetVersionRecord(
                "V", "1", "sha256:x", "qfq", coverageStart, coverageEnd, "ready", "ready",
                "v1", Map.of(), Map.of(), latestComplete, coverageEnd, Map.of(), "immutable_table", "A股");
    }
}
