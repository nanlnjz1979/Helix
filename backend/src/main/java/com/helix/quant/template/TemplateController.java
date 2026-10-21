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

/**
 * 模板的公开接口（{@code /api/v1/templates}）：列表、详情、指定版本，以及克隆为策略。
 * 列表/详情无需登录；克隆需登录且需 {@code STRATEGY_WRITE} 权限。
 */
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

    // 测试用构造：权限校验为空操作。
    TemplateController(TemplateService service) {
        this(service, (userId, permission) -> { });
    }

    /** 分页列出模板，支持按名称模糊、风险等级与状态过滤。 */
    @GetMapping
    public TemplatePage list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int pageSize) {
        return service.list(q, riskLevel, status, cursor, pageSize);
    }

    /** 取模板当前可见版本的元信息。 */
    @GetMapping("/{templateId}")
    public Template get(@PathVariable String templateId) {
        return service.get(templateId);
    }

    /**
     * 把模板最新发布版本克隆为当前用户的一份新策略，返回 201。
     *
     * <p>与按版本克隆一样需要 {@code Idempotency-Key}：这条路径同样按模板价格结算积分，
     * 没有幂等键时一次网络重试就会重复扣费。</p>
     */
    @org.springframework.web.bind.annotation.PostMapping("/{templateId}/clone")
    public ResponseEntity<StrategyCreated> cloneTemplate(Authentication authentication,
                                                          @PathVariable String templateId,
                                                          @RequestHeader("Idempotency-Key") String idempotencyKey) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.cloneTemplate(principal.userId(), templateId, idempotencyKey));
    }

    /** 取指定版本的元信息。 */
    @GetMapping("/{templateId}/versions/{versionId}")
    public Template getVersion(@PathVariable String templateId, @PathVariable String versionId) {
        return service.getVersion(templateId, versionId);
    }

    /** 克隆指定版本；需携带 {@code Idempotency-Key}，重复请求返回首次结果。 */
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

    /** 从认证上下文取出登录主体，未登录则抛认证失败异常。 */
    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
