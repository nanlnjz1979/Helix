package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.strategy.StrategyCreated;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/templates")
public class TemplateController {
    private final TemplateService service;
    private final PermissionChecker permissions;

    @Autowired
    public TemplateController(TemplateService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    TemplateController(TemplateService service) {
        this(service, (userId, permission) -> { });
    }

    @GetMapping
    public TemplatePage list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int pageSize) {
        return service.list(q, riskLevel, cursor, pageSize);
    }

    @GetMapping("/{templateId}")
    public Template get(@PathVariable String templateId) {
        return service.get(templateId);
    }

    @org.springframework.web.bind.annotation.PostMapping("/{templateId}/clone")
    public ResponseEntity<StrategyCreated> cloneTemplate(Authentication authentication,
                                                          @PathVariable String templateId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.cloneTemplate(principal.userId(), templateId));
    }

    @GetMapping("/{templateId}/versions/{versionId}")
    public Template getVersion(@PathVariable String templateId, @PathVariable String versionId) {
        return service.getVersion(templateId, versionId);
    }

    @org.springframework.web.bind.annotation.PostMapping("/{templateId}/versions/{versionId}/clone")
    public ResponseEntity<StrategyCreated> cloneVersion(Authentication authentication,
                                                         @PathVariable String templateId,
                                                         @PathVariable String versionId,
                                                         @RequestHeader("Idempotency-Key") String idempotencyKey) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.cloneTemplateVersion(principal.userId(), templateId, versionId, idempotencyKey));
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
