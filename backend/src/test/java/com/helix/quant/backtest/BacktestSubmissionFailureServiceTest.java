package com.helix.quant.backtest;

import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.PointsLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.*;

class BacktestSubmissionFailureServiceTest {
    private BacktestRunRepository runs;
    private BacktestQuotaService quotaService;
    private PointsLedgerRepository pointsLedger;
    private BacktestSubmissionFailureService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        quotaService = mock(BacktestQuotaService.class);
        pointsLedger = mock(PointsLedgerRepository.class);
        service = new BacktestSubmissionFailureService(runs, quotaService, pointsLedger);
    }

    @Test
    void marksCreatedRunFailedAndReleasesQuotaAndHeldPoints() {
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.CREATED)));
        when(runs.markSubmissionFailed("bt_1")).thenReturn(true);

        service.fail("bt_1", "gateway down");

        verify(runs).markSubmissionFailed("bt_1");
        verify(quotaService).release("usr_1", "bt_1");
        verify(pointsLedger).refund("usr_1", "bt_1", "gateway down");
    }

    @Test
    void doesNotReleaseOrRefundWhenRunHasAlreadyBeenAccepted() {
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.QUEUED)));

        service.fail("bt_1", "gateway down");

        verify(runs, never()).markSubmissionFailed(anyString());
        verifyNoInteractions(quotaService, pointsLedger);
    }

    @Test
    void alsoCleansUpCancellationRequestedRunWithoutGatewayTask() {
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.CANCELLING)));
        when(runs.markSubmissionFailed("bt_1")).thenReturn(true);

        service.fail("bt_1", "gateway down");

        verify(runs).markSubmissionFailed("bt_1");
        verify(quotaService).release("usr_1", "bt_1");
        verify(pointsLedger).refund("usr_1", "bt_1", "gateway down");
    }

    @Test
    void repeatedCleanupForFailedRunIsIdempotentAtCollaborators() {
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.FAILED)));

        service.fail("bt_1", "gateway down");
        service.fail("bt_1", "gateway down");

        verify(quotaService, times(2)).release("usr_1", "bt_1");
        verify(pointsLedger, times(2)).refund("usr_1", "bt_1", "gateway down");
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 0,
                "created", "idem-1", Map.of(),
                OffsetDateTime.of(2026, 8, 29, 10, 0, 0, 0, ZoneOffset.UTC));
    }
}
