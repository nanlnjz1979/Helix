package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Outbox 事件（事务性发件箱）：与业务操作同事务写入，后台由 {@link OutboxPublisherService} 轮询投递。
 *
 * <p>eventId 为事件唯一键与请求幂等键；aggregateType/aggregateId 标识聚合（回测为
 * {@code backtest_run}/{runId}）；eventType 决定处理分支（如 BACKTEST_SUBMIT_REQUESTED、
 * BACKTEST_CANCEL_REQUESTED）；availableAt 为可投递时间（用于退避重试）；attempts 为已尝试次数。
 */
public record OutboxEvent(String eventId, String aggregateType, String aggregateId,
                          String eventType, Map<String, Object> payload,
                          OffsetDateTime availableAt, int attempts) {
    public OutboxEvent(String eventId, String aggregateType, String aggregateId,
                       String eventType, Map<String, Object> payload,
                       OffsetDateTime availableAt) {
        this(eventId, aggregateType, aggregateId, eventType, payload, availableAt, 0);
    }
}
