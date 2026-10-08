package com.helix.quant.backtest;

import java.util.List;

/** 事件回放结果：当前运行快照 + 需补发的事件列表。 */
public record BacktestEventReplay(BacktestRunSnapshot snapshot, List<BacktestEvent> events) { }
