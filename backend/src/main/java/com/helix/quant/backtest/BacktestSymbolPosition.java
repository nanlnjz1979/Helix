package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 单个标的在某一天的一条持仓记录（只带该股的日期/数量/市值）。
 *
 * <p>结果页要在净值图上叠加个股走势，需要的是「这只票在整个回测期内的每日价格」。
 * 结果里没有逐日行情，但持仓快照的 {@code marketValue / quantity} 就是当日收盘价
 * （与成交价同一口径，都是复权后价格），所以按 symbol 把持仓快照拉出来即可反推出价格序列。
 * 这里只投影三个字段，是为了让一次请求的体积跟「持有天数」成正比，而不是跟持仓表全量成正比。</p>
 */
public record BacktestSymbolPosition(
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate date,
        BigDecimal quantity,
        BigDecimal marketValue) {
}
