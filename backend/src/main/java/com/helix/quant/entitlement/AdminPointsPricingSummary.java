package com.helix.quant.entitlement;

import java.util.List;

public record AdminPointsPricingSummary(
        String categoryId,
        String categoryCode,
        String categoryName,
        AdminPointsPricingVersion current,
        List<AdminPointsPricingVersion> drafts) {
}
