package com.helix.quant.entitlement;

public interface EntitlementQueryService {
    EntitlementSummary getEntitlements(String userId);

    PointsAccountSummary getPointsAccount(String userId);
}
