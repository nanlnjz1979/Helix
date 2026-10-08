package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 审计日志 HTTP 接口；需权限 {@code ADMIN_AUDIT_READ}，未认证抛认证失败。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAuditLogController {
    private final AdminAuditLogService service;
    private final PermissionChecker permissions;

    public AdminAuditLogController(AdminAuditLogService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/audit-logs：按 limit/action/resourceType 查询审计日志。 */
    @GetMapping("/audit-logs")
    public AdminAuditLogPage get(
            Authentication authentication,
            @RequestParam(required = false) Integer limit,
            @RequestParam(defaultValue = "") String action,
            @RequestParam(defaultValue = "") String resourceType) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_AUDIT_READ");
        return service.get(limit, action, resourceType);
    }
}
