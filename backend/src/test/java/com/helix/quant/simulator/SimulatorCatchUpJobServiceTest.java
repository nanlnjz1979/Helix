package com.helix.quant.simulator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulatorCatchUpJobServiceTest {
    @Mock SimulatorCatchUpJobRepository jobs;
    @Mock SimulatorSessionRepository sessions;
    @Mock SimulatorAdvanceService advances;

    private SimulatorCatchUpJobService service;

    @BeforeEach
    void setUp() {
        service = new SimulatorCatchUpJobService(jobs, sessions, advances,
                Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void createPersistsTheBoundedWeekdayPlanAtZeroProgress() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session(null)));
        when(jobs.findActiveBySession("sims_1")).thenReturn(Optional.empty());
        when(advances.plannedCatchUpDates(any(SimulatorSessionRecord.class), eq(3))).thenReturn(List.of(
                LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 9), LocalDate.of(2026, 10, 12)));
        when(jobs.insert(any())).thenAnswer(call -> call.getArgument(0));

        SimulatorCatchUpJobCreateResponse response = service.create("owner-1", "sims_1", 3);

        assertThat(response.status()).isEqualTo("QUEUED");
        assertThat(response.requestedDays()).isEqualTo(3);
        assertThat(response.completedDays()).isZero();
        verify(jobs).insert(any());
    }

    @Test
    void createWithNoEligibleDatesStoresCleanTerminalJob() {
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(LocalDate.of(2026, 10, 12))));
        when(jobs.findActiveBySession("sims_1")).thenReturn(Optional.empty());
        // 不传 maxDays 时用的是服务端默认上限；用常量引用，改上限时这条用例不会断。
        when(advances.plannedCatchUpDates(any(SimulatorSessionRecord.class),
                eq(SimulatorAdvanceService.MAX_CATCH_UP_DAYS))).thenReturn(List.of());
        when(jobs.insert(any())).thenAnswer(call -> call.getArgument(0));

        SimulatorCatchUpJobCreateResponse response = service.create("owner-1", "sims_1", null);

        assertThat(response.status()).isEqualTo("SUCCEEDED");
        assertThat(response.requestedDays()).isZero();
        assertThat(response.completedDays()).isZero();
        ArgumentCaptor<SimulatorCatchUpJobRecord> inserted = ArgumentCaptor.forClass(SimulatorCatchUpJobRecord.class);
        verify(jobs).insert(inserted.capture());
        assertThat(inserted.getValue().stopReason()).isEqualTo("CAUGHT_UP");
    }

    @Test
    void repeatedCreateReturnsExistingActiveJobInsteadOfCreatingAnother() {
        SimulatorCatchUpJobRecord active = job("job_1", "RUNNING", 1);
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.of(session(null)));
        when(jobs.findActiveBySession("sims_1")).thenReturn(Optional.of(active));

        SimulatorCatchUpJobCreateResponse response = service.create("owner-1", "sims_1", 3);

        assertThat(response.jobId()).isEqualTo("job_1");
        assertThat(response.completedDays()).isEqualTo(1);
        verify(jobs, never()).insert(any());
        verify(advances, never()).plannedCatchUpDates(any(), eq(3));
    }

    @Test
    void createRequiresAnOwnedRunningSession() {
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(new SimulatorSessionRecord(
                        "sims_1", "owner-1", "sv-1", "bt_1", "PAUSED", "qwesdk_callback_v1",
                        Map.of(), List.of(), Map.of(), Map.of(), "code", "sha256:x", new BigDecimal("100000"),
                        LocalDate.of(2026, 10, 8), null, Map.of(), 0L, "1.0.14", "agreement",
                        OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null)));

        assertThatThrownBy(() -> service.create("owner-1", "sims_1", 20))
                .isInstanceOf(SimulatorValidationException.class);
        verify(jobs, never()).insert(any());
    }

    @Test
    void getChecksSessionOwnershipBeforeLookingUpJob() {
        when(sessions.findByIdForOwner("sims_1", "owner-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get("owner-1", "sims_1", "job_1"))
                .isInstanceOf(SimulatorNotFoundException.class);
        verify(jobs, never()).findByIdForSession(any(), any());
    }

    private SimulatorSessionRecord session(LocalDate asof) {
        return new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of("latestCompleteTradingDate", "2026-10-12", "coverageEnd", "2026-10-12"),
                List.of("000651"), Map.of(), Map.of(), "code", "sha256:x", new BigDecimal("100000"),
                LocalDate.of(2026, 10, 8), asof, Map.of(), 0L, "1.0.14", "agreement",
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }

    private SimulatorCatchUpJobRecord job(String id, String status, int completed) {
        return new SimulatorCatchUpJobRecord(id, "owner-1", "sims_1", status,
                List.of(LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 9), LocalDate.of(2026, 10, 12)),
                completed, null, "simadv_1", null,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null);
    }
}
