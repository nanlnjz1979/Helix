package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulatorSchedulerTest {
    @Test
    void autoAdvanceSkipsSessionsOwnedByAnActiveCatchUpJob() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorAdvanceService advances = mock(SimulatorAdvanceService.class);
        SimulatorDayAdvanceRepository dayAdvances = mock(SimulatorDayAdvanceRepository.class);
        SimulatorCatchUpJobRepository catchUpJobs = mock(SimulatorCatchUpJobRepository.class);
        SimulatorSessionRecord session = new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1",
                "RUNNING", "qwesdk_callback_v1", Map.of(), List.of(), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), null, Map.of(), 0L, "1.0.14", "agreement",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
        when(sessions.listByStatus("RUNNING", 20)).thenReturn(List.of(session));
        when(catchUpJobs.hasActiveJob("sims_1")).thenReturn(true);
        SimulatorScheduler scheduler = new SimulatorScheduler(sessions, advances, dayAdvances, catchUpJobs, 20);

        scheduler.advanceRunningSessions();

        verify(advances, never()).requestAdvanceForSession(session, null);
        verify(dayAdvances, never()).findInFlight("sims_1");
    }
}
