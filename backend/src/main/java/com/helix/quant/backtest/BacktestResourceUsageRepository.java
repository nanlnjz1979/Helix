package com.helix.quant.backtest;

import java.util.Optional;

public interface BacktestResourceUsageRepository {
    void upsert(BacktestResourceUsage usage);

    Optional<BacktestResourceUsage> findForOwner(String ownerId, String runId);
}
