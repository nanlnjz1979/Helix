package com.helix.quant.backtest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Value;
import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestRunController {
    private final BacktestRunService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;
    private final BacktestCancellationService cancellationService;

    @Autowired
    public BacktestRunController(BacktestRunService service,
                                 @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                 PermissionChecker permissions,
                                 BacktestCancellationService cancellationService) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
        this.cancellationService = cancellationService;
    }

    BacktestRunController(BacktestRunService service, boolean devUserHeaderEnabled) {
        this(service, devUserHeaderEnabled, (userId, permission) -> { }, null);
    }

    BacktestRunController(BacktestRunService service, boolean devUserHeaderEnabled,
                          PermissionChecker permissions) {
        this(service, devUserHeaderEnabled, permissions, null);
    }

    @PostMapping
    public ResponseEntity<BacktestRunResponse> create(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId,
            @RequestBody CreateBacktestRequest request) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_CREATE");
        BacktestRunResponse response = service.create(ownerId, idempotencyKey, request);
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/backtests/" + response.runId()))
                .body(response);
    }

    @GetMapping
    public BacktestRunPage list(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        return service.list(ownerId, status, cursor, pageSize);
    }

    @GetMapping("/{runId}")
    public BacktestRunResponse get(
            @PathVariable String runId,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.get(runId, ownerId);
    }

    @PostMapping("/{runId}/cancel")
    public ResponseEntity<BacktestRunResponse> cancel(
            @PathVariable String runId,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_CREATE");
        if (cancellationService == null) throw new IllegalStateException("取消服务尚未配置");
        return ResponseEntity.accepted().body(cancellationService.cancel(ownerId, runId));
    }

    @PostMapping("/{runId}/retry")
    public ResponseEntity<BacktestRunResponse> retry(
            @PathVariable String runId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_CREATE");
        BacktestRunResponse response = service.retry(ownerId, runId, idempotencyKey);
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/backtests/" + response.runId()))
                .body(response);
    }

    private void requireDevIdentityMode() {
        if (!devUserHeaderEnabled && org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() == null) {
            throw new IllegalStateException("正式认证尚未启用，回测开发入口已关闭");
        }
    }

    private String resolveOwner(String headerOwner) {
        AuthPrincipal principal = org.springframework.security.core.context.SecurityContextHolder.getContext()
                .getAuthentication() == null ? null
                : (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof AuthPrincipal p ? p : null);
        if (principal != null) return principal.userId();
        if (devUserHeaderEnabled && headerOwner != null) return headerOwner;
        throw new IllegalStateException("认证主体缺失");
    }
}
