package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/points")
public class PointsLedgerController {
    private final PointsLedgerQueryService service;

    public PointsLedgerController(PointsLedgerQueryService service) {
        this.service = service;
    }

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
