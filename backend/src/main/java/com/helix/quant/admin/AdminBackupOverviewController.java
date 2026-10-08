package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 备份状态总览 HTTP 接口；需权限 {@code ADMIN_BACKUP_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin/backups")
public class AdminBackupOverviewController {
    private final AdminBackupOverviewService service;
    private final PermissionChecker permissions;

    public AdminBackupOverviewController(AdminBackupOverviewService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/backups/overview：返回备份与恢复状态快照。 */
    @GetMapping("/overview")
    public AdminBackupOverview get(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_BACKUP_READ");
        return service.get();
    }
}
