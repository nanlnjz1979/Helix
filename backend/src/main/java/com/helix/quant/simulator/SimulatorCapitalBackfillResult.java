package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.util.List;

/**
 * 历史会话资金流水回填的结果，供运维任务打印差异与核对。
 *
 * @param dryRun 是否为预演（true 表示只计算、未落库）
 * @param allocatedCount 补记的划拨笔数
 * @param settledCount 补记的结算笔数
 * @param allocatedTotal 补记划拨金额合计
 * @param settledTotal 补记结算金额合计
 * @param cashBalanceBefore 回填前可用余额
 * @param cashBalanceAfter 回填后可用余额
 * @param realizedPnlBefore 回填前已实现盈亏
 * @param realizedPnlAfter 回填后已实现盈亏
 * @param entries 逐条补记明细
 */
public record SimulatorCapitalBackfillResult(
        boolean dryRun,
        int allocatedCount,
        int settledCount,
        BigDecimal allocatedTotal,
        BigDecimal settledTotal,
        BigDecimal cashBalanceBefore,
        BigDecimal cashBalanceAfter,
        BigDecimal realizedPnlBefore,
        BigDecimal realizedPnlAfter,
        List<Entry> entries) {

    /** 一条补记流水。 */
    public record Entry(String sessionId, String entryType, BigDecimal amount, BigDecimal cashBalanceAfter) {
    }

    /** 是否没有任何缺口需要补。 */
    public boolean isEmpty() {
        return allocatedCount == 0 && settledCount == 0;
    }
}
