package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端策略检索：给「把策略归入分类」的挑选器提供跨用户的策略列表。
 *
 * <p>路径刻意用 {@code /strategy-options} 而不是 {@code /admin/strategies}：后者是「策略管理」页
 * 一直在打但从未实现过的地址，且期望的响应形状完全不同（它要 {@code {strategies: [...]}}）。
 * 占了这个路径会让那个页面从「明确报错」变成「静默拿到空列表」，更难排查。</p>
 *
 * <p>与 {@code /api/v1/strategies} 的区别是那个接口只返回<b>自己</b>的策略，管理员整理分类时需要看全量。
 * 这里只返回 id/名称/归属人/状态，不暴露策略代码或版本内容。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/strategy-options")
public class AdminStrategySearchController {
    private final StrategyCategoryService service;
    private final PermissionChecker permissions;

    public AdminStrategySearchController(StrategyCategoryService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET ?query=&limit=：按名称模糊搜索未删除的策略；query 为空返回最近更新的若干条。 */
    @GetMapping
    public List<StrategyOption> search(Authentication authentication,
                                       @RequestParam(name = "query", required = false) String query,
                                       @RequestParam(name = "limit", defaultValue = "20") int limit) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_STRATEGY_CATEGORY_MANAGE");
        return service.searchStrategies(query, limit);
    }
}
