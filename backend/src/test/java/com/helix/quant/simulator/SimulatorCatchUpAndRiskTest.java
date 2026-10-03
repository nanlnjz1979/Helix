package com.helix.quant.simulator;

import com.helix.quant.backtest.ExecutionGatewaySubmission;
import com.helix.quant.notification.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulatorCatchUpAndRiskTest {
    @Mock SimulatorDayAdvanceRepository advances;
    @Mock SimulatorSessionRepository sessions;
    @Mock SimulatorLedgerRepository ledger;
    @Mock SimulatorGatewayClient gateway;
    @Mock NotificationService notifications;

    @Test
    void catchUpRunsSerialAdvancesUntilLimit() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"), ZoneOffset.UTC);
        AtomicInteger completed = new AtomicInteger(0);
        LocalDate start = LocalDate.of(2026, 10, 8);

        when(sessions.findByIdForOwner(eq("sims_1"), eq("owner-1"))).thenAnswer(inv -> {
            int done = completed.get();
            return Optional.of(session(done == 0 ? null : start.plusDays(done - 1), done));
        });
        when(sessions.findById("sims_1")).thenAnswer(inv -> {
            int done = completed.get();
            return Optional.of(session(done == 0 ? null : start.plusDays(done - 1), done));
        });
        when(advances.findBySessionAndTradeDate(anyString(), any())).thenReturn(Optional.empty());
        when(advances.findInFlight(anyString())).thenReturn(Optional.empty());
        when(gateway.submitSimDay(anyString(), any(), anyString()))
                .thenReturn(new ExecutionGatewaySubmission("gw_1", "celery_1", "sim"));
        when(advances.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().doNothing().when(advances).attachGateway(anyString(), anyString(), anyString());
        lenient().doNothing().when(advances).markRunning(anyString());
        when(advances.findById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            int done = completed.get();
            LocalDate tradeDate = start.plusDays(done);
            return Optional.of(new SimulatorDayAdvanceRecord(
                    id, "sims_1", tradeDate, "RUNNING", "sims_1:" + tradeDate, Map.of(),
                    "gw_1", "celery_1", null, null, done, null,
                    OffsetDateTime.now(ZoneOffset.UTC), null));
        });

        SimulatorAdvanceWaiter waiter = (advanceId, timeout) -> {
            int done = completed.getAndIncrement();
            LocalDate tradeDate = start.plusDays(done);
            return new SimulatorDayAdvanceRecord(
                    advanceId, "sims_1", tradeDate, "SUCCEEDED", "sims_1:" + tradeDate, Map.of(),
                    "gw_1", "celery_1", null, Map.of(), done, (long) (done + 1),
                    OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        };

        SimulatorAdvanceService service = new SimulatorAdvanceService(
                advances, sessions, ledger, gateway, waiter, new SimulatorRiskEvaluator(), notifications, clock);

        SimulatorCatchUpResponse response = service.catchUp("owner-1", "sims_1", 2);

        assertThat(response.completedDays()).isEqualTo(2);
        assertThat(response.stopReason()).isEqualTo("MAX_DAYS_REACHED");
        assertThat(response.advances()).hasSize(2);
        verify(notifications, atLeastOnce()).publish(eq("owner-1"), eq("SIMULATOR_CATCH_UP_FINISHED"), any());
    }

    @Test
    void riskEvaluatorPausesOnMaxDrawdownBreach() {
        SimulatorSessionRecord session = new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of("coverageEnd", "2026-10-20"), List.of("000651"), Map.of(),
                Map.of("snapshot", Map.of("maxDrawdownPct", "0.1", "pauseOnBreach", true)),
                "code", "sha256:x", new BigDecimal("100000"), LocalDate.of(2026, 10, 8),
                LocalDate.of(2026, 10, 8),
                Map.of("schemaVersion", "1.0", "cash", "80000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(), "meta", Map.of("capitalBase", "100000")),
                1L, "1.0.14", "sim-agreement-v1",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);

        List<SimulatorRiskEvaluator.RiskFinding> findings = new SimulatorRiskEvaluator()
                .evaluate(session, session.portfolioState(), new BigDecimal("80000"));

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).code()).isEqualTo("MAX_DRAWDOWN_BREACH");
        assertThat(findings.get(0).pauseSession()).isTrue();
    }

    private SimulatorSessionRecord session(LocalDate asof, long version) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of("coverageEnd", "2026-10-30"), List.of("000651"), Map.of(), Map.of(),
                "code", "sha256:x", new BigDecimal("100000"), LocalDate.of(2026, 10, 8), asof,
                Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(), "meta", Map.of("capitalBase", "100000")),
                version, "1.0.14", "sim-agreement-v1",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }
}
