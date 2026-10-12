package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.util.List;

/**
 * 账户级模拟资金总资产走势。
 *
 * <p>按日合成：{@code totalAssets = cashBalance + activeValue}，口径与 {@link SimulatorCapitalSummary} 一致。</p>
 *
 * @param days 请求的回溯天数（已钳制）
 * @param initialCapital 账户初始资金
 * @param points 按日期升序的走势点
 */
public record SimulatorCapitalEquityCurve(
        int days,
        BigDecimal initialCapital,
        List<Point> points) {

    /**
     * 单日资金点。
     *
     * @param date 交易/事件日（ISO-8601 local date）
     * @param totalAssets 总资产
     * @param cashBalance 未划拨余额
     * @param activeValue 未结算会话市值合计
     */
    public record Point(
            String date,
            BigDecimal totalAssets,
            BigDecimal cashBalance,
            BigDecimal activeValue) {
    }
}
