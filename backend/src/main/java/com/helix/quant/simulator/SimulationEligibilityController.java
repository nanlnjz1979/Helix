package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟资格预检入口：GET /api/v1/backtests/{runId}/simulation-eligibility。
 *
 * <p>页面在展示「创建模拟会话」前先调用这里，避免用户填完资金才发现策略
 * 不支持逐日模拟。错误以 blockers 返回，前端可直接展示。</p>
 */
@RestController
@RequestMapping("/api/v1/backtests")
public class SimulationEligibilityController {
    private final SimulationEligibilityService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public SimulationEligibilityController(
            SimulationEligibilityService service,
            @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
            PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    @GetMapping("/{runId}/simulation-eligibility")
    public SimulationEligibility check(
            @PathVariable String runId,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        String resolvedOwner = resolveOwner(ownerId);
        permissions.requirePermission(resolvedOwner, "BACKTEST_READ");
        return service.check(resolvedOwner, runId);
    }

    private void requireDevIdentityMode() {
        if (!devUserHeaderEnabled
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            throw new IllegalStateException("正式认证尚未启用，回测开发入口已关闭");
        }
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        AuthPrincipal principal = authentication == null ? null
                : authentication.getPrincipal() instanceof AuthPrincipal p ? p : null;
        if (principal != null) return principal.userId();
        if (devUserHeaderEnabled && headerOwner != null) return headerOwner;
        throw new IllegalStateException("认证主体缺失");
    }
}
