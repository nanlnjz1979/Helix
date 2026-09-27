package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestResourceUsageController {
    private final BacktestResourceUsageRepository repository;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;
    private final BacktestRunRepository runs;

    @Autowired
    public BacktestResourceUsageController(BacktestResourceUsageRepository repository,
                                           @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                           PermissionChecker permissions,
                                           BacktestRunRepository runs) {
        this.repository = repository;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
        this.runs = runs;
    }

    BacktestResourceUsageController(BacktestResourceUsageRepository repository,
                                    boolean devUserHeaderEnabled, PermissionChecker permissions) {
        this(repository, devUserHeaderEnabled, permissions, null);
    }

    @GetMapping("/{runId}/usage")
    public ResponseEntity<?> get(@PathVariable String runId,
                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        if (runs != null) {
            runs.findByIdForOwner(runId, ownerId).orElseThrow(() -> new BacktestNotFoundException(runId));
        }
        return repository.findForOwner(ownerId, runId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> {
                    Map<String, Object> emptyUsage = new LinkedHashMap<>();
                    emptyUsage.put("runId", runId);
                    emptyUsage.put("ownerId", ownerId);
                    emptyUsage.put("cpuSeconds", null);
                    emptyUsage.put("peakMemoryBytes", null);
                    emptyUsage.put("durationMs", null);
                    emptyUsage.put("outputBytes", null);
                    emptyUsage.put("sdkVersion", null);
                    emptyUsage.put("workerImageDigest", null);
                    emptyUsage.put("recordedAt", null);
                    return ResponseEntity.ok(emptyUsage);
                });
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
