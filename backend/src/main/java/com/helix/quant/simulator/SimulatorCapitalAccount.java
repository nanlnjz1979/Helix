package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 用户模拟盘资金账户：一个虚拟资金池。
 *
 * <p>首次访问时按 {@link SimulatorCapitalService#INITIAL_CAPITAL} 初始化；之后随划拨/结算变动。</p>
 *
 * @param userId 账户归属用户
 * @param initialCapital 初始资金（常量 1000 万），用于计算总收益
 * @param cashBalance 未划拨余额：划拨时减、会话结算时加当前市值
 * @param realizedPnl 已结算会话的累计盈亏（结算值 − 划拨额）
 * @param createdAt 创建时间
 * @param updatedAt 最近变动时间
 */
public record SimulatorCapitalAccount(
        String userId,
        BigDecimal initialCapital,
        BigDecimal cashBalance,
        BigDecimal realizedPnl,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
