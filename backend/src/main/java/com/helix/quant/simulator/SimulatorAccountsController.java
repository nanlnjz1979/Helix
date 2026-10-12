package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟账户查询入口（只读）。
 *
 * <p>所有接口要求已登录并通过 {@code SIMULATOR_READ} 权限校验，且只返回当前用户名下的数据。</p>
 */
@RestController
@RequestMapping("/api/v1/simulator")
public class SimulatorAccountsController {
    private final SimulatorQueryService service;
    private final SimulatorCapitalService capital;
    private final PermissionChecker permissions;

    public SimulatorAccountsController(SimulatorQueryService service, SimulatorCapitalService capital,
                                       PermissionChecker permissions) {
        this.service = service;
        this.capital = capital;
        this.permissions = permissions;
    }

    /** 列出当前用户的模拟账户摘要。 */
    @GetMapping("/accounts")
    public SimulatorAccountList listAccounts(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return service.listAccounts(principal.userId());
    }

    /** 当前用户的资金账户总览：可用余额、已实现/浮动盈亏、总资产与总收益。 */
    @GetMapping("/capital-account")
    public SimulatorCapitalSummary capitalAccount(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return capital.summary(principal.userId());
    }

    /** 当前用户的资金流水（划拨/结算），按时间倒序，用于对账。 */
    @GetMapping("/capital-account/ledger")
    public SimulatorCapitalLedgerList capitalLedger(Authentication authentication,
                                                    @RequestParam(defaultValue = "50") int limit) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return new SimulatorCapitalLedgerList(capital.ledger(principal.userId(), limit));
    }

    /** 当前用户的账户级总资产走势（流水现金 + 未结算会话市值，按事件日合成）。 */
    @GetMapping("/capital-account/equity-curve")
    public SimulatorCapitalEquityCurve capitalEquityCurve(Authentication authentication,
                                                          @RequestParam(defaultValue = "90") int days) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return capital.equityCurve(principal.userId(), days);
    }

    /** 从认证上下文取出登录主体；未登录或主体类型不符时抛 {@link AuthenticationFailureException}。 */
    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
