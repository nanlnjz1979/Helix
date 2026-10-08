package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 数据集接口的异常到 HTTP 响应映射。
 * 认证失败→401，校验失败→422，状态冲突→409，未找到→404；响应体统一携带随机 requestId。
 */
@RestControllerAdvice
public class AdminDatasetExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetValidationException.class)
    ResponseEntity<ErrorResponse> validation(AdminDatasetValidationException exception) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "DATASET_VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetConflictException.class)
    ResponseEntity<ErrorResponse> conflict(AdminDatasetConflictException exception) {
        return error(HttpStatus.CONFLICT, "DATASET_STATE_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(AdminDatasetNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "DATASET_NOT_FOUND", exception.getMessage());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
