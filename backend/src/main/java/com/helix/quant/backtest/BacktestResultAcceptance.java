package com.helix.quant.backtest;

/** 结果接收结果：{@code duplicate} 为 true 表示该 resultId 已存在（幂等命中，未重复处理）。 */
public record BacktestResultAcceptance(String resultId, boolean duplicate) {
}
