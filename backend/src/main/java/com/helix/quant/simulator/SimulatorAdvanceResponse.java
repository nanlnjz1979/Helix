package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

/** 单日推进的对外响应体，由 {@link SimulatorDayAdvanceRecord} 映射而来。 */
public record SimulatorAdvanceResponse(
        String id,
        String sessionId,
        LocalDate tradeDate,
        String status,
        String errorCode,
        String gatewayRequestId,
        String celeryTaskId,
        long portfolioStateVersionBefore,
        Long portfolioStateVersionAfter,
        Map<String, Object> resultSummary,
        OffsetDateTime createdAt,
        OffsetDateTime finishedAt) {

    /** 由持久化记录构造响应，字段一一对应。 */
    public static SimulatorAdvanceResponse from(SimulatorDayAdvanceRecord advance) {
        return new SimulatorAdvanceResponse(
                advance.id(), advance.sessionId(), advance.tradeDate(), advance.status(), advance.errorCode(),
                advance.gatewayRequestId(), advance.celeryTaskId(), advance.portfolioStateVersionBefore(),
                advance.portfolioStateVersionAfter(), advance.resultSummary(), advance.createdAt(),
                advance.finishedAt());
    }
}
