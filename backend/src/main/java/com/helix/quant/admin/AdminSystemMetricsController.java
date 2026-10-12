package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 系统监控 HTTP 接口；需权限 {@code ADMIN_OVERVIEW_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminSystemMetricsController {
    private final AdminSystemMetricsService service;
    private final PermissionChecker permissions;

    public AdminSystemMetricsController(AdminSystemMetricsService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/system/metrics：JVM / 操作系统 / 磁盘只读快照。 */
    @GetMapping("/system/metrics")
    public AdminSystemMetrics get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_OVERVIEW_READ");
        return service.get();
    }
}
