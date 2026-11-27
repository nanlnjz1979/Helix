package com.helix.quant.simulator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulatorAdvanceServiceTest {
    @Mock SimulatorDayAdvanceRepository advances;
    @Mock SimulatorSessionRepository sessions;
    @Mock SimulatorLedgerRepository ledger;
    @Mock SimulatorCatchUpJobRepository catchUpJobs;

    private SimulatorAdvanceService service;

    @BeforeEach
    void setUp() {
        service = new SimulatorAdvanceService(advances, sessions, ledger);
    }

    @Test
    void acceptSucceededAdvancesPortfolioAndWritesDayTradesOnly() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        when(sessions.updatePortfolioState(eq("sims_1"), eq(0L), any(), eq(LocalDate.of(2026, 10, 9)), eq(1L)))
                .thenReturn(true);

        SimulatorAdvanceAcceptance acceptance = service.accept("simadv_1", succeededResult());

        assertThat(acceptance.duplicate()).isFalse();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SimulatorLedgerRepository.SimulatorTradeWrite>> trades =
                ArgumentCaptor.forClass(List.class);
        verify(ledger).insertTrades(eq("sims_1"), eq("simadv_1"), eq(LocalDate.of(2026, 10, 9)), trades.capture());
        assertThat(trades.getValue()).hasSize(1);
        assertThat(trades.getValue().get(0).symbol()).isEqualTo("000651");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SimulatorLedgerRepository.SimulatorPositionWrite>> positions =
                ArgumentCaptor.forClass(List.class);
        verify(ledger).upsertPositionSnapshots(eq("sims_1"), eq(LocalDate.of(2026, 10, 9)), positions.capture());
        assertThat(positions.getValue()).hasSize(1);
        assertThat(positions.getValue().get(0).symbol()).isEqualTo("000651");
        assertThat(positions.getValue().get(0).marketPrice()).isEqualByComparingTo("40.1");
        assertThat(positions.getValue().get(0).marketValue()).isEqualByComparingTo("40100");
        verify(advances).markSucceeded(eq("simadv_1"), eq(1L), any());
    }

    @Test
    void acceptSucceededValuesEquityAtDailyMarketPrice() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        when(sessions.updatePortfolioState(eq("sims_1"), eq(0L), any(), eq(LocalDate.of(2026, 10, 9)), eq(1L)))
                .thenReturn(true);

        service.accept("simadv_1", succeededResultWithMarketValue());

        // 写入净值点时一并带上基准日收益；本用例的回调没有基准，故为 null。
        verify(ledger).upsertEquityPointWithBenchmark(eq("sims_1"), eq(LocalDate.of(2026, 10, 9)),
                eq(new BigDecimal("95900")), eq(new BigDecimal("45000")), eq(new BigDecimal("140900")),
                eq(new BigDecimal("0.4090000000")), isNull());
    }

    @Test
    void acceptSucceededWithoutMarketMarksDoesNotWriteAnUnrealisticEquityPoint() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        when(sessions.updatePortfolioState(eq("sims_1"), eq(0L), any(), eq(LocalDate.of(2026, 10, 9)), eq(1L)))
                .thenReturn(true);
        SimulatorAdvanceResult result = succeededResult();
        result = new SimulatorAdvanceResult(result.schemaVersion(), result.advanceId(), result.sessionId(),
                result.tradeDate(), result.status(), result.errorCode(), result.errorMessage(),
                result.expectedPortfolioStateVersion(), result.dayTrades(), result.portfolioState(),
                result.warnings(), result.generatedAt(), result.celeryTaskId(), List.of());

        service.accept("simadv_1", result);

        verify(ledger, never()).upsertEquityPointWithBenchmark(
                any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void acceptConflictWhenExpectedVersionMismatch() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(2)));

        assertThatThrownBy(() -> service.accept("simadv_1", succeededResult()))
                .isInstanceOf(SimulatorStateConflictException.class);
        verify(sessions, never()).updatePortfolioState(any(), anyLong(), any(), any(), anyLong());
        verify(ledger, never()).insertTrades(any(), any(), any(), any());
    }

    @Test
    void acceptReplayIsIdempotentWithoutExtraTrades() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("SUCCEEDED")));

        SimulatorAdvanceAcceptance acceptance = service.accept("simadv_1", succeededResult());

        assertThat(acceptance.duplicate()).isTrue();
        verify(sessions, never()).updatePortfolioState(any(), anyLong(), any(), any(), anyLong());
        verify(ledger, never()).insertTrades(any(), any(), any(), any());
    }

    @Test
    void acceptSucceededWritesOrderRejectedRiskEvents() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        when(sessions.updatePortfolioState(eq("sims_1"), eq(0L), any(), eq(LocalDate.of(2026, 10, 9)), eq(1L)))
                .thenReturn(true);
        SimulatorAdvanceResult result = succeededResultWithWarnings(List.of(
                Map.of("code", "ORDER_REJECTED", "message", "[ORDER_REJECTED] 资金不足")));

        service.accept("simadv_1", result);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, Object>>> warnings = ArgumentCaptor.forClass(List.class);
        verify(ledger).insertRiskEvents(eq("sims_1"), eq("simadv_1"), warnings.capture());
        assertThat(warnings.getValue()).singleElement().satisfies(warning -> {
            assertThat(warning).containsEntry("code", "ORDER_REJECTED");
            assertThat(warning.get("message")).asString().startsWith("[ORDER_REJECTED]");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "AUXILIARY_DATA_UNAVAILABLE",
            "SIM_INPUT_MISMATCH",
            "STRATEGY_STATE_UNDECLARED"
    })
    void acceptContractFailureDoesNotTouchPortfolio(String errorCode) {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));

        service.accept("simadv_1", failedResult(errorCode));

        verify(advances).markFailed(eq("simadv_1"), eq(errorCode), any());
        verify(sessions, never()).updatePortfolioState(any(), anyLong(), any(), any(), anyLong());
        verify(ledger, never()).insertTrades(any(), any(), any(), any());
    }

    @Test
    void acceptFailedDoesNotTouchPortfolio() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));

        SimulatorAdvanceResult failed = new SimulatorAdvanceResult(
                "1.0", "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), "failed",
                "DATASET_NOT_READY", "数据源尚未覆盖该交易日", 0, List.of(),
                Map.of("schemaVersion", "1.0", "cash", "100000"),
                List.of(Map.of("code", "DATASET_NOT_READY")), null, "celery-1", List.of());

        SimulatorAdvanceAcceptance acceptance = service.accept("simadv_1", failed);

        assertThat(acceptance.duplicate()).isFalse();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> summary = ArgumentCaptor.forClass(Map.class);
        verify(advances).markFailed(eq("simadv_1"), eq("DATASET_NOT_READY"), summary.capture());
        assertThat(summary.getValue())
                .containsEntry("errorCode", "DATASET_NOT_READY")
                .containsEntry("errorMessage", "数据源尚未覆盖该交易日");
        verify(sessions, never()).updatePortfolioState(any(), anyLong(), any(), any(), anyLong());
    }

    @Test
    void catchUpProgressCompletesInCallbackTransactionAndIgnoresDuplicateCallback() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false, true);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        when(sessions.updatePortfolioState(eq("sims_1"), eq(0L), any(), eq(LocalDate.of(2026, 10, 9)), eq(1L)))
                .thenReturn(true);
        SimulatorAdvanceService jobAware = new SimulatorAdvanceService(advances, sessions, ledger,
                (advanceId, spec, key) -> { throw new AssertionError("callback must not submit Gateway work"); },
                null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, catchUpJobs);

        jobAware.accept("simadv_1", succeededResult());
        jobAware.accept("simadv_1", succeededResult());

        verify(catchUpJobs).completeAdvance("simadv_1", "RUNNING");
    }

    @Test
    void failedAdvanceWithDatasetNotReadyFailsCatchUpJob() {
        // DATASET_NOT_READY 含义收缩为「日历确认开市但目标日无 bar」，不再承担节假日识别。
        // 因此该错误与真实数据缺口一样终止 catch-up 任务（failAdvance），不再静默跳过——
        // 旧逻辑会把休市日误当成行情缺失跳过，生成红色失败记录。
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        SimulatorAdvanceService jobAware = new SimulatorAdvanceService(advances, sessions, ledger,
                (advanceId, spec, key) -> { throw new AssertionError("callback must not submit Gateway work"); },
                null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, catchUpJobs);
        SimulatorAdvanceResult failure = new SimulatorAdvanceResult("1.0", "simadv_1", "sims_1",
                LocalDate.of(2026, 10, 9), "failed", "DATASET_NOT_READY", "数据源尚未覆盖该交易日",
                0, List.of(), Map.of(), List.of(), null, "celery-1", List.of());

        jobAware.accept("simadv_1", failure);

        verify(catchUpJobs, never()).skipAdvance(any());
        verify(catchUpJobs).failAdvance("simadv_1", "DATASET_NOT_READY");
        verify(catchUpJobs, never()).completeAdvance(any(), any());
    }

    @Test
    void failedAdvanceMarksJobFailedWithoutCompletingAnotherDay() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        SimulatorAdvanceService jobAware = new SimulatorAdvanceService(advances, sessions, ledger,
                (advanceId, spec, key) -> { throw new AssertionError("callback must not submit Gateway work"); },
                null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, catchUpJobs);
        SimulatorAdvanceResult failure = new SimulatorAdvanceResult("1.0", "simadv_1", "sims_1",
                LocalDate.of(2026, 10, 9), "failed", "SIM_DAY_ADVANCE_FAILED",
                "StrategyConfigurationError: 没有生成有效信号", 0, List.of(), Map.of(),
                List.of(), null, "celery-1", List.of());

        jobAware.accept("simadv_1", failure);

        verify(catchUpJobs).failAdvance("simadv_1", "SIM_DAY_ADVANCE_FAILED");
        verify(catchUpJobs, never()).completeAdvance(any(), any());
    }

    @Test
    void jobPreparationRejectsStaleRunningSnapshotAfterPause() {
        SimulatorSessionRecord staleRunningSnapshot = session(0);
        SimulatorSessionRecord pausedSession = new SimulatorSessionRecord(
                staleRunningSnapshot.id(), staleRunningSnapshot.ownerId(), staleRunningSnapshot.strategyVersionId(),
                staleRunningSnapshot.sourceBacktestRunId(), "PAUSED", staleRunningSnapshot.entryPoint(),
                staleRunningSnapshot.dataset(), staleRunningSnapshot.symbols(), staleRunningSnapshot.costModel(),
                staleRunningSnapshot.riskRuleSet(), staleRunningSnapshot.strategyCode(),
                staleRunningSnapshot.strategyCodeHash(), staleRunningSnapshot.initialCapital(),
                staleRunningSnapshot.startDate(), staleRunningSnapshot.asofDate(),
                staleRunningSnapshot.portfolioState(), staleRunningSnapshot.portfolioStateVersion(),
                staleRunningSnapshot.qwesdkVersion(), staleRunningSnapshot.agreementVersion(),
                staleRunningSnapshot.createdAt(), staleRunningSnapshot.updatedAt(),
                staleRunningSnapshot.sourceStrategyName(), staleRunningSnapshot.sourceDateRangeStart(),
                staleRunningSnapshot.sourceDateRangeEnd());
        when(sessions.findByIdForUpdate("sims_1")).thenReturn(Optional.of(pausedSession));
        SimulatorAdvanceService jobAware = new SimulatorAdvanceService(advances, sessions, ledger,
                (advanceId, spec, key) -> { throw new AssertionError("must not submit a paused session"); },
                null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, catchUpJobs);

        assertThatThrownBy(() -> jobAware.prepareAndAttachAdvanceForJob(
                staleRunningSnapshot, LocalDate.of(2026, 10, 2), "simcatch_1", "claim_1"))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("RUNNING");

        verify(advances, never()).insert(any());
        verify(catchUpJobs, never()).attachAdvance(any(), any(), any(), any());
    }

    @Test
    void preparedV2SpecEmitsFrozenExecutionInputsWithoutRewritingParameters() throws Exception {
        SimulatorSessionRecord session = v2Session();

        Map<String, Object> spec = buildSimDaySpec(session, LocalDate.of(2024, 1, 2));

        assertThat(spec)
                .containsEntry("frozenSymbols", List.of("000001", "000002"))
                .containsEntry("priceWarmupStartDate", "2023-03-08")
                .containsEntry("auxiliaryWarmupDays", 500)
                .containsEntry("benchmark", "000300.SH")
                .containsEntry("executionAdjustmentMode", "none")
                .containsEntry("warmupDays", 300);
        assertThat(mapValue(spec.get("parameters"))).containsEntry("beforeStartDays", 300);
    }

    private SimulatorDayAdvanceRecord advance(String status) {
        return new SimulatorDayAdvanceRecord(
                "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), status, "sims_1:2026-10-09",
                Map.of(), null, null, null, null, 0, null,
                OffsetDateTime.of(2026, 10, 9, 0, 0, 0, 0, ZoneOffset.UTC), null);
    }

    private SimulatorSessionRecord session(long version) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of(), List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), null,
                Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(),
                        "meta", Map.of("capitalBase", "100000")),
                version, "1.0.14", "sim-agreement-1",
                OffsetDateTime.of(2026, 10, 8, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 10, 8, 0, 0, 0, 0, ZoneOffset.UTC), null, null, null);
    }

    private SimulatorSessionRecord v2Session() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("contextStateVersion", "2.0");
        context.put("requiredIndicatorDays", 200);
        context.put("auxiliaryWarmupDays", 500);
        context.put("frozenParameters", Map.of("beforeStartDays", 300, "entryWindow", 20));
        context.put("frozenSymbols", List.of("000001", "000002"));
        context.put("priceWarmupStartDate", "2023-03-08");
        context.put("benchmark", "000300.SH");
        context.put("executionAdjustmentMode", "none");
        context.put("datasetFingerprint", "ds_1@source-v1@manifest-hash");
        context.put("auxiliaryFingerprint", "");
        context.put("declaredStateKeys", List.of("positionLedger", "turtle_state"));
        context.put("positionLedger", Map.of());
        context.put("turtle_state", Map.of("positions", Map.of()));
        Map<String, Object> portfolioState = new LinkedHashMap<>();
        portfolioState.put("schemaVersion", "1.0");
        portfolioState.put("cash", "100000");
        portfolioState.put("positions", Map.of());
        portfolioState.put("nextOrderId", 1);
        portfolioState.put("strategyContext", context);
        portfolioState.put("meta", Map.of("capitalBase", "100000"));
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put("id", "ds_1");
        dataset.put("version", "2024-01-02");
        dataset.put("frozenSourceVersion", "source-v1");
        dataset.put("frozenManifestHash", "manifest-hash");
        dataset.put("latestCompleteTradingDate", "2024-01-02");
        dataset.put("coverage", Map.of("start", "2023-03-08", "end", "2024-01-02"));
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                dataset, List.of("000001", "000002"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2024, 1, 2), null, portfolioState, 0L,
                "1.0.14", "sim-agreement-1",
                OffsetDateTime.of(2024, 1, 2, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2024, 1, 2, 0, 0, 0, 0, ZoneOffset.UTC), null, null, null,
                Map.of("beforeStartDays", 300, "entryWindow", 20), Map.of(), null, null);
    }

    private SimulatorAdvanceResult succeededResult() {
        Map<String, Object> state = Map.of(
                "schemaVersion", "1.0",
                "cash", "95900",
                "positions", Map.of("000651", Map.of("volume", 1000, "avgPrice", "40.1")),
                "nextOrderId", 2,
                "strategyContext", Map.of(),
                "meta", Map.of("asofDate", "2026-10-09", "capitalBase", "100000"));
        return new SimulatorAdvanceResult(
                "1.0", "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), "succeeded", null, null, 0,
                List.of(Map.of("symbol", "000651", "side", "buy", "quantity", 1000, "price", "40.1")),
                state, List.of(), OffsetDateTime.of(2026, 10, 9, 16, 0, 0, 0, ZoneOffset.UTC), "celery-1",
                List.of(Map.of("symbol", "000651", "quantity", 1000, "marketPrice", "40.1",
                        "marketValue", "40100", "avgCost", "40.1")));
    }

    private SimulatorAdvanceResult succeededResultWithMarketValue() {
        SimulatorAdvanceResult result = succeededResult();
        return new SimulatorAdvanceResult(
                result.schemaVersion(), result.advanceId(), result.sessionId(), result.tradeDate(), result.status(),
                result.errorCode(), result.errorMessage(), result.expectedPortfolioStateVersion(),
                result.dayTrades(), result.portfolioState(), result.warnings(), result.generatedAt(),
                result.celeryTaskId(),
                List.of(Map.of("symbol", "000651", "quantity", 1000, "marketPrice", "45.0",
                        "marketValue", "45000", "avgCost", "40.1")));
    }

    private SimulatorAdvanceResult succeededResultWithWarnings(List<Map<String, Object>> warnings) {
        SimulatorAdvanceResult result = succeededResult();
        return new SimulatorAdvanceResult(result.schemaVersion(), result.advanceId(), result.sessionId(),
                result.tradeDate(), result.status(), result.errorCode(), result.errorMessage(),
                result.expectedPortfolioStateVersion(), result.dayTrades(), result.portfolioState(),
                warnings, result.generatedAt(), result.celeryTaskId(), result.positionSnapshots());
    }

    private SimulatorAdvanceResult failedResult(String errorCode) {
        return new SimulatorAdvanceResult(
                "1.0", "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), "failed",
                errorCode, "执行输入与冻结契约不一致", 0, List.of(), Map.of(),
                List.of(), null, "celery-1", List.of());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildSimDaySpec(SimulatorSessionRecord session, LocalDate tradeDate)
            throws Exception {
        Method method = SimulatorAdvanceService.class.getDeclaredMethod(
                "buildSimDaySpec", SimulatorSessionRecord.class, String.class, LocalDate.class, String.class);
        method.setAccessible(true);
        return (Map<String, Object>) method.invoke(
                service, session, "simadv_test", tradeDate, "sims_1:" + tradeDate);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        return (Map<String, Object>) value;
    }
}
