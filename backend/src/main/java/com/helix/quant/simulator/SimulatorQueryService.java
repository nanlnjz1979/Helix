package com.helix.quant.simulator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SimulatorQueryService {
    private final SimulatorSessionRepository sessions;
    private final SimulatorLedgerRepository ledger;
    private final SimulatorDayAdvanceRepository advances;

    public SimulatorQueryService(SimulatorSessionRepository sessions) {
        this(sessions, null, null);
    }

    public SimulatorQueryService(SimulatorSessionRepository sessions, SimulatorLedgerRepository ledger) {
        this(sessions, ledger, null);
    }

    @Autowired
    public SimulatorQueryService(SimulatorSessionRepository sessions, SimulatorLedgerRepository ledger,
                                 SimulatorDayAdvanceRepository advances) {
        this.sessions = sessions;
        this.ledger = ledger;
        this.advances = advances;
    }

    public SimulatorAccountList listAccounts(String ownerId) {
        List<SimulatorSessionRecord> records = sessions.listByOwner(ownerId, 100);
        List<SimulatorAccountSummary> items = new ArrayList<>();
        for (SimulatorSessionRecord session : records) {
            items.add(toAccount(session));
        }
        return new SimulatorAccountList(List.copyOf(items));
    }

    public Map<String, Object> positions(String ownerId, String sessionId, LocalDate date) {
        requireOwned(ownerId, sessionId);
        List<SimulatorLedgerRepository.SimulatorPositionWrite> positions =
                ledger == null ? List.of() : ledger.listPositions(sessionId, date);
        List<Map<String, Object>> items = new ArrayList<>();
        for (SimulatorLedgerRepository.SimulatorPositionWrite position : positions) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("symbol", position.symbol());
            row.put("quantity", position.quantity());
            row.put("avgCost", position.avgCost());
            row.put("marketPrice", position.marketPrice());
            row.put("marketValue", position.marketValue());
            items.add(row);
        }
        return Map.of("items", items);
    }

    public Map<String, Object> trades(String ownerId, String sessionId, LocalDate tradeDate, int pageSize) {
        requireOwned(ownerId, sessionId);
        int limit = Math.min(Math.max(pageSize, 1), 200);
        List<SimulatorLedgerRepository.SimulatorTradeWrite> trades =
                ledger == null ? List.of() : ledger.listTrades(sessionId, tradeDate, limit);
        List<Map<String, Object>> items = new ArrayList<>();
        for (SimulatorLedgerRepository.SimulatorTradeWrite trade : trades) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", trade.id());
            row.put("tradeDate", trade.tradeDate());
            row.put("symbol", trade.symbol());
            row.put("side", trade.side());
            row.put("quantity", trade.quantity());
            row.put("price", trade.price());
            row.put("commission", trade.commission());
            row.put("tax", trade.tax());
            row.put("transferFee", trade.transferFee());
            row.put("executedAt", trade.executedAt());
            items.add(row);
        }
        return Map.of("items", items);
    }

    public SimulatorAdvanceList listAdvances(String ownerId, String sessionId, int page, int pageSize) {
        requireOwned(ownerId, sessionId);
        int safePage = Math.max(page, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), 100);
        long requestedOffset = (long) (safePage - 1) * safePageSize;
        int offset = (int) Math.min(requestedOffset, Integer.MAX_VALUE);
        List<SimulatorDayAdvanceRecord> records = advances == null
                ? List.of() : advances.listBySession(sessionId, offset, safePageSize + 1);
        boolean hasNext = records.size() > safePageSize;
        List<SimulatorAdvanceResponse> items = records.stream()
                .limit(safePageSize)
                .map(SimulatorAdvanceResponse::from)
                .collect(Collectors.toList());
        return new SimulatorAdvanceList(List.copyOf(items), safePage, safePageSize, hasNext);
    }

    public Map<String, Object> equityCurve(String ownerId, String sessionId) {
        requireOwned(ownerId, sessionId);
        List<Map<String, Object>> items = ledger == null ? List.of() : ledger.listEquityCurve(sessionId);
        return Map.of("items", items);
    }

    public Map<String, Object> riskEvents(String ownerId, String sessionId) {
        requireOwned(ownerId, sessionId);
        List<Map<String, Object>> items = ledger == null ? List.of() : ledger.listRiskEvents(sessionId, 100);
        return Map.of("items", items);
    }

    private SimulatorSessionRecord requireOwned(String ownerId, String sessionId) {
        return sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
    }

    private SimulatorAccountSummary toAccount(SimulatorSessionRecord session) {
        BigDecimal cash = decimal(session.portfolioState() == null ? null : session.portfolioState().get("cash"));
        if (cash == null) {
            cash = session.initialCapital();
        }
        return new SimulatorAccountSummary(
                session.id(),
                session.status(),
                session.sourceBacktestRunId(),
                session.startDate(),
                session.asofDate(),
                session.initialCapital(),
                cash,
                session.portfolioStateVersion(),
                session.updatedAt());
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
