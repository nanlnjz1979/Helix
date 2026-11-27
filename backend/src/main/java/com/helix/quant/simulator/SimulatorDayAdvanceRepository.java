package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 单日推进记录的仓储。
 *
 * <p>方法名体现状态机语义：{@code markRunning/markSucceeded/markFailed} 均为条件更新（仅当处于
 * 允许的源状态时才生效），{@code requeueFailed} 把失败/取消的推进重置回 QUEUED 以便重试。</p>
 */
public interface SimulatorDayAdvanceRepository {
    /** 按推进 ID 查询。 */
    Optional<SimulatorDayAdvanceRecord> findById(String advanceId);

    /** 按会话 + 推进 ID 查询（同时校验推进归属该会话）。 */
    Optional<SimulatorDayAdvanceRecord> findByIdForSession(String sessionId, String advanceId);

    /** 查询某交易日已成功的推进。 */
    Optional<SimulatorDayAdvanceRecord> findSucceeded(String sessionId, LocalDate tradeDate);

    /** 查询某交易日最新一条推进（不论状态）。 */
    Optional<SimulatorDayAdvanceRecord> findBySessionAndTradeDate(String sessionId, LocalDate tradeDate);

    /** 查询会话当前进行中（QUEUED/RUNNING）的推进。 */
    Optional<SimulatorDayAdvanceRecord> findInFlight(String sessionId);

    /** 分页查询会话的推进记录（按交易日倒序）。 */
    List<SimulatorDayAdvanceRecord> listBySession(String sessionId, int offset, int limit);

    /** 插入新推进记录。 */
    SimulatorDayAdvanceRecord insert(SimulatorDayAdvanceRecord advance);

    /** 将失败/取消的推进重置为 QUEUED 并刷新请求体，返回更新后的记录。 */
    SimulatorDayAdvanceRecord requeueFailed(String advanceId, Map<String, Object> request,
                                            String idempotencyKey, long portfolioStateVersionBefore);

    /** 关联 Gateway 请求 ID 与异步任务 ID。 */
    void attachGateway(String advanceId, String gatewayRequestId, String celeryTaskId);

    /** QUEUED → RUNNING（条件更新，非 QUEUED 时静默不生效）。 */
    void markRunning(String advanceId);

    /** 置为 SUCCEEDED，并写入成功后版本与结果摘要。 */
    void markSucceeded(String advanceId, long versionAfter, Map<String, Object> resultSummary);

    /** 置为 FAILED，并记录错误码与结果摘要。 */
    void markFailed(String advanceId, String errorCode, Map<String, Object> resultSummary);

    /** 判断推进是否已成功（用于回调幂等判定）。 */
    boolean alreadySucceeded(String advanceId);
}
