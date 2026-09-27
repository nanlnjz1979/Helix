package com.helix.quant.backtest;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record BacktestLogPage(List<BacktestLogEntry> items, PageInfo page) {
}
