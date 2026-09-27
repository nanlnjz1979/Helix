package com.helix.quant.template;

import java.math.BigDecimal;

public record TemplatePolicyRequest(
        BigDecimal publishFeePoints,
        BigDecimal clonePriceMin,
        BigDecimal clonePriceMax,
        int maxTagCount,
        int maxTagLength) {
}
