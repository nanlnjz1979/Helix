package com.helix.quant.entitlement;

/** Server-side authorization boundary for domain operations. */
public interface PermissionChecker {
    void requirePermission(String userId, String permission);
}
