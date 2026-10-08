package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PointsLedgerRepository;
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

import java.util.Map;

/**
 * 回测计费/结算查询接口。
 *
 * <p>{@code GET /api/v1/backtests/{runId}/billing}：返回该回测的积分结算记录；尚未结算时
 * 返回 202 与 {@code {"status":"pending"}} 占位。需 BACKTEST_READ 权限。</p>
 */
@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestBillingController {
    private final PointsLedgerRepository points;
    private final boolean devUserHeaderEnabled;
    private final PermissionChecker permissions;

    @Autowired
    public BacktestBillingController(PointsLedgerRepository points,
                                     @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                     PermissionChecker permissions) {
        this.points = points;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    /**
     * 查询指定回测的结算记录。
     *
     * @param headerOwner 仅在开发模式（{@code helix.dev.user-header-enabled}）下作为身份兜底
     * @return 200 返回结算明细；无记录返回 202 与 pending 占位
     */
    @GetMapping("/{runId}/billing")
    public ResponseEntity<?> get(@PathVariable String runId,
                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return points.findSettlement(ownerId, runId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.accepted().body(Map.of("runId", runId, "status", "pending")));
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
