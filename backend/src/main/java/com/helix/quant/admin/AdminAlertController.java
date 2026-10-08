package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理员告警 HTTP 接口；需权限 {@code ADMIN_ALERTS_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAlertController {
    private final AdminAlertService service;
    private final PermissionChecker permissions;

    public AdminAlertController(AdminAlertService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/alerts：基于运营总览派生的告警列表。 */
    @GetMapping("/alerts")
    public AdminAlert get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_ALERTS_READ");
        return service.get();
    }
}
