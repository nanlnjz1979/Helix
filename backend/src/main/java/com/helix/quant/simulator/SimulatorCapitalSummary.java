package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.util.List;

/**
 * 资金账户总览响应体。
 *
 * <p>口径：{@code totalAssets = cashBalance + activeValue}；
 * {@code totalPnl = totalAssets - initialCapital = realizedPnl + 浮动盈亏}。</p>
 *
 * @param initialCapital 初始资金（1000 万）
 * @param cashBalance 未划拨余额
 * @param allocated 已划拨（未停止会话的初始资金合计）
 * @param activeValue 未停止会话的最新总市值合计
 * @param realizedPnl 已实现盈亏（已停止会话结算产生）
 * @param unrealizedPnl 浮动盈亏（未停止会话：最新总市值 − 初始资金）
 * @param totalAssets 总资产
 * @param totalPnl 总收益
 * @param totalReturnRate 总收益率（totalPnl / initialCapital）
 * @param sessions 各会话占用明细
 */
public record SimulatorCapitalSummary(
        BigDecimal initialCapital,
        BigDecimal cashBalance,
        BigDecimal allocated,
        BigDecimal activeValue,
        BigDecimal realizedPnl,
        BigDecimal unrealizedPnl,
        BigDecimal totalAssets,
        BigDecimal totalPnl,
        BigDecimal totalReturnRate,
        List<SessionPosition> sessions) {

    /**
     * 单个会话对资金账户的占用。
     *
     * @param sessionId 会话 ID
     * @param status 会话状态
     * @param allocated 划拨给该会话的启动资金
     * @param currentValue 当前总市值（未停止为最新净值，已停止为结算值）
     * @param pnl 该会话盈亏（currentValue − allocated）
     * @param valuationComplete 当前总市值是否估值完整（缺行情价时为 false）
     */
    public record SessionPosition(
            String sessionId,
            String status,
            BigDecimal allocated,
            BigDecimal currentValue,
            BigDecimal pnl,
            boolean valuationComplete) {
    }
}
