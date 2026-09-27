package com.helix.quant.entitlement;

import java.time.OffsetDateTime;

public record AdminPointsPricingVersion(
        String policyVersionId,
        String categoryId,
        int versionNo,
        String status,
        AdminPointsPricingRule rule,
        OffsetDateTime createdAt,
        OffsetDateTime effectiveAt,
        boolean replayed) {

    public AdminPointsPricingVersion asReplay() {
        return new AdminPointsPricingVersion(policyVersionId, categoryId, versionNo, status,
                rule, createdAt, effectiveAt, true);
    }
}
