package com.helix.quant.strategy;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 策略模块的异常到 HTTP 响应的统一映射。
 *
 * <p>各响应均携带随机生成的 {@code traceId}，便于与日志关联排查。</p>
 */
@RestControllerAdvice
public class StrategyExceptionHandler {
    /** 策略不存在/越权 → 404。 */
    @ExceptionHandler(StrategyNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(StrategyNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("STRATEGY_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 入参校验失败 → 400。 */
    @ExceptionHandler(StrategyValidationException.class)
    ResponseEntity<ErrorResponse> validation(StrategyValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** {@code queryForObject} 查无结果 → 404；与不存在同文案，避免泄露资源是否存在。 */
    @ExceptionHandler(org.springframework.dao.EmptyResultDataAccessException.class)
    ResponseEntity<ErrorResponse> emptyResult(org.springframework.dao.EmptyResultDataAccessException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("STRATEGY_NOT_FOUND", "策略不存在或无权限", UUID.randomUUID().toString()));
    }

    /** 未登录/认证失败 → 401。 */
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
