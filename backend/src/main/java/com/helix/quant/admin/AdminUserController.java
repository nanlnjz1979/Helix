package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final AdminUserService service;
    private final PermissionChecker permissions;

    public AdminUserController(AdminUserService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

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

    @GetMapping("/{userId}")
    public AdminUserDetail detail(Authentication authentication, @PathVariable String userId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_USER_READ");
        return service.detail(userId);
    }

    @PatchMapping("/{userId}/status")
    public AdminUserDetail changeStatus(Authentication authentication, @PathVariable String userId,
                                        @RequestBody AdminUserStatusRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_USER_MANAGE");
        return service.changeStatus(principal.userId(), userId, request);
    }

    @PostMapping("/{userId}/sessions/revoke")
    public AdminUserSessionRevokeResponse revokeSessions(Authentication authentication,
                                                         @PathVariable String userId,
                                                         @RequestBody AdminActionReasonRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_SESSION_REVOKE");
        return service.revokeSessions(principal.userId(), userId, request == null ? null : request.reason());
    }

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

    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
