package com.helix.quant.entitlement;

import java.math.BigDecimal;

public record AdminPointsPricingRule(
        BigDecimal basePoints,
        BigDecimal perDateDayPoints,
        BigDecimal perMillionCapitalPoints,
        BigDecimal minimumPoints,
        int quoteTtlSeconds) {
}
