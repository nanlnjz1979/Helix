package com.helix.quant.admin;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class AdminDatasetExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetValidationException.class)
    ResponseEntity<ErrorResponse> validation(AdminDatasetValidationException exception) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "DATASET_VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetConflictException.class)
    ResponseEntity<ErrorResponse> conflict(AdminDatasetConflictException exception) {
        return error(HttpStatus.CONFLICT, "DATASET_STATE_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(AdminDatasetNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(AdminDatasetNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "DATASET_NOT_FOUND", exception.getMessage());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
