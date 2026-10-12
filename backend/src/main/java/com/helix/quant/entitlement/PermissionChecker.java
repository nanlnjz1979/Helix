package com.helix.quant.entitlement;

/** Server-side authorization boundary for domain operations. */
public interface PermissionChecker {
    /** 校验用户是否具备指定权限；不具备则抛 {@link PermissionDeniedException}。 */
    void requirePermission(String userId, String permission);

    /**
     * 校验用户具备给定权限中的**任意一个**；全都不具备时抛最后一个 {@link PermissionDeniedException}。
     *
     * <p>用于「读或管理」这类端点：例如分类 GET 允许 {@code ADMIN_STRATEGY_CATEGORY_READ} 或
     * {@code ADMIN_STRATEGY_CATEGORY_MANAGE}。默认实现逐个调用 {@link #requirePermission}，实现类无需改动。</p>
     */
    default void requireAnyPermission(String userId, String... permissions) {
        if (permissions == null || permissions.length == 0) {
            throw new IllegalArgumentException("requireAnyPermission 需要至少一个权限码");
        }
        PermissionDeniedException denied = null;
        for (String permission : permissions) {
            try {
                requirePermission(userId, permission);
                return;
            } catch (PermissionDeniedException exception) {
                denied = exception;
            }
        }
        throw denied;
    }
}
