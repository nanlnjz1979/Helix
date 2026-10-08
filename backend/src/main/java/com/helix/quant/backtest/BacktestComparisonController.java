package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

/**
 * 回测对比接口。
 *
 * <p>{@code POST /api/v1/backtest-comparisons}：请求体 {@link CompareBacktestsRequest}
 * （leftRunId/rightRunId），返回两次成功回测的指标与曲线对比。需 BACKTEST_READ 权限。</p>
 */
@RestController
@RequestMapping("/api/v1/backtest-comparisons")
public class BacktestComparisonController {
    private final BacktestComparisonService service;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestComparisonController(BacktestComparisonService service,
                                        @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                        PermissionChecker permissions) {
        this.service = service;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    /**
     * 对比两次回测。
     *
     * @param headerOwner 仅在开发模式下作为身份兜底
     * @param request 左右两侧的 runId
     * @return 对比结果
     */
    @PostMapping
    public BacktestComparison compare(
            @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
            @RequestBody CompareBacktestsRequest request) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return service.compare(ownerId, request);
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
