package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟账户查询入口（只读）。
 *
 * <p>所有接口要求已登录并通过 {@code SIMULATOR_READ} 权限校验，且只返回当前用户名下的账户。</p>
 */
@RestController
@RequestMapping("/api/v1/simulator")
public class SimulatorAccountsController {
    private final SimulatorQueryService service;
    private final PermissionChecker permissions;

    public SimulatorAccountsController(SimulatorQueryService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 列出当前用户的模拟账户摘要。 */
    @GetMapping("/accounts")
    public SimulatorAccountList listAccounts(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return service.listAccounts(principal.userId());
    }

    /** 从认证上下文取出登录主体；未登录或主体类型不符时抛 {@link AuthenticationFailureException}。 */
    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
