package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 模拟会话仓储。
 *
 * <p>{@code findByIdForUpdate} 使用行级锁（SELECT ... FOR UPDATE）用于推进事务串行化；
 * {@code updatePortfolioState} 以版本号作乐观锁条件更新；{@code updateStatus} 的 ownerId 条件
 * 兼顾归属校验与状态跃迁控制。</p>
 */
public interface SimulatorSessionRepository {
    /** 按会话 ID 查询。 */
    Optional<SimulatorSessionRecord> findById(String sessionId);

    /** 按会话 ID 加行锁查询（须在事务内使用）。 */
    Optional<SimulatorSessionRecord> findByIdForUpdate(String sessionId);

    /** 按会话 + 归属用户查询（越权时返回空）。 */
    Optional<SimulatorSessionRecord> findByIdForOwner(String sessionId, String ownerId);

    /** 列出用户会话（按更新时间倒序）。 */
    List<SimulatorSessionRecord> listByOwner(String ownerId, int limit);

    /** 按状态列出会话（按更新时间升序，供调度器轮询）。 */
    List<SimulatorSessionRecord> listByStatus(String status, int limit);

    /** 插入会话。 */
    SimulatorSessionRecord insert(SimulatorSessionRecord session);

    /** 以版本号为乐观锁更新组合状态与 asofDate；返回是否更新成功。 */
    boolean updatePortfolioState(String sessionId, long expectedVersion, Map<String, Object> portfolioState,
                                 LocalDate asofDate, long nextVersion);

    /** 条件状态跃迁（仅当当前状态等于 fromStatus 时生效）；返回是否更新成功。 */
    boolean updateStatus(String sessionId, String ownerId, String fromStatus, String toStatus);

    /** 无条件状态更新（仍带归属校验）；返回是否更新成功。 */
    boolean updateStatus(String sessionId, String ownerId, String toStatus);
}
