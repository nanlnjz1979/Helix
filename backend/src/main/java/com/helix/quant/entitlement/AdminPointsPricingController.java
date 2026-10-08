package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.category.CategoryPolicyPublication;
import com.helix.quant.category.CategoryPolicyPublishRequest;
import com.helix.quant.category.CategoryPolicyPublishService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 积分计费规则管理后台接口：供管理员查看各类别当前计费规则、创建草稿版本并发布。
 *
 * <p>所有端点都要求登录态并强制校验 {@code ADMIN_POINTS_PRICING_MANAGE} 权限，属越权防护边界：
 * 权限判定在服务端基于登录主体完成，不接受外部传入的操作者 ID。</p>
 *
 * <p>写操作通过 {@code Idempotency-Key} 请求头做幂等：命中既有结果时返回 200，
 * 首次创建返回 201。发布动作委托给 {@link CategoryPolicyPublishService}，本控制器不直接落库。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/points/pricing")
public class AdminPointsPricingController {
    private final AdminPointsPricingService service;
    private final PermissionChecker permissions;
    private final CategoryPolicyPublishService policyPublishService;

    public AdminPointsPricingController(AdminPointsPricingService service, PermissionChecker permissions) {
        this(service, permissions, null);
    }

    @Autowired
    public AdminPointsPricingController(AdminPointsPricingService service, PermissionChecker permissions,
                                        CategoryPolicyPublishService policyPublishService) {
        this.service = service;
        this.permissions = permissions;
        this.policyPublishService = policyPublishService;
    }

    /** 列出所有启用类别及其当前/草稿计费规则概要。 */
    @GetMapping
    public List<AdminPointsPricingSummary> list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        return service.list();
    }

    /** 查询单个类别的计费规则概要；类别不存在时由服务层抛异常。 */
    @GetMapping("/{categoryId}")
    public AdminPointsPricingSummary get(Authentication authentication, @PathVariable String categoryId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        return service.get(categoryId);
    }

    /**
     * 为指定类别创建一份计费规则草稿。
     *
     * <p>{@code Idempotency-Key} 可选但建议携带：命中既有草稿时返回既有版本且状态码为 200，
     * 否则新建并返回 201。</p>
     */
    @PostMapping("/{categoryId}/versions")
    public ResponseEntity<AdminPointsPricingVersion> createDraft(
            Authentication authentication,
            @PathVariable String categoryId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody AdminPointsPricingRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        AdminPointsPricingVersion result = service.createDraft(principal.userId(), categoryId, idempotencyKey, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    /**
     * 发布某个计费规则草稿版本，使其对后续计费生效。
     *
     * <p>发布逻辑由 {@link CategoryPolicyPublishService} 承载；请求体可缺省（{@code reason} 仅用于审计）。
     * 幂等语义同创建草稿：回放返回 200，首次发布返回 201。</p>
     */
    @PostMapping("/{categoryId}/versions/{policyVersionId}/publish")
    public ResponseEntity<CategoryPolicyPublication> publish(
            Authentication authentication,
            @PathVariable String categoryId,
            @PathVariable String policyVersionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) AdminPointsPricingPublishRequest body) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        if (policyPublishService == null) throw new IllegalStateException("积分计费规则发布服务尚未配置");
        String reason = body == null ? null : body.reason();
        CategoryPolicyPublication result = policyPublishService.publish(principal.userId(), categoryId,
                new CategoryPolicyPublishRequest(policyVersionId, idempotencyKey, reason));
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    /** 从 Spring Security 上下文提取登录主体，未登录即抛认证失败。 */
    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
