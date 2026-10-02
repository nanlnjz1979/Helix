package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestDetailController {
    private final BacktestTradeQueryService trades;
    private final BacktestPositionQueryService positions;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestDetailController(BacktestTradeQueryService trades,
                                    BacktestPositionQueryService positions,
                                    @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                    PermissionChecker permissions) {
        this.trades = trades;
        this.positions = positions;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    @GetMapping("/{runId}/trades")
    public BacktestTradePage listTrades(@PathVariable String runId,
                                        @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
                                        @RequestParam(required = false) String cursor,
                                        @RequestParam(required = false) Integer pageSize,
                                        @RequestParam(required = false) String symbol,
                                        @RequestParam(required = false) String side,
                                        @RequestParam(required = false) LocalDate date) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return trades.list(runId, ownerId, cursor, pageSize, symbol, side, date);
    }

    @GetMapping("/{runId}/positions")
    public BacktestPositionSnapshot getPositions(@PathVariable String runId,
                                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
                                                 @RequestParam(required = false) LocalDate date) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return positions.get(runId, ownerId, date);
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }
}
