package com.helix.quant.admin.policy;

import com.helix.quant.admin.AdminActionReasonRequest;
import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 备份策略的查看与编辑（{@code /api/v1/admin/backups/policy}），需 {@code ADMIN_BACKUP_POLICY_MANAGE} 权限。
 *
 * <p>「保存」和「以历史版本新建一版」都返回 201——两者都会真的产生一个新版本，没有幂等回放语义。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/backups/policy")
public class AdminBackupPolicyController {
    private static final String PERMISSION = "ADMIN_BACKUP_POLICY_MANAGE";

    private final AdminPolicyService service;
    private final PermissionChecker permissions;

    public AdminBackupPolicyController(AdminPolicyService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 当前生效值 + 版本历史。能看这个页面（READ）就能看历史，编辑才需要 MANAGE。 */
    @GetMapping
    public AdminPolicySnapshot get(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requireAnyPermission(principal.userId(), "ADMIN_BACKUP_READ", PERMISSION);
        return service.get(AdminPolicyKind.BACKUP);
    }

    /** 保存一组新值并生效。 */
    @PostMapping("/versions")
    public AdminPolicyVersion save(Authentication authentication, @RequestBody AdminBackupPolicyRequest request) {
        AuthPrincipal principal = principal(authentication);
        return service.save(AdminPolicyKind.BACKUP, request.toPayload(), principal.userId(), request.reason());
    }

    /** 以历史版本新建一版（回滚）。 */
    @PostMapping("/versions/{versionId}/apply")
    public AdminPolicyVersion apply(Authentication authentication, @PathVariable String versionId,
                                    @RequestBody(required = false) AdminActionReasonRequest body) {
        AuthPrincipal principal = principal(authentication);
        return service.applyVersion(AdminPolicyKind.BACKUP, versionId, principal.userId(),
                body == null ? null : body.reason());
    }

    /** 取出登录主体并校验策略编辑权限。 */
    private AuthPrincipal principal(Authentication authentication) {
        AuthPrincipal value = requirePrincipal(authentication);
        permissions.requirePermission(value.userId(), PERMISSION);
        return value;
    }

    /** 取出登录主体，未登录即抛认证失败。 */
    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
