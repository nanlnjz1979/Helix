package com.helix.quant.backtest;

/** 事件接收结果：{@code duplicate} 为 true 表示该 eventId 已存在（幂等命中，未重复处理）。 */
public record BacktestEventAcceptance(String eventId, boolean duplicate) {
}
