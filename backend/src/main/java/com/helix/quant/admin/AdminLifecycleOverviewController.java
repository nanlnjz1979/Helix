package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 生命周期状态总览 HTTP 接口；需权限 {@code ADMIN_LIFECYCLE_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin/lifecycle")
public class AdminLifecycleOverviewController {
    private final AdminLifecycleOverviewService service;
    private final PermissionChecker permissions;

    public AdminLifecycleOverviewController(AdminLifecycleOverviewService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/lifecycle/overview：返回生命周期与清理状态快照。 */
    @GetMapping("/overview")
    public AdminLifecycleOverview get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_LIFECYCLE_READ");
        return service.get();
    }
}
