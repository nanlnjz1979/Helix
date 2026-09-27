package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class EntitlementController {
    private final EntitlementQueryService service;
    private final BacktestQuotaService quotaService;

    @Autowired
    public EntitlementController(EntitlementQueryService service, BacktestQuotaService quotaService) {
        this.service = service;
        this.quotaService = quotaService;
    }

    public EntitlementController(EntitlementQueryService service) {
        this(service, null);
    }

    @GetMapping("/entitlements/me")
    public EntitlementSummary entitlements(Authentication authentication) {
        return service.getEntitlements(requirePrincipal(authentication).userId());
    }

    @GetMapping("/points/account")
    public PointsAccountSummary pointsAccount(Authentication authentication) {
        return service.getPointsAccount(requirePrincipal(authentication).userId());
    }

    @GetMapping("/entitlements/me/usage")
    public BacktestQuotaUsage usage(Authentication authentication) {
        if (quotaService == null) throw new IllegalStateException("配额服务尚未配置");
        return quotaService.usage(requirePrincipal(authentication).userId());
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
