package com.helix.quant.entitlement;

import java.math.BigDecimal;

public record AdminPointsPricingRequest(
        BigDecimal basePoints,
        BigDecimal perDateDayPoints,
        BigDecimal perMillionCapitalPoints,
        BigDecimal minimumPoints,
        Integer quoteTtlSeconds,
        String reason) {
}
