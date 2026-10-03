package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/simulator")
public class SimulatorAccountsController {
    private final SimulatorQueryService service;
    private final PermissionChecker permissions;

    public SimulatorAccountsController(SimulatorQueryService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/accounts")
    public SimulatorAccountList listAccounts(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return service.listAccounts(principal.userId());
    }

    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
