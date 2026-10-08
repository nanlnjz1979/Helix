package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 模板审核的后台接口（{@code /api/v1/admin/templates}），
 * 全部操作需 {@code ADMIN_TEMPLATE_REVIEW} 权限。
 */
@RestController
@RequestMapping("/api/v1/admin/templates")
public class AdminTemplateReviewController {
    private final AdminTemplateReviewService service;
    private final PermissionChecker permissions;

    public AdminTemplateReviewController(AdminTemplateReviewService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 列出全部待审版本。 */
    @GetMapping("/reviews")
    public List<TemplateReviewRecord> list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.listReviewing();
    }

    /** 审核通过指定版本。 */
    @PostMapping("/{templateId}/versions/{versionId}/approve")
    public TemplateReviewRecord approve(Authentication authentication, @PathVariable String templateId,
                                        @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.approve(principal.userId(), templateId, versionId);
    }

    /** 驳回指定版本，需在请求体给出原因。 */
    @PostMapping("/{templateId}/versions/{versionId}/reject")
    public TemplateReviewRecord reject(Authentication authentication, @PathVariable String templateId,
                                       @PathVariable String versionId, @RequestBody ReviewDecisionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.reject(principal.userId(), templateId, versionId, request == null ? null : request.reason());
    }

    /** 下线已发布版本，原因可选。 */
    @PostMapping("/{templateId}/versions/{versionId}/offline")
    public TemplateReviewRecord offline(Authentication authentication, @PathVariable String templateId,
                                        @PathVariable String versionId, @RequestBody(required = false) ReviewDecisionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.offline(principal.userId(), templateId, versionId, request == null ? null : request.reason());
    }

    /** 从认证上下文取出登录主体，未登录则抛认证失败异常。 */
    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }

    /** 审核决定请求体：仅含原因（驳回时必填、下线时可选）。 */
    public record ReviewDecisionRequest(String reason) { }
}
