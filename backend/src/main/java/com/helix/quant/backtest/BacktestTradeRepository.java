package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;

/**
 * 回测成交明细持久化端口，对应 {@code backtest_trades} 表。
 * {@code replaceForRun} 为可选能力（默认空实现），未启用明细持久化的部署可不实现。
 */
public interface BacktestTradeRepository {
    BacktestTradePage findPage(String runId, String ownerId, String cursor, int pageSize,
                               String symbol, String side, LocalDate date);

    default void replaceForRun(String runId, String ownerId, List<BacktestTrade> items) {
        // Optional for deployments that have not enabled normalized detail persistence yet.
    }
}
