package com.helix.quant.entitlement;

import java.time.OffsetDateTime;
import java.util.Map;

public record EntitlementOverrideSummary(
        String scope,
        Map<String, Object> definition,
        OffsetDateTime startsAt,
        OffsetDateTime expiresAt) {
}
