package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 回测报价（预估价）。
 *
 * <p>积分口径：{@code quotedPoints} 为预估总消耗（4 位小数），{@code availablePoints}/
 * {@code heldPoints} 为账户可用/冻结余额；{@code expiresAt} 为报价有效期；
 * {@code pricingSnapshot} 记录计价参数快照以便审计，{@code limits} 为账户限额。</p>
 */
public record BacktestQuote(
        BigDecimal quotedPoints,
        BigDecimal availablePoints,
        BigDecimal heldPoints,
        int policyVersion,
        OffsetDateTime createdAt,
        OffsetDateTime expiresAt,
        Map<String, Object> pricingSnapshot,
        Map<String, Object> limits) {
}
