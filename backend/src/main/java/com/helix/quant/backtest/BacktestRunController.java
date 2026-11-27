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

/**
 * 面向用户的回测运行入口。
 *
 * <p>路径前缀 {@code /api/v1/backtests}，提供创建（POST，须带 Idempotency-Key）、列表（GET，游标分页）、
 * 详情（GET /{runId}）、取消（POST /{runId}/cancel）、重试（POST /{runId}/retry）；创建/重试返回 202
 * 并在 Location 头给出新运行地址。
 *
 * <p>鉴权基于 {@link AuthPrincipal}（开发态可回退到 {@code X-Helix-User-Id}），按操作要求
 * {@code BACKTEST_CREATE} / {@code BACKTEST_READ} 权限；{@link #requireDevIdentityMode()} 保证正式认证
 * 未启用时开发入口整体关闭。
 */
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

    /**
     * 创建回测运行：POST /api/v1/backtests。须带 Idempotency-Key；成功返回 202，
     * 并在 Location 头给出新运行地址。
     */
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

    /** 列出当前用户的回测运行：GET /api/v1/backtests（status/cursor/pageSize 均可选）。 */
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

    /** 查询运行详情：GET /api/v1/backtests/{runId}。 */
    @GetMapping("/{runId}")
    public BacktestRunResponse get(
            @PathVariable String runId,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.get(runId, ownerId);
    }

    /** 请求取消：POST /api/v1/backtests/{runId}/cancel，返回 202。 */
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

    /** 重试终态运行：POST /api/v1/backtests/{runId}/retry，须带 Idempotency-Key，成功返回 202。 */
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

    /** Replay the original submission event without creating a new run. */
    @PostMapping("/{runId}/replay")
    public ResponseEntity<BacktestRunResponse> replay(
            @PathVariable String runId,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String ownerId) {
        requireDevIdentityMode();
        ownerId = resolveOwner(ownerId);
        permissions.requirePermission(ownerId, "BACKTEST_CREATE");
        BacktestRunResponse response = service.replay(ownerId, runId);
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/backtests/" + response.runId()))
                .body(response);
    }

    /** 正式认证未启用（dev header 关闭）且无认证主体时，关闭开发入口。 */
    private void requireDevIdentityMode() {
        if (!devUserHeaderEnabled && org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() == null) {
            throw new IllegalStateException("正式认证尚未启用，回测开发入口已关闭");
        }
    }

    /** 优先取认证主体；否则在开发态回退到 X-Helix-User-Id 头；两者皆无则抛错。 */
    private String resolveOwner(String headerOwner) {
        AuthPrincipal principal = org.springframework.security.core.context.SecurityContextHolder.getContext()
                .getAuthentication() == null ? null
                : (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof AuthPrincipal p ? p : null);
        if (principal != null) return principal.userId();
        if (devUserHeaderEnabled && headerOwner != null) return headerOwner;
        throw new IllegalStateException("认证主体缺失");
    }
}
