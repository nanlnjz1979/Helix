package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 用户管理接口的异常到 HTTP 响应映射。
 * 认证失败→401，校验失败→400，未找到→404，受保护账号→409；响应体统一携带随机 requestId。
 */
@RestControllerAdvice
public class AdminUserExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", exception.getMessage());
    }

    @ExceptionHandler(AdminUserValidationException.class)
    ResponseEntity<ErrorResponse> validation(AdminUserValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(AdminUserNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(AdminUserNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(AdminUserProtectedException.class)
    ResponseEntity<ErrorResponse> protectedUser(AdminUserProtectedException exception) {
        return error(HttpStatus.CONFLICT, "ADMIN_USER_PROTECTED", exception.getMessage());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
