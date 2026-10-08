package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 回测执行事件（由执行侧回调写入）。
 *
 * <p>{@code sequence} 为 run 内单调递增序号，用于 SSE 断点续传（Last-Event-ID）；
 * {@code payloadSha256} 为 payload 规范化后的校验和，用于幂等去重与防篡改；{@code type}
 * 通常对应 {@link BacktestRunStatus} 的状态名或 {@code progress}。另提供省略
 * {@code celeryTaskId} 的便捷构造器。</p>
 */
public record BacktestEvent(String eventId, String runId, String celeryTaskId, long sequence,
                            OffsetDateTime occurredAt, String type,
                            Map<String, Object> payload, String payloadSha256) {
    public BacktestEvent(String eventId, String runId, long sequence,
                         OffsetDateTime occurredAt, String type,
                         Map<String, Object> payload, String payloadSha256) {
        this(eventId, runId, null, sequence, occurredAt, type, payload, payloadSha256);
    }
}
