package com.helix.quant.backtest;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 回测模块异常到 HTTP 响应的统一映射。
 *
 * <p>均返回 {@link ErrorResponse}（带随机 traceId）：认证失败 401；校验错误 400；
 * 不存在 404；{@link IllegalStateException} 视为服务未配置返回 503。</p>
 */
@RestControllerAdvice
public class BacktestExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(error("AUTHENTICATION_REQUIRED", exception.getMessage()));
    }

    @ExceptionHandler(BacktestValidationException.class)
    ResponseEntity<ErrorResponse> validation(BacktestValidationException exception) {
        return ResponseEntity.badRequest().body(error("VALIDATION_ERROR", exception.getMessage()));
    }

    @ExceptionHandler(BacktestNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(BacktestNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("NOT_FOUND", exception.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ErrorResponse> configuration(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(error("AUTH_NOT_CONFIGURED", exception.getMessage()));
    }

    private ErrorResponse error(String code, String message) {
        return new ErrorResponse(code, message, UUID.randomUUID().toString());
    }
}
