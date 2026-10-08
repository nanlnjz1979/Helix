package com.helix.quant.backtest;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 数据集目录相关异常的 HTTP 映射：认证失败 → 401，数据集不存在 → 404。
 * 响应体统一为 {@link ErrorResponse}，traceId 为随机 UUID。
 */
@RestControllerAdvice
public class DatasetCatalogExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(DatasetNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(DatasetNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("DATASET_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
