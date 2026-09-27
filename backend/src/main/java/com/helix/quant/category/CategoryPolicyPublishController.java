package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/categories")
public class CategoryPolicyPublishController {
    private final CategoryPolicyPublishService service;
    private final PermissionChecker permissions;

    public CategoryPolicyPublishController(CategoryPolicyPublishService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @PostMapping("/{categoryId}/policy-publications")
    public ResponseEntity<CategoryPolicyPublication> publish(
            Authentication authentication,
            @PathVariable String categoryId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CategoryPolicyPublishRequest body) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_CATEGORY_POLICY_PUBLISH");
        String bodyKey = body == null ? null : body.idempotencyKey();
        CategoryPolicyPublishRequest request = new CategoryPolicyPublishRequest(
                body == null ? null : body.policyVersionId(),
                idempotencyKey == null || idempotencyKey.isBlank() ? bodyKey : idempotencyKey,
                body == null ? null : body.reason());
        CategoryPolicyPublication result = service.publish(principal.userId(), categoryId, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
