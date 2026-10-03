package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulatorQueryServiceTest {
    @Test
    void listsAdvanceHistoryWithPagingAfterCheckingOwnership() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        SimulatorDayAdvanceRepository advances = mock(SimulatorDayAdvanceRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session()));
        when(advances.listBySession("sims_1", 2, 3)).thenReturn(List.of(advance("simadv_2"), advance("simadv_1"), advance("simadv_0")));

        SimulatorAdvanceList result = new SimulatorQueryService(sessions, ledger, advances)
                .listAdvances("owner-1", "sims_1", 2, 2);

        assertThat(result.items()).extracting(SimulatorAdvanceResponse::id)
                .containsExactly("simadv_2", "simadv_1");
        assertThat(result.hasNext()).isTrue();
        assertThat(result.page()).isEqualTo(2);
        verify(advances).listBySession("sims_1", 2, 3);
    }

    @Test
    void filtersTradesBySelectedTradeDate() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session()));
        when(ledger.listTrades("sims_1", LocalDate.of(2026, 10, 9), 50)).thenReturn(List.of());

        new SimulatorQueryService(sessions, ledger, mock(SimulatorDayAdvanceRepository.class))
                .trades("owner-1", "sims_1", LocalDate.of(2026, 10, 9), 50);

        verify(ledger).listTrades("sims_1", LocalDate.of(2026, 10, 9), 50);
    }

    private SimulatorSessionRecord session() {
        return new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1", "RUNNING",
                "qwesdk_callback_v1", Map.of(), List.of(), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), null, Map.of(), 0,
                "1.0.14", "sim-agreement-v1", OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC),
                null, null, null);
    }

    private SimulatorDayAdvanceRecord advance(String id) {
        return new SimulatorDayAdvanceRecord(id, "sims_1", LocalDate.of(2026, 10, 9), "SUCCEEDED",
                "sims_1:2026-10-09", Map.of(), null, null, null, Map.of(), 0, 1L,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
    }
}
