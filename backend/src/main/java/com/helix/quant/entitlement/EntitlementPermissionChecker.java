package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

@Service
public class EntitlementPermissionChecker implements PermissionChecker {
    private final EntitlementQueryService queryService;

    public EntitlementPermissionChecker(EntitlementQueryService queryService) {
        this.queryService = queryService;
    }

    @Override
    public void requirePermission(String userId, String permission) {
        if (userId == null || userId.isBlank() || permission == null || permission.isBlank()) {
            throw new PermissionDeniedException(permission);
        }
        EntitlementSummary effective = queryService.getEntitlements(userId);
        if (effective.permissions() == null || !effective.permissions().contains(permission)) {
            throw new PermissionDeniedException(permission);
        }
    }
}
