package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestResultQueryController {
    private final BacktestResultService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestResultQueryController(BacktestResultService service,
                                         @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                         PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    BacktestResultQueryController(BacktestResultService service, boolean devUserHeaderEnabled) {
        this(service, devUserHeaderEnabled, (userId, permission) -> { });
    }

    @GetMapping("/{runId}/result")
    public ResponseEntity<?> get(@PathVariable String runId,
                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.getForOwner(runId, ownerId)
                .<ResponseEntity<?>>map(result -> ResponseEntity.ok(result))
                .orElseGet(() -> ResponseEntity.accepted().body(Map.of("runId", runId, "status", "persisting")));
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }
}
