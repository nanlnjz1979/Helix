package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 策略分类管理接口。
 *
 * <p>读接口（列表/统计/单个/类别下策略）接受 {@code ADMIN_STRATEGY_CATEGORY_READ} 或
 * {@code ADMIN_STRATEGY_CATEGORY_MANAGE}；写接口（增/改/删/归类/解除）只认后者。
 * 这样「只想看策略」的管理员（只读权限）能加载分类筛选项，而不必拿到分类写权限。</p>
 *
 * <p>不复用「发布人员类别策略」的权限：人员类别是权益/计费口径，策略分类只是策略的组织方式，
 * 两者授权范围不同。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/strategy-categories")
public class StrategyCategoryController {
    private final StrategyCategoryService service;
    private final PermissionChecker permissions;

    public StrategyCategoryController(StrategyCategoryService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET：全部类别（扁平，含父类别名/标签/策略数）+ 标签全集。 */
    @GetMapping
    public StrategyCategoryList list(Authentication authentication) {
        requireReadPermission(authentication);
        return service.list();
    }

    /** GET /statistics：总类别数、去重策略数、平均每类别策略数、分布。 */
    @GetMapping("/statistics")
    public StrategyCategoryStatistics statistics(Authentication authentication) {
        requireReadPermission(authentication);
        return service.statistics();
    }

    /** GET /{categoryId}：单个类别。 */
    @GetMapping("/{categoryId}")
    public StrategyCategory get(Authentication authentication, @PathVariable String categoryId) {
        requireReadPermission(authentication);
        return service.get(categoryId);
    }

    /** POST：新建类别，返回 201 与落库后的视图。 */
    @PostMapping
    public ResponseEntity<StrategyCategory> create(Authentication authentication,
                                                   @RequestBody StrategyCategoryRequests.Upsert body) {
        requirePermission(authentication);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(body));
    }

    /** PUT /{categoryId}：整体替换类别内容。 */
    @PutMapping("/{categoryId}")
    public StrategyCategory update(Authentication authentication, @PathVariable String categoryId,
                                   @RequestBody StrategyCategoryRequests.Upsert body) {
        requirePermission(authentication);
        return service.update(categoryId, body);
    }

    /** DELETE /{categoryId}：删除类别（有子类别时 409）；关联策略不受影响。 */
    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> delete(Authentication authentication, @PathVariable String categoryId) {
        requirePermission(authentication);
        service.delete(categoryId);
        return ResponseEntity.noContent().build();
    }

    /** GET /{categoryId}/strategies：该类别直接关联的策略。 */
    @GetMapping("/{categoryId}/strategies")
    public List<StrategyOption> strategies(Authentication authentication, @PathVariable String categoryId) {
        requireReadPermission(authentication);
        return service.strategies(categoryId);
    }

    /** POST /{categoryId}/strategies：批量把策略归入该类别，返回更新后的策略列表。 */
    @PostMapping("/{categoryId}/strategies")
    public List<StrategyOption> assign(Authentication authentication, @PathVariable String categoryId,
                                       @RequestBody StrategyCategoryRequests.AssignStrategies body) {
        AuthPrincipal principal = requirePermission(authentication);
        return service.assign(categoryId, body, principal.userId());
    }

    /** DELETE /{categoryId}/strategies/{strategyId}：解除单条关联。 */
    @DeleteMapping("/{categoryId}/strategies/{strategyId}")
    public ResponseEntity<Void> unassign(Authentication authentication, @PathVariable String categoryId,
                                         @PathVariable String strategyId) {
        requirePermission(authentication);
        service.unassign(categoryId, strategyId);
        return ResponseEntity.noContent().build();
    }

    /** 校验认证并返回主体；写操作要求分类管理权限。 */
    private AuthPrincipal requirePermission(Authentication authentication) {
        return authenticate(authentication, "ADMIN_STRATEGY_CATEGORY_MANAGE");
    }

    /** 读操作：分类只读或分类管理权限任一即可。 */
    private AuthPrincipal requireReadPermission(Authentication authentication) {
        return authenticate(authentication, "ADMIN_STRATEGY_CATEGORY_READ", "ADMIN_STRATEGY_CATEGORY_MANAGE");
    }

    /** 统一认证 + 权限校验（多码任一）；权限不足由 PermissionChecker 抛 403。 */
    private AuthPrincipal authenticate(Authentication authentication, String... required) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requireAnyPermission(principal.userId(), required);
        return principal;
    }
}
