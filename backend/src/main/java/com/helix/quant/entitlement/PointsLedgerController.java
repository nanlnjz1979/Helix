package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前登录用户的积分流水查询接口。
 *
 * <p>以登录主体为准，不接受外部传入 userId，避免越权查看他人流水。</p>
 */
@RestController
@RequestMapping("/api/v1/points")
public class PointsLedgerController {
    private final PointsLedgerQueryService service;

    public PointsLedgerController(PointsLedgerQueryService service) {
        this.service = service;
    }

    /** 游标分页查询当前用户积分流水；cursor 为空取第一页。 */
    @GetMapping("/ledger")
    public PointsLedgerPage list(Authentication authentication,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(required = false) Integer pageSize) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return service.list(principal.userId(), cursor, pageSize);
    }
}
