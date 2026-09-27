package com.helix.quant.system;

import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.entitlement.EntitlementLimitExceededException;
import com.helix.quant.entitlement.DatasetAuthorizationDeniedException;
import com.helix.quant.entitlement.EntitlementQuotaExceededException;
import com.helix.quant.backtest.BacktestCancellationConflictException;
import com.helix.quant.backtest.BacktestRetryConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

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

    @ExceptionHandler(EntitlementQuotaExceededException.class)
    public ResponseEntity<ErrorResponse> quotaExceeded(EntitlementQuotaExceededException exception) {
        return ResponseEntity.status(422)
                .body(new ErrorResponse("ENTITLEMENT_LIMIT_EXCEEDED", exception.getMessage()
                        + "（" + exception.limitName() + "=" + exception.limitValue()
                        + ", used=" + exception.usedValue() + "）", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(BacktestCancellationConflictException.class)
    public ResponseEntity<ErrorResponse> cancellationConflict(BacktestCancellationConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKTEST_TERMINAL", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(BacktestRetryConflictException.class)
    public ResponseEntity<ErrorResponse> retryConflict(BacktestRetryConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("BACKTEST_RETRY_NOT_ALLOWED", exception.getMessage(),
                        UUID.randomUUID().toString()));
    }

    @ExceptionHandler(DatasetAuthorizationDeniedException.class)
    public ResponseEntity<ErrorResponse> datasetAccessDenied(DatasetAuthorizationDeniedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("DATASET_ACCESS_DENIED", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
