package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/templates")
public class AdminTemplateReviewController {
    private final AdminTemplateReviewService service;
    private final PermissionChecker permissions;

    public AdminTemplateReviewController(AdminTemplateReviewService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/reviews")
    public List<TemplateReviewRecord> list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.listReviewing();
    }

    @PostMapping("/{templateId}/versions/{versionId}/approve")
    public TemplateReviewRecord approve(Authentication authentication, @PathVariable String templateId,
                                        @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.approve(principal.userId(), templateId, versionId);
    }

    @PostMapping("/{templateId}/versions/{versionId}/reject")
    public TemplateReviewRecord reject(Authentication authentication, @PathVariable String templateId,
                                       @PathVariable String versionId, @RequestBody ReviewDecisionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.reject(principal.userId(), templateId, versionId, request == null ? null : request.reason());
    }

    @PostMapping("/{templateId}/versions/{versionId}/offline")
    public TemplateReviewRecord offline(Authentication authentication, @PathVariable String templateId,
                                        @PathVariable String versionId, @RequestBody(required = false) ReviewDecisionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.offline(principal.userId(), templateId, versionId, request == null ? null : request.reason());
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }

    public record ReviewDecisionRequest(String reason) { }
}
