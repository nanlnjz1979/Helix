package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestQuoteController {
    private final BacktestQuoteService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestQuoteController(BacktestQuoteService service,
                                   @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                   PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    @PostMapping("/quote")
    public ResponseEntity<BacktestQuote> quote(
            @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
            @RequestBody CreateBacktestRequest request) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_CREATE");
        return ResponseEntity.ok(service.quote(ownerId, request));
    }

    private String resolveOwner(String headerOwner) {
        var authentication = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new IllegalStateException("认证主体缺失");
    }
}
