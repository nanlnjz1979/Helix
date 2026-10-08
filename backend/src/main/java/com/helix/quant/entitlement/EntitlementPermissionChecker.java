package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

/**
 * 基于用户有效权益的权限校验实现。
 *
 * <p>权限来源为类别角色集与用户覆盖项合并后的 {@code permissions} 列表。任一入参为空即拒绝，
 * 防止空 userId/permission 被当作「放行」。</p>
 */
@Service
public class EntitlementPermissionChecker implements PermissionChecker {
    private final EntitlementQueryService queryService;

    public EntitlementPermissionChecker(EntitlementQueryService queryService) {
        this.queryService = queryService;
    }

    /** 校验用户是否具备指定权限；不具备或入参为空则抛 {@link PermissionDeniedException}。 */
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
