package com.helix.quant.entitlement;

import java.math.BigDecimal;

/**
 * 积分账户余额快照。
 *
 * @param availableBalance 可用余额
 * @param heldBalance      冻结（预扣）余额
 * @param expiredBalance   已过期余额
 */
public record PointsAccountSummary(
        String accountId,
        String currencyCode,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        BigDecimal expiredBalance) {
}
