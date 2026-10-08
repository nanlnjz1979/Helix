package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前登录用户的权益与积分查询接口。
 *
 * <p>所有端点都以登录主体为准、不接受外部传入的 userId，避免越权查询他人权益/积分。
 * 用量端点依赖 {@link BacktestQuotaService}，未配置时抛 IllegalStateException。</p>
 */
@RestController
@RequestMapping("/api/v1")
public class EntitlementController {
    private final EntitlementQueryService service;
    private final BacktestQuotaService quotaService;

    @Autowired
    public EntitlementController(EntitlementQueryService service, BacktestQuotaService quotaService) {
        this.service = service;
        this.quotaService = quotaService;
    }

    public EntitlementController(EntitlementQueryService service) {
        this(service, null);
    }

    /** 返回当前用户的有效权益（类别、权限、额度、计费）。 */
    @GetMapping("/entitlements/me")
    public EntitlementSummary entitlements(Authentication authentication) {
        return service.getEntitlements(requirePrincipal(authentication).userId());
    }

    /** 返回当前用户的积分账户余额。 */
    @GetMapping("/points/account")
    public PointsAccountSummary pointsAccount(Authentication authentication) {
        return service.getPointsAccount(requirePrincipal(authentication).userId());
    }

    /** 返回当前用户当日（UTC）回测配额用量。 */
    @GetMapping("/entitlements/me/usage")
    public BacktestQuotaUsage usage(Authentication authentication) {
        if (quotaService == null) throw new IllegalStateException("配额服务尚未配置");
        return quotaService.usage(requirePrincipal(authentication).userId());
    }

    /** 提取登录主体，未登录抛认证失败。 */
    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
