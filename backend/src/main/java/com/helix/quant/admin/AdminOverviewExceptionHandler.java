package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 运营类接口的异常到 HTTP 响应映射。
 * 认证失败→401；总览/授权质量/审计日志不可用→500，响应体统一携带随机 requestId。
 */
@RestControllerAdvice
public class AdminOverviewExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminOverviewUnavailableException.class)
    ResponseEntity<ErrorResponse> unavailable(AdminOverviewUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("ADMIN_OVERVIEW_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminEntitlementQualityUnavailableException.class)
    ResponseEntity<ErrorResponse> entitlementQualityUnavailable(AdminEntitlementQualityUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("ADMIN_ENTITLEMENT_QUALITY_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminAuditLogUnavailableException.class)
    ResponseEntity<ErrorResponse> auditLogUnavailable(AdminAuditLogUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("ADMIN_AUDIT_LOG_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminAnalyticsUnavailableException.class)
    ResponseEntity<ErrorResponse> analyticsUnavailable(AdminAnalyticsUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("ADMIN_ANALYTICS_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
