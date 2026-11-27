package com.helix.quant.system;

import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.entitlement.EntitlementLimitExceededException;
import com.helix.quant.entitlement.DatasetAuthorizationDeniedException;
import com.helix.quant.entitlement.EntitlementQuotaExceededException;
import com.helix.quant.backtest.BacktestCancellationConflictException;
import com.helix.quant.backtest.BacktestReplayConflictException;
import com.helix.quant.backtest.BacktestRetryConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 全局授权/权限相关异常映射。
 *
 * <p>覆盖权限拒绝（403）、权益/配额超限（422）、数据集越权访问（403）以及回测取消/重试的终态冲突
 * （409）。响应统一为 {@link ErrorResponse}，并附带随机 traceId 便于排查。</p>
 */
@RestControllerAdvice
public class AuthorizationExceptionHandler {
    @ExceptionHandler(PermissionDeniedException.class)
    ResponseEntity<ErrorResponse> permissionDenied(PermissionDeniedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("PERMISSION_DENIED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(EntitlementLimitExceededException.class)
    public ResponseEntity<ErrorResponse> limitExceeded(EntitlementLimitExceededException exception) {
        return ResponseEntity.status(422)
                .body(new ErrorResponse("ENTITLEMENT_LIMIT_EXCEEDED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    // 配额超限：message 附带限额名、限额值与已用值，便于定位触发的具体限制。
    @ExceptionHandler(EntitlementQuotaExceededException.class)
    public ResponseEntity<ErrorResponse> quotaExceeded(EntitlementQuotaExceededException exception) {
        return ResponseEntity.status(422)
                .body(new ErrorResponse("ENTITLEMENT_LIMIT_EXCEEDED", exception.getMessage()
                        + "（" + exception.limitName() + "=" + exception.limitValue()
                        + ", used=" + exception.usedValue() + "）", UUID.randomUUID().toString()));
    }

    // 回测已进入终态（成功/失败/已取消），取消请求与之冲突。
    @ExceptionHandler(BacktestCancellationConflictException.class)
    public ResponseEntity<ErrorResponse> cancellationConflict(BacktestCancellationConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKTEST_TERMINAL", exception.getMessage(), UUID.randomUUID().toString()));
    }

    // 回测状态不允许重试（如仍在运行）。
    @ExceptionHandler(BacktestRetryConflictException.class)
    public ResponseEntity<ErrorResponse> retryConflict(BacktestRetryConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKTEST_RETRY_NOT_ALLOWED", exception.getMessage(),
                        UUID.randomUUID().toString()));
    }

    @ExceptionHandler(BacktestReplayConflictException.class)
    public ResponseEntity<ErrorResponse> replayConflict(BacktestReplayConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKTEST_REPLAY_NOT_ALLOWED", exception.getMessage(),
                        UUID.randomUUID().toString()));
    }

    // 数据集访问被拒（用户无权访问该数据集/版本）。
    @ExceptionHandler(DatasetAuthorizationDeniedException.class)
    public ResponseEntity<ErrorResponse> datasetAccessDenied(DatasetAuthorizationDeniedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("DATASET_ACCESS_DENIED", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
