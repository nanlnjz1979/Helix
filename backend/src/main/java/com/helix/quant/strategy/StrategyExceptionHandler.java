package com.helix.quant.strategy;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class StrategyExceptionHandler {
    @ExceptionHandler(StrategyNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(StrategyNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("STRATEGY_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(StrategyValidationException.class)
    ResponseEntity<ErrorResponse> validation(StrategyValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(org.springframework.dao.EmptyResultDataAccessException.class)
    ResponseEntity<ErrorResponse> emptyResult(org.springframework.dao.EmptyResultDataAccessException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("STRATEGY_NOT_FOUND", "策略不存在或无权限", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
