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

    @GetMapping
    public List<AdminPointsPricingSummary> list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        return service.list();
    }

    @GetMapping("/{categoryId}")
    public AdminPointsPricingSummary get(Authentication authentication, @PathVariable String categoryId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_PRICING_MANAGE");
        return service.get(categoryId);
    }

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

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
