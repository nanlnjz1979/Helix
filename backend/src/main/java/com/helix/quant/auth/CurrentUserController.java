package com.helix.quant.auth;

import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 当前登录用户信息入口。
 * 角色与权限来自权益（entitlement）服务：ADMIN 人员类别映射为 admin，其余为 user；
 * 用户标识一律取自认证主体，不接受请求参数传入。
 *
 * <p>展示资料（用户名/姓名/手机号）可经 PATCH 修改，登录口令可经 POST /password 自助修改；
 * 邮箱是登录标识，不在本控制器变更。</p>
 */
@RestController
public class CurrentUserController {
    private final UserRepository users;
    private final EntitlementQueryService entitlements;
    private final ProfileService profiles;
    private final PasswordChangeService passwordChanges;

    public CurrentUserController(UserRepository users, EntitlementQueryService entitlements,
                                 ProfileService profiles, PasswordChangeService passwordChanges) {
        this.users = users;
        this.entitlements = entitlements;
        this.profiles = profiles;
        this.passwordChanges = passwordChanges;
    }

    @GetMapping("/api/v1/me")
    public CurrentUserResponse me(Authentication authentication) {
        return respond(requirePrincipal(authentication));
    }

    /** 更新当前用户的展示资料，返回更新后的完整身份，省去前端再取一次。 */
    @PatchMapping("/api/v1/me")
    public CurrentUserResponse updateProfile(Authentication authentication,
                                             @RequestBody(required = false) UpdateProfileRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        profiles.updateProfile(principal.userId(), request);
        return respond(principal);
    }

    /** 自助修改登录口令：需提供当前口令确认身份。返回 204。 */
    @PostMapping("/api/v1/me/password")
    public ResponseEntity<Void> changePassword(Authentication authentication,
                                               @RequestBody(required = false) ChangePasswordRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        passwordChanges.changeWithCurrentPassword(principal.userId(), principal.sessionId(),
                request == null ? null : request.currentPassword(),
                request == null ? null : request.newPassword());
        return ResponseEntity.noContent().build();
    }

    private CurrentUserResponse respond(AuthPrincipal principal) {
        UserRecord user = users.findById(principal.userId())
                .orElseThrow(() -> new AuthenticationFailureException("账号不存在"));
        EntitlementSummary entitlement = entitlements.getEntitlements(user.id());
        String memberCategory = entitlement.category() == null ? null : entitlement.category().code();
        String role = "ADMIN".equalsIgnoreCase(memberCategory) ? "admin" : "user";
        List<String> permissions = entitlement.permissions() == null ? List.of() : List.copyOf(entitlement.permissions());
        return new CurrentUserResponse(user.id(), user.email(), user.status(), role, permissions, memberCategory,
                user.username(), user.fullName(), user.phone());
    }

    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }

    public record CurrentUserResponse(String id, String email, String status,
                                      String role, List<String> permissions, String memberCategory,
                                      String username, String fullName, String phone) {}
}
