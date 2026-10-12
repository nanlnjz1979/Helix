package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据分析 HTTP 接口；需权限 {@code ADMIN_OVERVIEW_READ}，未认证抛认证失败。
 *
 * <p>与运营总览同权限：两者都是只读的运营视图，不新增权限码。</p>
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAnalyticsController {
    private final AdminAnalyticsService service;
    private final PermissionChecker permissions;

    public AdminAnalyticsController(AdminAnalyticsService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/analytics?days=30：窗口内的趋势与分布聚合。 */
    @GetMapping("/analytics")
    public AdminAnalytics get(@RequestParam(name = "days", defaultValue = "30") int days,
                              Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_OVERVIEW_READ");
        return service.get(days);
    }
}
