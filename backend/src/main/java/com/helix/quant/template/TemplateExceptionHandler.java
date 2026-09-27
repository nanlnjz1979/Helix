package com.helix.quant.template;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class TemplateExceptionHandler {
    @ExceptionHandler(TemplateCloneUnavailableException.class)
    ResponseEntity<ErrorResponse> cloneUnavailable(TemplateCloneUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("TEMPLATE_SOURCE_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(TemplateNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(TemplateNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("TEMPLATE_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(TemplateValidationException.class)
    ResponseEntity<ErrorResponse> validation(TemplateValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
