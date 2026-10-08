package com.helix.quant.backtest;

import java.util.Optional;

/**
 * 回测结果持久化端口，对应 {@code backtest_results} 表，每个 run 至多一条结果。
 */
public interface BacktestResultRepository {
    /**
     * 幂等插入：run 已有结果时不再写入。
     *
     * @return true 表示本次真正插入；false 表示已存在（重复回传）
     */
    boolean insertIfAbsent(BacktestResult result);

    Optional<BacktestResult> findByRunId(String runId);
}
