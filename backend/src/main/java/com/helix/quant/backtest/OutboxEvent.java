package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.Map;

public record OutboxEvent(String eventId, String aggregateType, String aggregateId,
                          String eventType, Map<String, Object> payload,
                          OffsetDateTime availableAt, int attempts) {
    public OutboxEvent(String eventId, String aggregateType, String aggregateId,
                       String eventType, Map<String, Object> payload,
                       OffsetDateTime availableAt) {
        this(eventId, aggregateType, aggregateId, eventType, payload, availableAt, 0);
    }
}
