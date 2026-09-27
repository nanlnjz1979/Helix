package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OutboxPublisherServiceTest {
    private OutboxEventRepository repository;
    private ExecutionGatewayClient gateway;
    private BacktestRunRepository runs;
    private BacktestSubmissionFailureService submissionFailures;
    private OutboxPublisherService service;

    @BeforeEach
    void setUp() {
        repository = mock(OutboxEventRepository.class);
        gateway = mock(ExecutionGatewayClient.class);
        runs = mock(BacktestRunRepository.class);
        submissionFailures = mock(BacktestSubmissionFailureService.class);
        service = new OutboxPublisherService(repository, gateway, runs, submissionFailures, 3);
    }

    @Test
    void publishesClaimedEventAndMarksItPublished() {
        OutboxEvent event = event("obx_1", 1);
        ExecutionGatewaySubmission submission = new ExecutionGatewaySubmission("gw_1", "celery_1", "backtest");
        when(repository.claimPending(10)).thenReturn(List.of(event));
        when(gateway.publish(event)).thenReturn(submission);

        assertThat(service.publishBatch(10)).isEqualTo(1);

        verify(gateway).publish(event);
        verify(repository).markPublished("obx_1", submission);
        verify(runs).markQueued("bt_1", submission);
        verify(repository, never()).markFailed(anyString(), anyString());
    }

    @Test
    void failedDeliveryIsScheduledForRetry() {
        OutboxEvent event = event("obx_2", 1);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        doThrow(new RuntimeException("gateway down")).when(gateway).publish(event);

        assertThat(service.publishBatch(10)).isZero();

        verify(repository).markRetry("obx_2", "gateway down", 30);
    }

    @Test
    void recordsAVisibleLogWhenTheGatewayIsUnavailable() {
        OutboxEvent event = event("obx_log", 1);
        BacktestEventRepository runLogs = mock(BacktestEventRepository.class);
        OutboxPublisherService loggingService = new OutboxPublisherService(
                repository, gateway, runs, submissionFailures, 3, runLogs);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        doThrow(new RuntimeException("Execution Gateway 尚未配置")).when(gateway).publish(event);

        loggingService.publishBatch(10);

        verify(runLogs).upsertSubmissionLog("bt_1", "info", "正在提交回测，等待执行器接收");
        verify(runLogs).upsertSubmissionLog("bt_1", "warning",
                "执行器暂时不可用，将在 30 秒后重试：Execution Gateway 尚未配置");
        verify(runs, atLeastOnce()).noteActiveStage("bt_1", "submitting");
    }

    @Test
    void exhaustedDeliveryIsMarkedFailed() {
        OutboxEvent event = event("obx_3", 3);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        doThrow(new RuntimeException("gateway down")).when(gateway).publish(event);

        service.publishBatch(10);

        verify(repository).markFailed("obx_3", "gateway down");
        verify(submissionFailures).fail("bt_1", "gateway down");
    }

    @Test
    void doesNotRefundWhenGatewayAcceptedButLocalPersistenceFails() {
        OutboxEvent event = event("obx_4", 3);
        ExecutionGatewaySubmission submission = new ExecutionGatewaySubmission("gw_4", "celery_4", "backtest");
        when(repository.claimPending(10)).thenReturn(List.of(event));
        when(gateway.publish(event)).thenReturn(submission);
        doThrow(new IllegalStateException("local database unavailable"))
                .when(runs).markQueued("bt_1", submission);

        service.publishBatch(10);

        verify(repository).markRetry("obx_4", "local database unavailable", 90);
        verify(repository, never()).markFailed(anyString(), anyString());
        verifyNoInteractions(submissionFailures);
    }

    @Test
    void sendsCancellationToGatewayWithoutSerializingItAsARunSpec() {
        OutboxEvent event = new OutboxEvent("obx_cancel", "backtest_run", "bt_1", "BACKTEST_CANCEL_REQUESTED",
                Map.of("runId", "bt_1"), OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), 1);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        when(runs.findCeleryTaskId("bt_1")).thenReturn(java.util.Optional.of("celery_1"));

        assertThat(service.publishBatch(10)).isEqualTo(1);

        verify(gateway).cancel("bt_1");
        verify(repository).markProcessed("obx_cancel");
        verify(gateway, never()).publish(event);
        verifyNoInteractions(submissionFailures);
    }

    @Test
    void cancelsCreatedRunLocallyWhenGatewayHasNoTaskCorrelation() {
        OutboxEvent event = new OutboxEvent("obx_cancel_local", "backtest_run", "bt_1", "BACKTEST_CANCEL_REQUESTED",
                Map.of("runId", "bt_1"), OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), 1);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        when(runs.findCeleryTaskId("bt_1")).thenReturn(java.util.Optional.empty());

        assertThat(service.publishBatch(10)).isEqualTo(1);

        verify(submissionFailures).cancel("bt_1", "cancelled_before_gateway_submission");
        verify(repository).markProcessed("obx_cancel_local");
        verifyNoInteractions(gateway);
    }

    @Test
    void doesNotSubmitACancellationPendingRunToTheGateway() {
        OutboxEvent event = event("obx_submit_cancelled", 1);
        when(repository.claimPending(10)).thenReturn(List.of(event));
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.CANCELLING)));

        assertThat(service.publishBatch(10)).isEqualTo(1);

        verify(submissionFailures).cancel("bt_1", "cancelled_before_gateway_submission");
        verify(repository).markProcessed("obx_submit_cancelled");
        verifyNoInteractions(gateway);
    }

    private static OutboxEvent event(String id, int attempts) {
        return new OutboxEvent(id, "backtest_run", "bt_1", "BACKTEST_SUBMIT_REQUESTED", Map.of("runId", "bt_1"),
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), attempts);
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 0,
                "cancellation_requested", "idem-1", Map.of(),
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC));
    }
}
