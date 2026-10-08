package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 后台用户管理 HTTP 接口。
 *
 * <p>权限：列表/详情需 {@code ADMIN_USER_READ}；改状态需 {@code ADMIN_USER_MANAGE}；
 * 撤销会话需 {@code ADMIN_SESSION_REVOKE}；重置密码需 {@code ADMIN_PASSWORD_RESET}；
 * 重置 MFA 需 {@code ADMIN_MFA_RESET}。密码重置与 MFA 重置返回 202 Accepted。
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final AdminUserService service;
    private final PermissionChecker permissions;

    public AdminUserController(AdminUserService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/users：分页查询用户列表。 */
    @GetMapping
    public AdminUserPage list(Authentication authentication,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String status,
                              @RequestParam(required = false) String role,
                              @RequestParam(required = false) String mfa,
                              @RequestParam(required = false) String cursor,
                              @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_USER_READ");
        return service.list(new AdminUserQuery(q, status, role, mfa, cursor, pageSize));
    }

    /** GET /api/v1/admin/users/{userId}：用户详情。 */
    @GetMapping("/{userId}")
    public AdminUserDetail detail(Authentication authentication, @PathVariable String userId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_USER_READ");
        return service.detail(userId);
    }

    /** PATCH /api/v1/admin/users/{userId}/status：启用/禁用用户。 */
    @PatchMapping("/{userId}/status")
    public AdminUserDetail changeStatus(Authentication authentication, @PathVariable String userId,
                                        @RequestBody AdminUserStatusRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_USER_MANAGE");
        return service.changeStatus(principal.userId(), userId, request);
    }

    /** POST /api/v1/admin/users/{userId}/sessions/revoke：撤销该用户全部活跃会话。 */
    @PostMapping("/{userId}/sessions/revoke")
    public AdminUserSessionRevokeResponse revokeSessions(Authentication authentication,
                                                         @PathVariable String userId,
                                                         @RequestBody AdminActionReasonRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_SESSION_REVOKE");
        return service.revokeSessions(principal.userId(), userId, request == null ? null : request.reason());
    }

    /** POST /api/v1/admin/users/{userId}/password-reset：发起管理员密码重置，返回 202。 */
    @PostMapping("/{userId}/password-reset")
    public ResponseEntity<AdminActionAccepted> requestPasswordReset(Authentication authentication,
                                                                     @PathVariable String userId,
                                                                     @RequestBody AdminPasswordResetRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_PASSWORD_RESET");
        AdminActionAccepted accepted = service.requestPasswordReset(principal.userId(), userId,
                request == null ? null : request.reason());
        return ResponseEntity.accepted().body(accepted);
    }

    /** POST /api/v1/admin/users/{userId}/mfa-reset：重置该用户 MFA，返回 202。 */
    @PostMapping("/{userId}/mfa-reset")
    public ResponseEntity<AdminActionAccepted> resetMfa(Authentication authentication,
                                                        @PathVariable String userId,
                                                        @RequestBody AdminActionReasonRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_MFA_RESET");
        AdminActionAccepted accepted = service.resetMfa(principal.userId(), userId,
                request == null ? null : request.reason());
        return ResponseEntity.accepted().body(accepted);
    }

    /** 从认证上下文取出当前主体；未登录或主体类型不符时抛认证失败。 */
    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
