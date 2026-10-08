package com.helix.quant.template;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 模板发布政策的后台管理接口（{@code /api/v1/admin/template-policy}），
 * 全部操作需 {@code ADMIN_TEMPLATE_POLICY_MANAGE} 权限。
 */
@RestController
@RequestMapping("/api/v1/admin/template-policy")
public class AdminTemplatePolicyController {
    private final AdminTemplateConfigurationService service;
    private final PermissionChecker permissions;

    public AdminTemplatePolicyController(AdminTemplateConfigurationService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** 查询当前生效政策。 */
    @GetMapping
    public TemplatePolicy current(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.currentPolicy();
    }

    /** 新建草稿政策；同时兼容 {@code ""} 与 {@code /versions} 两个路径。 */
    @PostMapping({"", "/versions"})
    public TemplatePolicy create(Authentication authentication, @RequestBody TemplatePolicyRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.createPolicy(principal.userId(), request);
    }

    /** 发布指定版本号的政策使其生效。 */
    @PostMapping("/versions/{versionNo}/publish")
    public TemplatePolicy publish(Authentication authentication, @PathVariable int versionNo) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_TEMPLATE_POLICY_MANAGE");
        return service.publishPolicy(principal.userId(), versionNo);
    }

    /** 从认证上下文取出登录主体，未登录则抛认证失败异常。 */
    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
