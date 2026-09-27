package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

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
