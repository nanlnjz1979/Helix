package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/datasets")
public class AdminDatasetController {
    private final AdminDatasetService service;
    private final PermissionChecker permissions;

    public AdminDatasetController(AdminDatasetService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public AdminDatasetPage list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_READ");
        return service.list();
    }

    @PostMapping
    public AdminDatasetSummary register(Authentication authentication, @RequestBody DatasetAdminRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_MANAGE");
        return service.register(request, principal.userId());
    }

    @PostMapping("/{datasetId}/versions/{version}/publish")
    public AdminDatasetSummary publish(Authentication authentication, @PathVariable String datasetId,
                                       @PathVariable String version, @RequestBody DatasetLifecycleRequest request) {
        return transition(authentication, datasetId, version, request, "publish");
    }

    @PostMapping("/{datasetId}/versions/{version}/block")
    public AdminDatasetSummary block(Authentication authentication, @PathVariable String datasetId,
                                     @PathVariable String version, @RequestBody DatasetLifecycleRequest request) {
        return transition(authentication, datasetId, version, request, "block");
    }

    @PostMapping("/{datasetId}/versions/{version}/withdraw")
    public AdminDatasetSummary withdraw(Authentication authentication, @PathVariable String datasetId,
                                       @PathVariable String version, @RequestBody DatasetLifecycleRequest request) {
        return transition(authentication, datasetId, version, request, "withdraw");
    }

    private AdminDatasetSummary transition(Authentication authentication, String datasetId, String version,
                                           DatasetLifecycleRequest request, String operation) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_MANAGE");
        String reason = request == null ? null : request.reason();
        return switch (operation) {
            case "publish" -> service.publish(datasetId, version, reason, principal.userId());
            case "block" -> service.block(datasetId, version, reason, principal.userId());
            default -> service.withdraw(datasetId, version, reason, principal.userId());
        };
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
