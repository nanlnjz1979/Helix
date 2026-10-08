package com.helix.quant.simulator;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 模拟模块的异常到 HTTP 响应映射（统一 4xx 语义与 {@link ErrorResponse} 结构）。
 *
 * <p>把各领域异常转换为带错误码的响应；{@code DataIntegrityViolationException} 特判为
 * “该交易日已有推进记录”，作为并发重复提交同一交易日的兜底。</p>
 */
@RestControllerAdvice
public class SimulatorExceptionHandler {
    /** 参数/业务校验失败 → 400。 */
    @ExceptionHandler(SimulatorValidationException.class)
    ResponseEntity<ErrorResponse> validation(SimulatorValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, "SIMULATOR_VALIDATION_ERROR", exception.getMessage());
    }

    /** 资源不存在（或不属于当前用户）→ 404。 */
    @ExceptionHandler(SimulatorNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(SimulatorNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "SIMULATOR_NOT_FOUND", exception.getMessage());
    }

    /** 组合状态版本冲突 → 409。 */
    @ExceptionHandler(SimulatorStateConflictException.class)
    ResponseEntity<ErrorResponse> conflict(SimulatorStateConflictException exception) {
        return error(HttpStatus.CONFLICT, "STATE_CONFLICT", exception.getMessage());
    }

    /** 会话已有进行中的日推进 → 409。 */
    @ExceptionHandler(SimulatorAdvanceInFlightException.class)
    ResponseEntity<ErrorResponse> advanceInFlight(SimulatorAdvanceInFlightException exception) {
        return error(HttpStatus.CONFLICT, "ADVANCE_IN_FLIGHT", exception.getMessage());
    }

    /** 并发插入同一交易日推进触发的唯一约束冲突 → 409。 */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> duplicateAdvance(org.springframework.dao.DataIntegrityViolationException exception) {
        return error(HttpStatus.CONFLICT, "ADVANCE_ALREADY_EXISTS", "该交易日已有推进记录，请刷新后重试");
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
