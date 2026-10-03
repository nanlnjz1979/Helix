package com.helix.quant.simulator;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

@RestControllerAdvice
public class SimulatorExceptionHandler {
    @ExceptionHandler(SimulatorValidationException.class)
    ResponseEntity<ErrorResponse> validation(SimulatorValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, "SIMULATOR_VALIDATION_ERROR", exception.getMessage());
    }

    @ExceptionHandler(SimulatorNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(SimulatorNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "SIMULATOR_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(SimulatorStateConflictException.class)
    ResponseEntity<ErrorResponse> conflict(SimulatorStateConflictException exception) {
        return error(HttpStatus.CONFLICT, "STATE_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(SimulatorAdvanceInFlightException.class)
    ResponseEntity<ErrorResponse> advanceInFlight(SimulatorAdvanceInFlightException exception) {
        return error(HttpStatus.CONFLICT, "ADVANCE_IN_FLIGHT", exception.getMessage());
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> duplicateAdvance(org.springframework.dao.DataIntegrityViolationException exception) {
        return error(HttpStatus.CONFLICT, "ADVANCE_ALREADY_EXISTS", "该交易日已有推进记录，请刷新后重试");
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, UUID.randomUUID().toString()));
    }
}
