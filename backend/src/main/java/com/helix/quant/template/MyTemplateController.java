package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 当前用户的模板提交接口（{@code /api/v1/my/templates}），全部操作需 {@code TEMPLATE_WRITE} 权限。
 * 覆盖草稿创建、版本创建、提交审核、撤回、删除与查看自己的审核流水。
 */
@RestController
@RequestMapping("/api/v1/my/templates")
public class MyTemplateController {
    private final TemplateSubmissionService service;
    private final PermissionChecker permissions;

    public MyTemplateController(TemplateSubmissionService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 列出当前用户提交的模板及版本。 */
    @GetMapping
    public List<TemplateSubmissionResponse> mine(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.mine(principal.userId());
    }

    /** 创建模板草稿，返回 201。 */
    @PostMapping
    public ResponseEntity<TemplateSubmissionResponse> create(Authentication authentication,
                                                              @RequestBody TemplateSubmissionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createDraft(principal.userId(), request));
    }

    /** 为已有模板追加一个新版本，返回 201。 */
    @PostMapping("/{templateId}/versions")
    public ResponseEntity<TemplateSubmissionResponse> createVersion(Authentication authentication,
                                                                      @PathVariable String templateId,
                                                                      @RequestBody TemplateSubmissionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createVersion(principal.userId(), templateId, request));
    }

    /** 把指定草稿版本提交审核。 */
    @PostMapping("/{templateId}/versions/{versionId}/submit-review")
    public TemplateSubmissionResponse submitReview(Authentication authentication,
                                                    @PathVariable String templateId,
                                                    @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.submitReview(principal.userId(), templateId, versionId);
    }

    /** 撤回审核中的版本，退回草稿并退还冻结的发布费。 */
    @PostMapping("/{templateId}/versions/{versionId}/withdraw")
    public TemplateSubmissionResponse withdraw(Authentication authentication,
                                                @PathVariable String templateId,
                                                @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.withdrawReview(principal.userId(), templateId, versionId);
    }

    /** 删除草稿或已驳回的版本，返回 204。 */
    @DeleteMapping("/{templateId}/versions/{versionId}")
    public ResponseEntity<Void> deleteVersion(Authentication authentication,
                                               @PathVariable String templateId,
                                               @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        service.deleteVersion(principal.userId(), templateId, versionId);
        return ResponseEntity.noContent().build();
    }

    /** 查看某模板的审核流水。 */
    @GetMapping("/{templateId}/reviews")
    public List<TemplateSubmission> reviews(Authentication authentication, @PathVariable String templateId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.reviews(principal.userId(), templateId);
    }

    /** 从认证上下文取出登录主体，未登录则抛认证失败异常。 */
    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
