package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 回测报告接口。
 *
 * <p>{@code POST /api/v1/backtests/{runId}/report}：生成/刷新 HTML 报告；
 * {@code GET /api/v1/backtests/{runId}/report}：获取报告，尚未生成时返回 202 与 generating 占位。
 * 均需 BACKTEST_READ 权限。</p>
 */
@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestReportController {
    private final BacktestReportService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestReportController(BacktestReportService service,
                                    @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                    PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    /** 生成（或刷新）回测报告，返回报告内容。 */
    @PostMapping("/{runId}/report")
    public ResponseEntity<BacktestReport> generate(@PathVariable String runId,
                                                   @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return ResponseEntity.ok(service.generate(runId, ownerId));
    }

    /** 获取已有报告；尚未生成时返回 202 与 generating 占位。 */
    @GetMapping("/{runId}/report")
    public ResponseEntity<?> get(@PathVariable String runId,
                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.getForOwner(runId, ownerId).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.accepted().body(Map.of("runId", runId, "status", "generating")));
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) return principal.userId();
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }
}
