package com.helix.quant.backtest;

/**
 * 结果接收结果：{@code duplicate} 表示已有结果，{@code ignored} 表示运行已被其他终态赢家结束，
 * 本次迟到结果未落库、未结算且未释放配额。
 */
public record BacktestResultAcceptance(String resultId, boolean duplicate, boolean ignored) {
    public BacktestResultAcceptance(String resultId, boolean duplicate) {
        this(resultId, duplicate, false);
    }
}
