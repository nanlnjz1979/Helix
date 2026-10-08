package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 异步 catch-up（补推进）任务的持久化记录。
 *
 * <p>状态机：{@code QUEUED / RUNNING → SUCCEEDED / FAILED / CANCELLED}。任务按
 * {@code plannedDates} 顺序逐日推进，{@code completedDays} 为已完成日数，
 * {@code plannedDates[completedDays]} 即下一个待推进的交易日。</p>
 *
 * <p>分布式租约：{@code claimToken} + {@code claimUntil} 保证同一任务同一时刻仅被一个实例处理，
 * 租约过期后其它实例可接管（见 {@code claimNext}）。</p>
 */
public record SimulatorCatchUpJobRecord(
        String id,
        String ownerId,
        String sessionId,
        String status,
        List<LocalDate> plannedDates,
        int completedDays,
        // 当前正在推进的交易日/推进 ID；为空表示处于两日之间的间隙
        LocalDate currentTradeDate,
        String currentAdvanceId,
        String stopReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        // 持有者令牌与租约到期时间，用于跨实例独占
        String claimToken,
        OffsetDateTime claimUntil) {
}
