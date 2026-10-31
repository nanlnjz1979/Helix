package com.helix.quant.factor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * 因子研究模块的异常映射，仅作用于 {@code com.helix.quant.factor} 包下的控制器。
 * 不存在 → 404；参数/校验失败（IllegalArgumentException）→ 400。
 */
@RestControllerAdvice(basePackages = "com.helix.quant.factor")
public class FactorResearchExceptionHandler {
    @ExceptionHandler(FactorResearchNotFoundException.class)
    ResponseEntity<Map<String, String>> notFound(FactorResearchNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "FACTOR_RESEARCH_NOT_FOUND", "message", "因子研究资源不存在"));
    }

    @ExceptionHandler(DatasetCapabilityUnsupportedException.class)
    ResponseEntity<Map<String, String>> datasetCapabilityUnsupported(DatasetCapabilityUnsupportedException exception) {
        return ResponseEntity.badRequest().body(Map.of(
                "code", "DATASET_CAPABILITY_UNSUPPORTED",
                "message", exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("code", "FACTOR_RESEARCH_INVALID", "message", exception.getMessage()));
    }
}
