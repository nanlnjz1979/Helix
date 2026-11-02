package com.helix.quant.simulator;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 异步 catch-up 任务仓储。
 *
 * <p>{@code claimNext} 通过租约（claimToken + claimUntil）+ SKIP LOCKED 实现跨实例的任务独占；
 * 其余变更方法多以 claimToken 作为条件，保证只有当前持有者才能推进任务状态。</p>
 */
public interface SimulatorCatchUpJobRepository {
    /** 插入任务。 */
    SimulatorCatchUpJobRecord insert(SimulatorCatchUpJobRecord job);

    /** 按会话 + 任务 ID 查询（校验归属）。 */
    Optional<SimulatorCatchUpJobRecord> findByIdForSession(String sessionId, String jobId);

    /** 查询会话当前活跃（QUEUED/RUNNING）的任务。 */
    Optional<SimulatorCatchUpJobRecord> findActiveBySession(String sessionId);

    /** 认领下一个可执行任务并写入租约；无可认领任务时返回空。 */
    Optional<SimulatorCatchUpJobRecord> claimNext(String claimToken, Duration lease);

    /** 关联当前推进到任务（仅持有者可写）；返回是否成功。 */
    boolean attachAdvance(String jobId, String claimToken, LocalDate tradeDate, String advanceId);

    /** 标记推进成功并推进任务进度（会话非 RUNNING 时可能转 CANCELLED）；返回影响行数。 */
    int completeAdvance(String advanceId, String sessionStatus);

    /** 标记推进失败并终止任务；返回影响行数。 */
    int failAdvance(String advanceId, String stopReason);

    /**
     * 跳过当前推进日（该日无行情，如法定节假日），继续推进计划里的下一天。
     *
     * <p>与 {@link #failAdvance} 的区别：失败会终止整个任务，跳过只推进游标。</p>
     */
    int skipAdvance(String advanceId);

    /** 结束任务（仅持有者可写）；返回影响行数。 */
    int finish(String jobId, String claimToken, String status, String stopReason);

    /** 释放租约（幂等清理）。 */
    void releaseClaim(String jobId, String claimToken);

    /** 判断会话是否存在活跃任务（调度器据此跳过自动推进）。 */
    boolean hasActiveJob(String sessionId);
}
