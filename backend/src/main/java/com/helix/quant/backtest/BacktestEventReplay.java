package com.helix.quant.backtest;

import java.util.List;

public record BacktestEventReplay(BacktestRunSnapshot snapshot, List<BacktestEvent> events) { }
