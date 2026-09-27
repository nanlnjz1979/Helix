package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class EntitlementExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PointsInsufficientException.class)
    ResponseEntity<ErrorResponse> pointsInsufficient(PointsInsufficientException exception) {
        String message = exception.getMessage() + "：需要 " + exception.required().stripTrailingZeros().toPlainString()
                + "，可用 " + exception.available().stripTrailingZeros().toPlainString();
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_INSUFFICIENT", message, UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PointsAdminAdjustmentException.class)
    ResponseEntity<ErrorResponse> adminAdjustmentInvalid(PointsAdminAdjustmentException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_ADMIN_ADJUSTMENT_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminPointsPricingException.class)
    ResponseEntity<ErrorResponse> adminPricingInvalid(AdminPointsPricingException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_PRICING_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorResponse> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_ADMIN_ADJUSTMENT_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PointsLedgerValidationException.class)
    ResponseEntity<ErrorResponse> ledgerInvalid(PointsLedgerValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
