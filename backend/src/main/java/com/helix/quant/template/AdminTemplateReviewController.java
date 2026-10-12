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

    /**
     * 列出指定状态的版本队列；缺省 {@code reviewing}（待审）。
     * 返回摘要而非完整记录——列表不需要源码，积压时带上源码会让响应非常重。
     */
    @GetMapping("/reviews")
    public List<TemplateReviewSummary> list(Authentication authentication,
                                            @RequestParam(name = "status", required = false) String status) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.listByStatus(status);
    }

    /** 读取单个版本的完整审核记录（含源码与参数 Schema），供详情抽屉使用。 */
    @GetMapping("/{templateId}/versions/{versionId}/review")
    public TemplateReviewRecord detail(Authentication authentication, @PathVariable String templateId,
                                       @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_REVIEW");
        return service.detail(templateId, versionId);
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
