package com.helix.quant.admin.policy;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/** 管理策略编辑接口的异常映射。 */
@RestControllerAdvice
public class AdminPolicyExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminPolicyValidationException.class)
    ResponseEntity<ErrorResponse> validation(AdminPolicyValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(AdminPolicyNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(AdminPolicyNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("ADMIN_POLICY_VERSION_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
