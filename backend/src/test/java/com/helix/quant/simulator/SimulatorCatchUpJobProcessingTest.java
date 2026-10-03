package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulatorCatchUpJobProcessingTest {
    @Test
    void schedulerPassPersistsTheAdvanceLinkBeforeSubmittingAtMostOneDay() {
        SimulatorCatchUpJobRepository jobs = mock(SimulatorCatchUpJobRepository.class);
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorAdvanceService advances = mock(SimulatorAdvanceService.class);
        SimulatorDayAdvanceRepository dayAdvances = mock(SimulatorDayAdvanceRepository.class);
        SimulatorCatchUpJobService service = new SimulatorCatchUpJobService(jobs, sessions, advances, dayAdvances, null);
        SimulatorCatchUpJobRecord job = job(null, 0);
        SimulatorSessionRecord session = session("RUNNING");
        SimulatorDayAdvanceRecord queued = advance("simadv_1", "QUEUED");
        when(jobs.claimNext(any(), any())).thenReturn(Optional.of(job));
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session));
        when(dayAdvances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(dayAdvances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(advances.prepareAndAttachAdvanceForJob(eq(session), eq(LocalDate.of(2026, 10, 8)),
                eq("simcatch_1"), any()))
                .thenReturn(queued);

        service.advanceOneJobPass();

        verify(advances).prepareAndAttachAdvanceForJob(eq(session), eq(LocalDate.of(2026, 10, 8)),
                eq("simcatch_1"), any());
        verify(jobs, never()).attachAdvance(any(), any(), any(), any());
        verify(advances).submitPreparedAdvance("simadv_1");
        verify(advances, never()).prepareAndAttachAdvanceForJob(any(), eq(LocalDate.of(2026, 10, 9)), any(), any());
        verify(jobs).releaseClaim(eq("simcatch_1"), any());
    }

    @Test
    void restartRecoveryResubmitsThePersistedAdvanceInsteadOfCreatingAnother() {
        SimulatorCatchUpJobRepository jobs = mock(SimulatorCatchUpJobRepository.class);
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorAdvanceService advances = mock(SimulatorAdvanceService.class);
        SimulatorDayAdvanceRepository dayAdvances = mock(SimulatorDayAdvanceRepository.class);
        SimulatorCatchUpJobService service = new SimulatorCatchUpJobService(jobs, sessions, advances, dayAdvances, null);
        SimulatorCatchUpJobRecord job = job("simadv_1", 0);
        when(jobs.claimNext(any(), any())).thenReturn(Optional.of(job));
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session("RUNNING")));
        when(dayAdvances.findById("simadv_1")).thenReturn(Optional.of(advance("simadv_1", "QUEUED")));

        service.advanceOneJobPass();

        verify(advances).submitPreparedAdvance("simadv_1");
        verify(advances, never()).prepareAndAttachAdvanceForJob(any(), any(), any(), any());
    }

    @Test
    void pausedSessionCancelsBeforeStartingAnotherDay() {
        SimulatorCatchUpJobRepository jobs = mock(SimulatorCatchUpJobRepository.class);
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorAdvanceService advances = mock(SimulatorAdvanceService.class);
        SimulatorDayAdvanceRepository dayAdvances = mock(SimulatorDayAdvanceRepository.class);
        SimulatorCatchUpJobService service = new SimulatorCatchUpJobService(jobs, sessions, advances, dayAdvances, null);
        when(jobs.claimNext(any(), any())).thenReturn(Optional.of(job(null, 1)));
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session("PAUSED")));

        service.advanceOneJobPass();

        verify(jobs).finish(eq("simcatch_1"), any(), eq("CANCELLED"), eq("SESSION_PAUSED"));
        verify(advances, never()).prepareAndAttachAdvanceForJob(any(), any(), any(), any());
    }

    @Test
    void pauseBetweenInitialReadAndLockedPreparationCancelsWithoutLinkingAnAdvance() {
        SimulatorCatchUpJobRepository jobs = mock(SimulatorCatchUpJobRepository.class);
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorAdvanceService advances = mock(SimulatorAdvanceService.class);
        SimulatorDayAdvanceRepository dayAdvances = mock(SimulatorDayAdvanceRepository.class);
        SimulatorCatchUpJobService service = new SimulatorCatchUpJobService(jobs, sessions, advances, dayAdvances, null);
        when(jobs.claimNext(any(), any())).thenReturn(Optional.of(job(null, 0)));
        when(sessions.findById("sims_1")).thenReturn(Optional.of(session("RUNNING")), Optional.of(session("PAUSED")));
        when(dayAdvances.findBySessionAndTradeDate("sims_1", LocalDate.of(2026, 10, 8)))
                .thenReturn(Optional.empty());
        when(dayAdvances.findInFlight("sims_1")).thenReturn(Optional.empty());
        when(advances.prepareAndAttachAdvanceForJob(any(), eq(LocalDate.of(2026, 10, 8)), any(), any()))
                .thenThrow(new SimulatorValidationException("仅 RUNNING 会话可推进"));

        service.advanceOneJobPass();

        verify(jobs).finish(eq("simcatch_1"), any(), eq("CANCELLED"), eq("SESSION_PAUSED"));
        verify(jobs, never()).attachAdvance(any(), any(), any(), any());
        verify(advances, never()).submitPreparedAdvance(any());
    }

    private SimulatorCatchUpJobRecord job(String currentAdvanceId, int completedDays) {
        return new SimulatorCatchUpJobRecord("simcatch_1", "owner-1", "sims_1", "RUNNING",
                List.of(LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 9)), completedDays,
                currentAdvanceId == null ? null : LocalDate.of(2026, 10, 8), currentAdvanceId, null,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), "claim_1",
                OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(30));
    }

    private SimulatorDayAdvanceRecord advance(String id, String status) {
        return new SimulatorDayAdvanceRecord(id, "sims_1", LocalDate.of(2026, 10, 8), status,
                "sims_1:2026-10-08", Map.of(), null, null, null, null, 0, null,
                OffsetDateTime.now(ZoneOffset.UTC), null);
    }

    private SimulatorSessionRecord session(String status) {
        return new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1", status,
                "qwesdk_callback_v1", Map.of(), List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), null, Map.of(), 0L, "1.0.14", "agreement",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }
}
