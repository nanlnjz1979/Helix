package com.helix.quant.backtest;

import java.time.OffsetDateTime;

/** 加行锁后的 Watchdog 上下文，用于避免候选查询与最终终态迁移之间的竞态。 */
public record BacktestWatchdogContext(BacktestRunSnapshot run,
                                      OffsetDateTime lastActivityAt,
                                      OffsetDateTime executionStartedAt,
                                      long wallSeconds) { }
