package com.helix.quant.entitlement;

import java.math.BigDecimal;

/** 回测积分账本的持久化边界（冻结/结算/退款，均须幂等）。 */
public interface PointsLedgerRepository {
    /** 冻结用户积分；幂等键为 BACKTEST_HOLD:runId。 */
    PointsHold hold(String userId, String runId, BigDecimal amount);

    /** 按实际消耗结算；幂等键为 BACKTEST_SETTLE:runId。 */
    PointsSettlement settle(String userId, String runId, BigDecimal actualAmount, String reason);

    /** 全额退款；幂等键为 BACKTEST_REFUND:runId。 */
    PointsSettlement refund(String userId, String runId, String reason);

    /** 查询某 run 的结算记录；须校验 run 归属。 */
    java.util.Optional<PointsSettlement> findSettlement(String userId, String runId);
}
