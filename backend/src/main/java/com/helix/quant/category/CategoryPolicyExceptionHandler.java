package com.helix.quant.category;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 人员类别策略发布模块的异常映射：未认证 → 401；不可发布（{@link CategoryPolicyPublishException}）
 * 与入参非法（IllegalArgumentException）→ 422。响应统一为 {@link ErrorResponse}。
 */
@RestControllerAdvice
public class CategoryPolicyExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(CategoryPolicyPublishException.class)
    ResponseEntity<ErrorResponse> notPublishable(CategoryPolicyPublishException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("CATEGORY_POLICY_NOT_PUBLISHABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorResponse> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("CATEGORY_POLICY_INVALID_REQUEST", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
