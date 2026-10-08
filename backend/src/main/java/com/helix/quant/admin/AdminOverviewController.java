package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 运营总览 HTTP 接口；需权限 {@code ADMIN_OVERVIEW_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminOverviewController {
    private final AdminOverviewService service;
    private final PermissionChecker permissions;

    public AdminOverviewController(AdminOverviewService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/overview：返回运营总览快照。 */
    @GetMapping("/overview")
    public AdminOverview get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof com.helix.quant.auth.AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_OVERVIEW_READ");
        return service.get();
    }
}
