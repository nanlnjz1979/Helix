package com.helix.quant.entitlement;

import java.math.BigDecimal;

public record PointsAccountSummary(
        String accountId,
        String currencyCode,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        BigDecimal expiredBalance) {
}
