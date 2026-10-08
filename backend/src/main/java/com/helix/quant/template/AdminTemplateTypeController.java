package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 模板类型的后台管理接口（{@code /api/v1/admin/template-types}），
 * 全部操作需 {@code ADMIN_TEMPLATE_TYPE_MANAGE} 权限。
 */
@RestController
@RequestMapping("/api/v1/admin/template-types")
public class AdminTemplateTypeController {
    private final AdminTemplateConfigurationService service;
    private final PermissionChecker permissions;

    public AdminTemplateTypeController(AdminTemplateConfigurationService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 列出全部类型（含已停用）。 */
    @GetMapping
    public List<TemplateType> list(Authentication authentication) {
        authorize(authentication);
        return service.listTypes();
    }

    /** 新建模板类型。 */
    @PostMapping
    public TemplateType create(Authentication authentication, @RequestBody TemplateTypeRequest request) {
        authorize(authentication);
        return service.createType(request);
    }

    /** 更新模板类型。 */
    @PatchMapping("/{typeId}")
    public TemplateType update(Authentication authentication, @PathVariable String typeId,
                               @RequestBody TemplateTypeRequest request) {
        authorize(authentication);
        return service.updateType(typeId, request);
    }

    /** 停用模板类型。 */
    @PostMapping("/{typeId}/disable")
    public TemplateType disable(Authentication authentication, @PathVariable String typeId) {
        authorize(authentication);
        return service.disableType(typeId);
    }

    /** 校验登录与管理员权限。 */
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
