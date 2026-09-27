package com.helix.quant.backtest;

import java.util.List;

public interface OutboxEventRepository {
    void insert(OutboxEvent event);
    List<OutboxEvent> claimPending(int limit);
    void markPublished(String eventId, ExecutionGatewaySubmission submission);
    void markProcessed(String eventId);
    void markRetry(String eventId, String error, int delaySeconds);
    void markFailed(String eventId, String error);
}
