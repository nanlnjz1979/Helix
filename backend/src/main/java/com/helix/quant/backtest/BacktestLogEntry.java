package com.helix.quant.backtest;

import java.time.OffsetDateTime;

public record BacktestLogEntry(long sequence, OffsetDateTime occurredAt,
                               String level, String stage, String message) {
}
