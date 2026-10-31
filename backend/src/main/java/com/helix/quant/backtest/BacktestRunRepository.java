package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 回测运行持久化端口，对应 {@code backtest_runs} 表。
 *
 * <p>状态推进方法（markQueued/markCancelling/markCancelled/markSubmissionFailed）均为条件更新，
 * 返回布尔值表示本次是否真正发生了状态迁移，用于并发下的乐观控制。接口提供默认实现是为兼容
 * 尚未启用这些能力的部署（如内存/精简实现）。
 */
public interface BacktestRunRepository {
    BacktestRunPage findPage(String ownerId, String status, String cursor, int pageSize);

    Optional<BacktestRunSnapshot> findById(String runId);

    /**
     * 在当前事务内锁定并读取运行。状态推进和终态副作用必须先取得该锁，避免 Watchdog、事件回调和
     * 结果回传同时成为赢家。默认实现仅用于内存/精简实现兼容，生产 JDBC 实现必须使用行锁。
     */
    default Optional<BacktestRunSnapshot> findByIdForUpdate(String runId) {
        return findById(runId);
    }

    /** 按 (ownerId, idempotencyKey) 查找，用于创建/重试的幂等去重。 */
    Optional<BacktestRunSnapshot> findByIdempotencyKey(String ownerId, String idempotencyKey);

    /** 带归属校验的查询：非本人运行返回空，防止越权读取。 */
    Optional<BacktestRunSnapshot> findByIdForOwner(String runId, String ownerId);

    /**
     * 带归属校验的详情查询，同时补充当前目录名称和已落库结果摘要。
     *
     * <p>默认实现保留内存/精简仓储兼容；JDBC 仓储通过一次联表查询返回完整详情，避免详情页
     * 与列表页对同一结果摘要出现不一致。</p>
     */
    default Optional<BacktestRunResponse> findDetailByIdForOwner(String runId, String ownerId) {
        return findByIdForOwner(runId, ownerId).map(BacktestRunResponse::from);
    }

    /** 统计排在给定 (createdAt, runId) 之前、处于 queued/submitting 的运行数，用于展示排队位次。 */
    default int countQueuedAhead(OffsetDateTime createdAt, String runId) {
        return 0;
    }

    /** 插入新运行；幂等键冲突时抛 DuplicateKeyException，由上层回查已有记录。 */
    BacktestRunSnapshot insert(BacktestRunSnapshot snapshot);

    /**
     * 条件推进状态：仅当运行仍处于 {@code expected} 时才写入。
     *
     * <p>状态机的合法性判断是「先读后写」，读到的状态在写入时可能已经过时。回调并发到达时，
     * 一条晚到的 running 事件会把刚写进去的 failed 又改回 running；带上读到的状态做谓词，
     * 后到者影响 0 行，由调用方决定是否放弃副作用。</p>
     *
     * @return 是否真的发生了迁移
     */
    boolean updateStatus(String runId, BacktestRunStatus expected, BacktestRunStatus status,
                         int progress, String currentStage);

    void recordErrorCode(String runId, String errorCode);

    /** 提交失败兜底：把 created/submitting/cancelling 置为 failed；返回是否发生迁移。 */
    boolean markSubmissionFailed(String runId);

    /** 记录网关受理结果（gatewayRequestId/celeryTaskId/queueName）并推进到 queued（或取消中保持 cancelling）。 */
    void markQueued(String runId, ExecutionGatewaySubmission submission);

    /** 在不改变状态的前提下刷新 current_stage，仅对 created/submitting 生效。 */
    default void noteActiveStage(String runId, String stage) {
    }

    /** 请求取消：把可取消状态置为 cancelling；返回是否发生迁移。 */
    boolean markCancelling(String runId, String ownerId);

    /** 确认取消：仅 cancelling → cancelled；返回是否发生迁移。 */
    boolean markCancelled(String runId);

    /** 读取已关联的 Celery 任务 ID，用于结果回传时的任务关联校验与取消投递。 */
    default Optional<String> findCeleryTaskId(String runId) {
        return Optional.empty();
    }

    /** Watchdog 粗筛候选；真正的超时判断必须在加锁后重新读取上下文。 */
    default List<BacktestWatchdogCandidate> findWatchdogCandidates(OffsetDateTime activeBefore, int limit) {
        return List.of();
    }

    /** 锁定运行并返回最近活动时间、执行起点与冻结的墙钟上限。 */
    default Optional<BacktestWatchdogContext> findWatchdogContextForUpdate(String runId) {
        return Optional.empty();
    }

    /** 带预期状态条件地把运行迁移到 Watchdog 终态；返回是否由本次调用赢得迁移。 */
    default boolean markWatchdogTerminal(String runId, BacktestRunStatus expected,
                                         BacktestRunStatus next, int progress, String stage,
                                         String errorCode) {
        return false;
    }
}
