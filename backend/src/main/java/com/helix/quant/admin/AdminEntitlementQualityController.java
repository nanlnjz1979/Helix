package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 授权质量总览 HTTP 接口；需权限 {@code ADMIN_ENTITLEMENT_QUALITY_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminEntitlementQualityController {
    private final AdminEntitlementQualityService service;
    private final PermissionChecker permissions;

    public AdminEntitlementQualityController(AdminEntitlementQualityService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/entitlement-quality：返回授权质量快照。 */
    @GetMapping("/entitlement-quality")
    public AdminEntitlementQuality get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_ENTITLEMENT_QUALITY_READ");
        return service.get();
    }
}
