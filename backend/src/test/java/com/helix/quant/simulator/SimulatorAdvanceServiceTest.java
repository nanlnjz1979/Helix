package com.helix.quant.simulator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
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

        verify(ledger).upsertEquityPoint(eq("sims_1"), eq(LocalDate.of(2026, 10, 9)),
                eq(new BigDecimal("95900")), eq(new BigDecimal("45000")), eq(new BigDecimal("140900")),
                eq(new BigDecimal("0.4090000000")));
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
                result.tradeDate(), result.status(), result.errorCode(), result.expectedPortfolioStateVersion(),
                result.dayTrades(), result.portfolioState(), result.warnings(), result.generatedAt(),
                result.celeryTaskId(), List.of());

        service.accept("simadv_1", result);

        verify(ledger, never()).upsertEquityPoint(any(), any(), any(), any(), any(), any());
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
    void acceptFailedDoesNotTouchPortfolio() {
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));

        SimulatorAdvanceResult failed = new SimulatorAdvanceResult(
                "1.0", "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), "failed",
                "DATASET_NOT_READY", 0, List.of(), Map.of("schemaVersion", "1.0", "cash", "100000"),
                List.of(Map.of("code", "DATASET_NOT_READY")), null, "celery-1", List.of());

        SimulatorAdvanceAcceptance acceptance = service.accept("simadv_1", failed);

        assertThat(acceptance.duplicate()).isFalse();
        verify(advances).markFailed(eq("simadv_1"), eq("DATASET_NOT_READY"), any());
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
    void failedAdvanceWithoutDatasetSkipsDayInsteadOfFailingJob() {
        // DATASET_NOT_READY = 该日无行情（法定节假日）。计划日期按工作日排，不认节假日，
        // 遇到休市日应跳过继续，而不是让整个 catch-up 任务失败。
        when(advances.findById("simadv_1")).thenReturn(Optional.of(advance("QUEUED")));
        when(advances.alreadySucceeded("simadv_1")).thenReturn(false);
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session(0)));
        SimulatorAdvanceService jobAware = new SimulatorAdvanceService(advances, sessions, ledger,
                (advanceId, spec, key) -> { throw new AssertionError("callback must not submit Gateway work"); },
                null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, catchUpJobs);
        SimulatorAdvanceResult failure = new SimulatorAdvanceResult("1.0", "simadv_1", "sims_1",
                LocalDate.of(2026, 10, 9), "failed", "DATASET_NOT_READY", 0, List.of(), Map.of(),
                List.of(), null, "celery-1", List.of());

        jobAware.accept("simadv_1", failure);

        verify(catchUpJobs).skipAdvance("simadv_1");
        verify(catchUpJobs, never()).failAdvance(any(), any());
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
                LocalDate.of(2026, 10, 9), "failed", "SIM_DAY_ADVANCE_FAILED", 0, List.of(), Map.of(),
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

    private SimulatorAdvanceResult succeededResult() {
        Map<String, Object> state = Map.of(
                "schemaVersion", "1.0",
                "cash", "95900",
                "positions", Map.of("000651", Map.of("volume", 1000, "avgPrice", "40.1")),
                "nextOrderId", 2,
                "strategyContext", Map.of(),
                "meta", Map.of("asofDate", "2026-10-09", "capitalBase", "100000"));
        return new SimulatorAdvanceResult(
                "1.0", "simadv_1", "sims_1", LocalDate.of(2026, 10, 9), "succeeded", null, 0,
                List.of(Map.of("symbol", "000651", "side", "buy", "quantity", 1000, "price", "40.1")),
                state, List.of(), OffsetDateTime.of(2026, 10, 9, 16, 0, 0, 0, ZoneOffset.UTC), "celery-1",
                List.of(Map.of("symbol", "000651", "quantity", 1000, "marketPrice", "40.1",
                        "marketValue", "40100", "avgCost", "40.1")));
    }

    private SimulatorAdvanceResult succeededResultWithMarketValue() {
        SimulatorAdvanceResult result = succeededResult();
        return new SimulatorAdvanceResult(
                result.schemaVersion(), result.advanceId(), result.sessionId(), result.tradeDate(), result.status(),
                result.errorCode(), result.expectedPortfolioStateVersion(), result.dayTrades(), result.portfolioState(),
                result.warnings(), result.generatedAt(), result.celeryTaskId(),
                List.of(Map.of("symbol", "000651", "quantity", 1000, "marketPrice", "45.0",
                        "marketValue", "45000", "avgCost", "40.1")));
    }
}
