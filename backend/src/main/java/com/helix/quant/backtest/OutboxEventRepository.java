package com.helix.quant.backtest;

import java.util.List;

/**
 * Outbox 事件存储端口，对应 {@code outbox_events} 表。
 * {@code claimPending} 用 {@code FOR UPDATE SKIP LOCKED} 抢占待投递事件并累加 attempts；
 * markPublished/markProcessed/markRetry/markFailed 均只在 pending 状态生效，保证并发下的幂等与终态一致。
 */
public interface OutboxEventRepository {
    void insert(OutboxEvent event);
    /**
     * Re-arm the original submission event for a run without creating a new event or run.
     *
     * @return whether a matching submission event exists
     */
    boolean requeueSubmission(String runId);
    List<OutboxEvent> claimPending(int limit);
    void markPublished(String eventId, ExecutionGatewaySubmission submission);
    void markProcessed(String eventId);
    void markRetry(String eventId, String error, int delaySeconds);
    void markFailed(String eventId, String error);
}
