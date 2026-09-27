package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/template-types")
public class AdminTemplateTypeController {
    private final AdminTemplateConfigurationService service;
    private final PermissionChecker permissions;

    public AdminTemplateTypeController(AdminTemplateConfigurationService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public List<TemplateType> list(Authentication authentication) {
        authorize(authentication);
        return service.listTypes();
    }

    @PostMapping
    public TemplateType create(Authentication authentication, @RequestBody TemplateTypeRequest request) {
        authorize(authentication);
        return service.createType(request);
    }

    @PatchMapping("/{typeId}")
    public TemplateType update(Authentication authentication, @PathVariable String typeId,
                               @RequestBody TemplateTypeRequest request) {
        authorize(authentication);
        return service.updateType(typeId, request);
    }

    @PostMapping("/{typeId}/disable")
    public TemplateType disable(Authentication authentication, @PathVariable String typeId) {
        authorize(authentication);
        return service.disableType(typeId);
    }

    private void authorize(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_TYPE_MANAGE");
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
