package com.helix.quant.backtest;

/** 对比两次回测的请求体：leftRunId 为基准（左），rightRunId 为对照（右）。 */
public record CompareBacktestsRequest(String leftRunId, String rightRunId) {
}
