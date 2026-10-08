package com.helix.quant.backtest;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/**
 * 回测列表分页结果：items 为当前页，page 携带游标（nextCursor/hasNext/总数）等分页信息。
 */
public record BacktestRunPage(List<BacktestRunResponse> items, PageInfo page) {
}
