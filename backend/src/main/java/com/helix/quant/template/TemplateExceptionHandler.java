package com.helix.quant.template;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 模板模块的异常到 HTTP 响应的统一映射。各响应均携带随机 {@code traceId}。
 */
@RestControllerAdvice
public class TemplateExceptionHandler {
    /** 源码未就绪无法克隆 → 403。 */
    @ExceptionHandler(TemplateCloneUnavailableException.class)
    ResponseEntity<ErrorResponse> cloneUnavailable(TemplateCloneUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("TEMPLATE_SOURCE_UNAVAILABLE", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 模板不存在/已下线 → 404。 */
    @ExceptionHandler(TemplateNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(TemplateNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("TEMPLATE_NOT_FOUND", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 入参或状态校验失败 → 400。 */
    @ExceptionHandler(TemplateValidationException.class)
    ResponseEntity<ErrorResponse> validation(TemplateValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
