package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface SimulatorLedgerRepository {
    void insertTrades(String sessionId, String advanceId, LocalDate tradeDate, List<SimulatorTradeWrite> trades);

    void upsertPositionSnapshots(String sessionId, LocalDate tradeDate, List<SimulatorPositionWrite> positions);

    void upsertEquityPoint(String sessionId, LocalDate tradeDate, BigDecimal cash, BigDecimal positionValue,
                           BigDecimal totalValue, BigDecimal dailyReturn);

    void insertRiskEvents(String sessionId, String advanceId, List<Map<String, Object>> warnings);

    List<SimulatorPositionWrite> listPositions(String sessionId, LocalDate tradeDate);

    List<SimulatorTradeWrite> listTrades(String sessionId, LocalDate tradeDate, int limit);

    Optional<BigDecimal> findPreviousEquityTotalValue(String sessionId, LocalDate beforeDate);

    List<Map<String, Object>> listEquityCurve(String sessionId);

    List<Map<String, Object>> listRiskEvents(String sessionId, int limit);

    record SimulatorTradeWrite(
            String id,
            LocalDate tradeDate,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal price,
            BigDecimal commission,
            BigDecimal tax,
            BigDecimal transferFee,
            java.time.OffsetDateTime executedAt,
            Map<String, Object> raw) {
    }

    record SimulatorPositionWrite(
            String symbol,
            BigDecimal quantity,
            BigDecimal avgCost,
            BigDecimal marketPrice,
            BigDecimal marketValue) {
    }
}
