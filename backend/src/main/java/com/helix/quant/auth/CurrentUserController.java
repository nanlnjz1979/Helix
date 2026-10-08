package com.helix.quant.auth;

import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 当前登录用户信息入口。
 * 角色与权限来自权益（entitlement）服务：ADMIN 人员类别映射为 admin，其余为 user；
 * 用户标识一律取自认证主体，不接受请求参数传入。
 */
@RestController
public class CurrentUserController {
    private final UserRepository users;
    private final EntitlementQueryService entitlements;

    public CurrentUserController(UserRepository users, EntitlementQueryService entitlements) {
        this.users = users;
        this.entitlements = entitlements;
    }

    @GetMapping("/api/v1/me")
    public CurrentUserResponse me(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        UserRecord user = users.findById(principal.userId()).orElseThrow(() -> new AuthenticationFailureException("账号不存在"));
        EntitlementSummary entitlement = entitlements.getEntitlements(user.id());
        String memberCategory = entitlement.category() == null ? null : entitlement.category().code();
        String role = "ADMIN".equalsIgnoreCase(memberCategory) ? "admin" : "user";
        List<String> permissions = entitlement.permissions() == null ? List.of() : List.copyOf(entitlement.permissions());
        return new CurrentUserResponse(user.id(), user.email(), user.status(), role, permissions, memberCategory);
    }

    public record CurrentUserResponse(String id, String email, String status,
                                      String role, List<String> permissions, String memberCategory) {}
}
