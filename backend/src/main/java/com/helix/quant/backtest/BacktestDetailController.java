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

/**
 * 回测明细查询接口（成交与持仓）。
 *
 * <p>{@code GET /api/v1/backtests/{runId}/trades}：游标分页查询成交，支持 symbol/side/date 过滤；
 * {@code GET /api/v1/backtests/{runId}/positions}：查询指定日期（缺省为最新）的持仓快照；
 * {@code GET /api/v1/backtests/{runId}/positions/{symbol}/series}：查询单个标的的逐日持仓序列。
 * 均需 BACKTEST_READ 权限。</p>
 */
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

    /** 分页查询成交明细；{@code cursor}/{@code pageSize} 为游标分页参数，其余为可选过滤条件。 */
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

    /** 查询持仓快照；{@code date} 缺省时返回最新一日。 */
    @GetMapping("/{runId}/positions")
    public BacktestPositionSnapshot getPositions(@PathVariable String runId,
                                                 @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
                                                 @RequestParam(required = false) LocalDate date) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return positions.get(runId, ownerId, date);
    }

    /**
     * 查询单个标的的逐日持仓序列。
     *
     * <p>与上面的「某日快照」共用同一张表，但语义正交，所以拆成独立端点：
     * 混在一个端点里靠 {@code symbol} 是否为空来切换返回结构，调用方就没法用类型表达意图了。</p>
     */
    @GetMapping("/{runId}/positions/{symbol}/series")
    public BacktestSymbolPositionSeries getSymbolPositionSeries(
            @PathVariable String runId,
            @PathVariable String symbol,
            @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        return positions.getSymbolSeries(runId, ownerId, symbol);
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
