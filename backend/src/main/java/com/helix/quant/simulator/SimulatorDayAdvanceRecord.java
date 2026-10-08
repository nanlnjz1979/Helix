package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 单日推进（advance）的持久化记录，一次推进对应模拟会话的一个交易日。
 *
 * <p>状态机：{@code QUEUED → RUNNING → SUCCEEDED / FAILED}；{@code FAILED / CANCELLED}
 * 可经 {@code requeueFailed} 回到 {@code QUEUED} 重试，{@code SUCCEEDED} 为不可回退的终态。</p>
 *
 * <p>乐观锁：{@code portfolioStateVersionBefore} 为提交时会话的组合版本，回调成功时要求其
 * 与当前版本一致，成功后写为 {@code portfolioStateVersionAfter}（= Before + 1）。</p>
 */
public record SimulatorDayAdvanceRecord(
        String id,
        String sessionId,
        LocalDate tradeDate,
        // 状态机见类注释
        String status,
        // 幂等键，默认 sessionId:tradeDate，透传 Gateway 防止同一交易日重复执行
        String idempotencyKey,
        // 提交给 Gateway 的 SimDaySpec 快照
        Map<String, Object> request,
        String gatewayRequestId,
        String celeryTaskId,
        String errorCode,
        Map<String, Object> resultSummary,
        long portfolioStateVersionBefore,
        Long portfolioStateVersionAfter,
        OffsetDateTime createdAt,
        OffsetDateTime finishedAt) {
}
