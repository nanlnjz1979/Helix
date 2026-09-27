package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/points")
public class PointsAdminAdjustmentController {
    private final PointsAdminAdjustmentService service;
    private final PermissionChecker permissions;

    public PointsAdminAdjustmentController(PointsAdminAdjustmentService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @PostMapping("/adjustments")
    public ResponseEntity<PointsAdminAdjustmentBatch> adjust(
            Authentication authentication,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody PointsAdminAdjustmentRequest request) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_POINTS_ADJUST");
        PointsAdminAdjustmentBatch result = service.adjust(principal.userId(), idempotencyKey, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }
}
