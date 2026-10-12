package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 模拟盘资金账户仓储。
 *
 * <p>{@code findByUserForUpdate} 使用行级锁（SELECT ... FOR UPDATE）串行化同一用户的
 * 划拨/结算，避免并发超额；调用方须在事务内使用。</p>
 */
public interface SimulatorCapitalAccountRepository {
    /** 按用户查询账户。 */
    Optional<SimulatorCapitalAccount> findByUser(String userId);

    /** 按用户加行锁查询（须在事务内使用）。 */
    Optional<SimulatorCapitalAccount> findByUserForUpdate(String userId);

    /** 插入账户（首次初始化）；已存在时不覆盖（ON CONFLICT DO NOTHING）。 */
    SimulatorCapitalAccount insertIfAbsent(SimulatorCapitalAccount account);

    /** 更新余额与已实现盈亏；返回是否更新成功。 */
    boolean updateBalances(String userId, BigDecimal cashBalance, BigDecimal realizedPnl);

    /** 追加一条流水。 */
    void appendLedger(SimulatorCapitalLedgerEntry entry);

    /** 查询最近流水（按时间倒序）。 */
    List<SimulatorCapitalLedgerEntry> listLedger(String userId, int limit);

    /** 各会话最近一次结算归还的金额（用于账户总览里已停止会话的展示）。 */
    java.util.Map<String, BigDecimal> latestSettleValues(String userId);

    /**
     * 会话 → 该会话已记录的资金流水类型集合（{@code ALLOCATE}/{@code SETTLE}）。
     *
     * <p>只给历史会话回填用：判断哪些会话还缺哪一条流水，正常业务路径不需要。</p>
     */
    java.util.Map<String, java.util.Set<String>> ledgerEntryTypesBySession(String userId);
}
