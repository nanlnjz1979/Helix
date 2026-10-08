package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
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

/**
 * 回测日志查询接口。
 *
 * <p>{@code GET /api/v1/backtests/{runId}/logs}：游标分页查询日志（cursor/limit）。
 * 需 BACKTEST_READ 权限。</p>
 */
@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestLogController {
    private final BacktestLogQueryService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestLogController(BacktestLogQueryService service,
                                 @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                 PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    /** 分页查询回测日志；{@code cursor}/{@code limit} 为游标分页参数。 */
    @GetMapping("/{runId}/logs")
    public BacktestLogPage list(@PathVariable String runId,
                                @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(required = false) Integer limit) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.list(runId, ownerId, cursor, limit);
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new AuthenticationFailureException("请先登录后继续");
    }
}
