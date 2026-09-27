package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/my/templates")
public class MyTemplateController {
    private final TemplateSubmissionService service;
    private final PermissionChecker permissions;

    public MyTemplateController(TemplateSubmissionService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public List<TemplateSubmissionResponse> mine(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.mine(principal.userId());
    }

    @PostMapping
    public ResponseEntity<TemplateSubmissionResponse> create(Authentication authentication,
                                                              @RequestBody TemplateSubmissionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createDraft(principal.userId(), request));
    }

    @PostMapping("/{templateId}/versions")
    public ResponseEntity<TemplateSubmissionResponse> createVersion(Authentication authentication,
                                                                      @PathVariable String templateId,
                                                                      @RequestBody TemplateSubmissionRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createVersion(principal.userId(), templateId, request));
    }

    @PostMapping("/{templateId}/versions/{versionId}/submit-review")
    public TemplateSubmissionResponse submitReview(Authentication authentication,
                                                    @PathVariable String templateId,
                                                    @PathVariable String versionId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.submitReview(principal.userId(), templateId, versionId);
    }

    @GetMapping("/{templateId}/reviews")
    public List<TemplateSubmission> reviews(Authentication authentication, @PathVariable String templateId) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "TEMPLATE_WRITE");
        return service.reviews(principal.userId(), templateId);
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
