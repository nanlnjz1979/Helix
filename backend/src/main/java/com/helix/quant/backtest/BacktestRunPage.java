package com.helix.quant.backtest;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record BacktestRunPage(List<BacktestRunResponse> items, PageInfo page) {
}
