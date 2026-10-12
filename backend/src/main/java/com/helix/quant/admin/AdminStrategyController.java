package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端策略接口；需权限 {@code ADMIN_STRATEGY_READ}。
 *
 * <p>只读——返回全平台策略的列表与只读详情（含当前版本代码/参数）。编辑、删除、审核都不在本接口范围内
 * （策略不需要审核）。分类筛选默认只匹配**直接归属**；{@code includeDescendants=true} 时含全部子分类。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/strategies")
public class AdminStrategyController {
    private final AdminStrategyService service;
    private final PermissionChecker permissions;

    public AdminStrategyController(AdminStrategyService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET：分页列全平台策略，支持名称搜索、状态与分类筛选。 */
    @GetMapping
    public AdminStrategyPage list(Authentication authentication,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(required = false) String categoryId,
                                  @RequestParam(defaultValue = "false") boolean includeDescendants,
                                  @RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "50") int pageSize) {
        requirePermission(authentication);
        return service.list(new AdminStrategyQuery(q, status, categoryId, includeDescendants, page, pageSize));
    }

    /** GET /{strategyId}：只读详情（当前版本代码/参数）；不存在或已删除返回 404。 */
    @GetMapping("/{strategyId}")
    public AdminStrategyDetail get(Authentication authentication, @PathVariable String strategyId) {
        requirePermission(authentication);
        return service.get(strategyId);
    }

    /** 校验认证并要求 ADMIN_STRATEGY_READ；权限不足由 PermissionChecker 抛 403。 */
    private void requirePermission(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_STRATEGY_READ");
    }
}
