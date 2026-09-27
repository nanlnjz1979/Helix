package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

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
}
