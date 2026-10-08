package com.helix.quant.backtest;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/** 回测日志分页结果：条目列表 + 分页信息。 */
public record BacktestLogPage(List<BacktestLogEntry> items, PageInfo page) {
}
