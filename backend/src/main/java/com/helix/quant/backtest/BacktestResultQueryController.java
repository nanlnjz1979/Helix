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

/**
 * 面向用户的回测结果查询入口。
 *
 * <p>提供 {@code GET /api/v1/backtests/{runId}/result}。鉴权基于 {@link AuthPrincipal}（或开发态下的
 * {@code X-Helix-User-Id} 头），并要求 {@code BACKTEST_READ} 权限；同时校验 runId 归属，防止越权读取他人结果。
 *
 * <p>结果尚未落库时返回 202 + {@code {"runId":..., "status":"persisting"}}，供前端轮询。
 */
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

    /**
     * 查询运行结果：GET /api/v1/backtests/{runId}/result。
     * 结果尚未落库时返回 202 + {@code {"runId":..., "status":"persisting"}}，供前端轮询。
     */
    @GetMapping("/{runId}/result")
    public ResponseEntity<?> get(@PathVariable String runId,
                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.getForOwner(runId, ownerId)
                .<ResponseEntity<?>>map(result -> ResponseEntity.ok(result))
                .orElseGet(() -> ResponseEntity.accepted().body(Map.of("runId", runId, "status", "persisting")));
    }

    /** 优先取认证主体；开发态可回退到 X-Helix-User-Id 头；均缺失则抛校验异常。 */
    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }
}
