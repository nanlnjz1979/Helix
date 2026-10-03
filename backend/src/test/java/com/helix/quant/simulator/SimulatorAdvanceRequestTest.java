package com.helix.quant.simulator;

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

    private SimulatorAdvanceService service;
    private final AtomicReference<SimulatorDayAdvanceRecord> stored = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);
        service = new SimulatorAdvanceService(advances, sessions, ledger, gateway, null,
                new SimulatorRiskEvaluator(), null, clock);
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

    private SimulatorSessionRecord runningSession() {
        return session("RUNNING", null);
    }

    private SimulatorSessionRecord session(String status, LocalDate asof) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", status, "qwesdk_callback_v1",
                Map.of("id", "V"), List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), asof,
                Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(),
                        "meta", Map.of("capitalBase", "100000")),
                0L, "1.0.14", "sim-agreement-v1",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }
}
