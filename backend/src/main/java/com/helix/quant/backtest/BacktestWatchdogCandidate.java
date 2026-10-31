package com.helix.quant.backtest;

import java.time.OffsetDateTime;

/** Watchdog 轮询看到的非终态运行摘要；真正回收前会在事务内重新读取并加行锁。 */
public record BacktestWatchdogCandidate(String runId, BacktestRunStatus status,
                                        OffsetDateTime lastActivityAt,
                                        OffsetDateTime executionStartedAt,
                                        long wallSeconds) { }
