package com.helix.quant.entitlement;

/** Server-side authorization boundary for domain operations. */
public interface PermissionChecker {
    /** 校验用户是否具备指定权限；不具备则抛 {@link PermissionDeniedException}。 */
    void requirePermission(String userId, String permission);
}
