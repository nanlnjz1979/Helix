package com.helix.quant.notification;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class NotificationExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", exception.getMessage());
    }

    @ExceptionHandler(NotificationValidationException.class)
    ResponseEntity<ErrorResponse> validation(NotificationValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(NotificationNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(NotificationNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", exception.getMessage());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
