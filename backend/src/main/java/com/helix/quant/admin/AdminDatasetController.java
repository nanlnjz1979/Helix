package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 数据集管理 HTTP 接口。
 *
 * <p>权限：查询需 {@code ADMIN_DATA_READ}；登记与生命周期迁移需 {@code ADMIN_DATA_MANAGE}。
 * 未认证请求抛 {@link AuthenticationFailureException}。
 */
@RestController
@RequestMapping("/api/v1/admin/datasets")
public class AdminDatasetController {
    private final AdminDatasetService service;
    private final PermissionChecker permissions;

    public AdminDatasetController(AdminDatasetService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** GET /api/v1/admin/datasets：分页查询数据集版本，支持 q / datasetId / lifecycleStatus / qualityStatus / storageMode / adjustmentMode / executionCapability 筛选。 */
    @GetMapping
    public AdminDatasetPage list(Authentication authentication,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(required = false) String datasetId,
                                 @RequestParam(required = false) String lifecycleStatus,
                                 @RequestParam(required = false) String qualityStatus,
                                 @RequestParam(required = false) String storageMode,
                                 @RequestParam(required = false) String adjustmentMode,
                                 @RequestParam(required = false) String groupBy,
                                 @RequestParam(required = false) String executionCapability,
                                 @RequestParam(defaultValue = "1") int page,
                                 @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_READ");
        return service.list(new AdminDatasetQuery(q, datasetId, lifecycleStatus, qualityStatus, storageMode,
                adjustmentMode, groupBy, executionCapability, page, pageSize));
    }

    /** POST /api/v1/admin/datasets：登记一个新的数据集版本。 */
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

    /**
     * PATCH /api/v1/admin/datasets/{datasetId}/versions/{version}：更新显示名/市场/频率。
     *
     * <p>id、版本、复权方式、Manifest 表名、覆盖区间与生命周期都不在这里改——口径或表名变了
     * 就是另一个数据集版本，应重新登记。
     */
    @PatchMapping("/{datasetId}/versions/{version}")
    public AdminDatasetSummary updateMetadata(Authentication authentication, @PathVariable String datasetId,
                                              @PathVariable String version,
                                              @RequestBody DatasetMetadataUpdateRequest request) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_MANAGE");
        return service.updateMetadata(datasetId, version, request, principal.userId());
    }

    /**
     * DELETE /api/v1/admin/datasets/{datasetId}/versions/{version}：硬删除该版本（连同授权行）。
     *
     * <p>不做引用检查：历史回测/因子运行的请求快照仍保留该 id+version。原因作为查询参数传入
     * （而不是 DELETE 请求体），并写入审计日志，因此必填。
     */
    @DeleteMapping("/{datasetId}/versions/{version}")
    public ResponseEntity<Void> delete(Authentication authentication, @PathVariable String datasetId,
                                       @PathVariable String version,
                                       @RequestParam(required = false) String reason) {
        AuthPrincipal principal = principal(authentication);
        permissions.requirePermission(principal.userId(), "ADMIN_DATA_MANAGE");
        service.delete(datasetId, version, reason, principal.userId());
        return ResponseEntity.noContent().build();
    }

    /**
     * 生命周期迁移的公共入口：统一鉴权并分发 publish/block/withdraw。
     * 未知操作回退为 withdraw（防御式兜底）。
     */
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

    /** 从认证上下文取出当前主体；未登录或主体类型不符时抛认证失败。 */
    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal value)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return value;
    }
}
