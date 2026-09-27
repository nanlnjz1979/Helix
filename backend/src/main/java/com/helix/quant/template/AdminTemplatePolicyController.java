package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/template-policy")
public class AdminTemplatePolicyController {
    private final AdminTemplateConfigurationService service;
    private final PermissionChecker permissions;

    public AdminTemplatePolicyController(AdminTemplateConfigurationService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public TemplatePolicy current(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.currentPolicy();
    }

    @PostMapping({"", "/versions"})
    public TemplatePolicy create(Authentication authentication, @RequestBody TemplatePolicyRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.createPolicy(principal.userId(), request);
    }

    @PostMapping("/versions/{versionNo}/publish")
    public TemplatePolicy publish(Authentication authentication, @PathVariable int versionNo) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.publishPolicy(principal.userId(), versionNo);
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
