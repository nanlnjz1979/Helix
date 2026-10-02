package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;

public interface BacktestTradeRepository {
    BacktestTradePage findPage(String runId, String ownerId, String cursor, int pageSize,
                               String symbol, String side, LocalDate date);

    default void replaceForRun(String runId, String ownerId, List<BacktestTrade> items) {
        // Optional for deployments that have not enabled normalized detail persistence yet.
    }
}
