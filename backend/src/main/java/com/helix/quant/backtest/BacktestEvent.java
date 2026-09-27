package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.Map;

public record BacktestEvent(String eventId, String runId, String celeryTaskId, long sequence,
                            OffsetDateTime occurredAt, String type,
                            Map<String, Object> payload, String payloadSha256) {
    public BacktestEvent(String eventId, String runId, long sequence,
                         OffsetDateTime occurredAt, String type,
                         Map<String, Object> payload, String payloadSha256) {
        this(eventId, runId, null, sequence, occurredAt, type, payload, payloadSha256);
    }
}
