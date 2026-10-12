package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.backup.BackupNotConfiguredException;
import com.helix.quant.backup.BackupOperationInProgressException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 备份手动触发接口的异常映射。
 *
 * <p>只接备份模块自己的异常类型——特别是 {@link BackupNotConfiguredException} 这个 {@code IllegalStateException}
 * 子类：直接接 {@code IllegalStateException} 会把其他模块的状态异常也吞成"备份未配置"。</p>
 */
@RestControllerAdvice
public class AdminBackupOperationExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 已有操作在执行 → 409，让前端提示"稍后再试"而不是当成失败。 */
    @ExceptionHandler(BackupOperationInProgressException.class)
    ResponseEntity<ErrorResponse> inProgress(BackupOperationInProgressException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKUP_OPERATION_IN_PROGRESS", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 备份目录或命令未配置 → 500，并给出可执行的修复方向。 */
    @ExceptionHandler(BackupNotConfiguredException.class)
    ResponseEntity<ErrorResponse> notConfigured(BackupNotConfiguredException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("BACKUP_NOT_CONFIGURED",
                        exception.getMessage() + "；请检查 HELIX_BACKUP_DIR 与 pg_dump/pg_restore/psql 路径",
                        UUID.randomUUID().toString()));
    }
}
