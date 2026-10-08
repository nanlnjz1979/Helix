package com.helix.quant.backtest;

import java.util.Optional;

/** 回测资源用量仓储：按 (ownerId, runId) 幂等 upsert 与查询。 */
public interface BacktestResourceUsageRepository {
    void upsert(BacktestResourceUsage usage);

    Optional<BacktestResourceUsage> findForOwner(String ownerId, String runId);
}
