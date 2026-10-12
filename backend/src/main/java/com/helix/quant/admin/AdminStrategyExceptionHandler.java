package com.helix.quant.admin;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 策略管理接口的异常到 HTTP 响应映射：校验失败→422，未找到→404。
 * 认证失败（401）由 {@code AuthExceptionHandler} 统一处理，这里不重复声明以免多份 advice 竞争同一异常。
 */
@RestControllerAdvice
public class AdminStrategyExceptionHandler {
    @ExceptionHandler(AdminStrategyValidationException.class)
    ResponseEntity<ErrorResponse> validation(AdminStrategyValidationException exception) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "STRATEGY_VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(AdminStrategyNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(AdminStrategyNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "STRATEGY_NOT_FOUND", exception.getMessage());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
