package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 生命周期总览接口的异常到 HTTP 响应映射：认证失败→401，数据不可用→500。
 * 响应体统一携带随机 requestId。
 */
@RestControllerAdvice
public class AdminLifecycleOverviewExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminLifecycleOverviewUnavailableException.class)
    ResponseEntity<ErrorResponse> unavailable(AdminLifecycleOverviewUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("ADMIN_LIFECYCLE_OVERVIEW_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
