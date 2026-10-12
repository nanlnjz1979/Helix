package com.helix.quant.category;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 策略分类模块的异常映射：不存在 → 404，冲突（重名/成环/有子分类）→ 409，入参非法 → 422。
 *
 * <p>刻意<b>不</b>在这里处理 {@code AuthenticationFailureException} 与 {@code IllegalArgumentException}——
 * 前者已由 {@link CategoryPolicyExceptionHandler} 映射为 401，重复注册会变成两个 advice 抢同一个异常。</p>
 */
@RestControllerAdvice
public class StrategyCategoryExceptionHandler {
    @ExceptionHandler(StrategyCategoryNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(StrategyCategoryNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("STRATEGY_CATEGORY_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(StrategyCategoryConflictException.class)
    ResponseEntity<ErrorResponse> conflict(StrategyCategoryConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("STRATEGY_CATEGORY_CONFLICT", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(StrategyCategoryValidationException.class)
    ResponseEntity<ErrorResponse> invalid(StrategyCategoryValidationException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("STRATEGY_CATEGORY_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
