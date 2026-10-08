package com.helix.quant.backtest;

import java.time.OffsetDateTime;

/** 单条回测日志：序号、时间（UTC 偏移）、级别、阶段与文本。 */
public record BacktestLogEntry(long sequence, OffsetDateTime occurredAt,
                               String level, String stage, String message) {
}
