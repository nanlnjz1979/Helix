package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.backup.BackupOperationResult;
import com.helix.quant.backup.BackupOperationService;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 备份手动触发接口（{@code /api/v1/admin/backups}），全部需 {@code ADMIN_BACKUP_OPERATE} 权限。
 *
 * <p>只覆盖低风险动作——立即备份、存储巡检、恢复演练（演练恢复到临时库，不碰生产库）。
 * 恢复生产库仍是人工手册，这里不提供入口。</p>
 *
 * <p>三个动作都是同步执行：外部命令跑完才返回，调用方据此直接展示结果；耗时从数秒到数十秒。
 * 同一时刻只允许一个动作在执行，重复触发返回 409。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/backups")
public class AdminBackupOperationController {
    private final BackupOperationService service;
    private final PermissionChecker permissions;

    public AdminBackupOperationController(BackupOperationService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    /** POST /api/v1/admin/backups/run：立即执行一次备份。 */
    @PostMapping("/run")
    public BackupOperationResult runBackup(Authentication authentication) {
        requireOperate(authentication);
        return service.runBackup();
    }

    /** POST /api/v1/admin/backups/storage-check：立即执行一次存储巡检。 */
    @PostMapping("/storage-check")
    public BackupOperationResult runStorageCheck(Authentication authentication) {
        requireOperate(authentication);
        return service.runStorageCheck();
    }

    /** POST /api/v1/admin/backups/recovery-drill：立即执行一次恢复演练。 */
    @PostMapping("/recovery-drill")
    public BackupOperationResult runRecoveryDrill(Authentication authentication) {
        requireOperate(authentication);
        return service.runRecoveryDrill();
    }

    /** 取出登录主体并校验备份执行权限。 */
    private void requireOperate(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "ADMIN_BACKUP_OPERATE");
    }
}
